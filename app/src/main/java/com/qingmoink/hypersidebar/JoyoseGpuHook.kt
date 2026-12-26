package com.qingmoink.hypersidebar

import android.content.ContentResolver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.util.Log
import io.github.libxposed.api.XposedInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Field
import java.util.LinkedHashSet
import java.util.zip.ZipFile

/**
 * Hooks `com.xiaomi.joyose` (`GPUTunerService` AIDL stub + YSRE properties)
 * to expand GPU Tuner capabilities for Game Turbo:
 *
 * 1. **UPQ Ultra-Clear Rendering (`GAME_UPQ`)**:
 *    - Enables `persist.sys.smartop.support_ysre`
 *    - Removes the Bluetooth cooler requirement (`MI_COOLER_BT_STATUS`, used
 *      exclusively by `YSREUIController` in Joyose)
 *    - Ensures YSRE-compatible titles (Genshin Impact / Honkai: Star Rail)
 *      and installed games are exposed in `getSupportUPQModeAppList()`
 * 2. **VRS Variable Rate Shading (`GAME_VRS`)**:
 *    - Forces `checkSupportGpuTuner()` when VRS or UPQ unlock is active
 *    - Preserves all native entries in `getSupportVRSAppStatus()` and appends
 *      every game that has a precompiled `*-gpu` profile in Joyose's assets
 *      plus installed games (`support_vrs_type = 1`).
 */
internal object JoyoseGpuHook {
    private const val TAG = "HGT-JoyoseGpu"
    private const val GPU_TUNER_STUB_CLASS = "com.xiaomi.joyose.securitycenter.GPUTunerService\$1"
    private const val PROP_SUPPORT_YSRE = "persist.sys.smartop.support_ysre"
    private const val SETTING_COOLER_BT_STATUS = "MI_COOLER_BT_STATUS"

    internal val YSRE_NATIVE_GAMES = setOf(
        "com.miHoYo.Yuanshen",
        "com.miHoYo.ys.mi",
        "com.miHoYo.GenshinImpact",
        "com.miHoYo.ys.bilibili",
        "com.miHoYo.yuanshencb",
        "com.miHoYo.hkrpg",
        "com.miHoYo.hkrpg.bilibili",
        "com.miHoYo.hkrpgcb",
        "com.HoYoverse.hkrpgoversea"
    )

    private val NON_GAME_PREFIXES = arrayOf(
        "android",
        "com.android.",
        "com.miui.",
        "com.xiaomi.",
        "com.google.android.",
        "com.qingmoink.hypersidebar"
    )

    @Volatile
    private var cachedAssetProfilePackages: Set<String>? = null
    @Volatile
    private var outerServiceField: Field? = null

    fun install(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        isUpqEnabled: () -> Boolean,
        isVrsEnabled: () -> Boolean
    ) {
        // 1. Hook com.xiaomi.joyose.securitycenter.GPUTunerService$1 AIDL stub
        val stubClass = try {
            Class.forName(GPU_TUNER_STUB_CLASS, false, classLoader)
        } catch (_: ClassNotFoundException) {
            Log.i(TAG, "GPUTunerService stub not present in this Joyose build")
            null
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load GPUTunerService stub", t)
            null
        }

        if (stubClass != null) {
            outerServiceField = runCatching {
                stubClass.declaredFields.firstOrNull {
                    Context::class.java.isAssignableFrom(it.type)
                }?.apply { isAccessible = true }
            }.getOrNull()

            // 1a. checkSupportGpuTuner() -> true when UPQ or VRS unlock is active
            runCatching {
                val m = stubClass.getDeclaredMethod("checkSupportGpuTuner")
                m.isAccessible = true
                xposed.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/joyose-gputuner-support")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (isUpqEnabled() || isVrsEnabled()) {
                            return@Hooker true
                        }
                        chain.proceed()
                    })
            }.onFailure { Log.w(TAG, "Failed to hook checkSupportGpuTuner", it) }

            // 1b. getSupportVRSAppStatus() -> preserve native entries & append asset-profile + installed games
            runCatching {
                val m = stubClass.getDeclaredMethod("getSupportVRSAppStatus")
                m.isAccessible = true
                xposed.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/joyose-vrs-apps")
                    .intercept(XposedInterface.Hooker { chain ->
                        val original = chain.proceed() as? String
                        if (!isVrsEnabled()) return@Hooker original
                        val ctx = extractContext(chain.thisObject)
                        runCatching { buildExpandedVrsJson(original, ctx) }
                            .onFailure { Log.w(TAG, "Failed to expand VRS app status", it) }
                            .getOrDefault(original)
                    })
            }.onFailure { Log.w(TAG, "Failed to hook getSupportVRSAppStatus", it) }

            // 1c. getSupportUPQModeAppList() -> preserve native entries & ensure all YSRE games (Genshin + HSR)
            runCatching {
                val m = stubClass.getDeclaredMethod("getSupportUPQModeAppList")
                m.isAccessible = true
                xposed.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/joyose-upq-apps")
                    .intercept(XposedInterface.Hooker { chain ->
                        val original = chain.proceed() as? String
                        if (!isUpqEnabled()) return@Hooker original
                        runCatching { buildExpandedUpqJson(original) }
                            .onFailure { Log.w(TAG, "Failed to expand UPQ app list", it) }
                            .getOrDefault(original)
                    })
            }.onFailure { Log.w(TAG, "Failed to hook getSupportUPQModeAppList", it) }
        }

        // 2. Hook SystemProperties for persist.sys.smartop.support_ysre inside Joyose
        runCatching {
            val sysProps = Class.forName("android.os.SystemProperties", false, classLoader)
            runCatching {
                val getStr2 = sysProps.getMethod("get", String::class.java, String::class.java)
                xposed.hook(getStr2)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/joyose-sysprop-str2")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (chain.args.getOrNull(0) == PROP_SUPPORT_YSRE && isUpqEnabled()) {
                            return@Hooker "true"
                        }
                        chain.proceed()
                    })
            }
            runCatching {
                val getStr1 = sysProps.getMethod("get", String::class.java)
                xposed.hook(getStr1)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/joyose-sysprop-str1")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (chain.args.getOrNull(0) == PROP_SUPPORT_YSRE && isUpqEnabled()) {
                            return@Hooker "true"
                        }
                        chain.proceed()
                    })
            }
            runCatching {
                val getBool = sysProps.getMethod(
                    "getBoolean",
                    String::class.java,
                    Boolean::class.javaPrimitiveType
                )
                xposed.hook(getBool)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/joyose-sysprop-bool")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (chain.args.getOrNull(0) == PROP_SUPPORT_YSRE && isUpqEnabled()) {
                            return@Hooker true
                        }
                        chain.proceed()
                    })
            }
        }.onFailure { Log.w(TAG, "Failed to hook SystemProperties in Joyose", it) }

        // 3. Hook Settings.Global.getString for MI_COOLER_BT_STATUS (used exclusively by YSREUIController)
        runCatching {
            val getGlobal = Settings.Global::class.java.getMethod(
                "getString",
                ContentResolver::class.java,
                String::class.java
            )
            xposed.hook(getGlobal)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-upq-cooler")
                .intercept(XposedInterface.Hooker { chain ->
                    if (chain.args.getOrNull(1) == SETTING_COOLER_BT_STATUS && isUpqEnabled()) {
                        return@Hooker "1"
                    }
                    chain.proceed()
                })
        }.onFailure { Log.w(TAG, "Failed to hook Settings.Global in Joyose", it) }

        Log.i(TAG, "Joyose GPU Tuner hooks installed (UPQ + VRS)")
    }

    private fun extractContext(stubInstance: Any?): Context? {
        if (stubInstance == null) return null
        val ctx = runCatching { outerServiceField?.get(stubInstance) as? Context }.getOrNull()
        return ctx?.applicationContext ?: ctx
    }

    private fun buildExpandedVrsJson(original: String?, context: Context?): String {
        val array = parseJsonArrayOrEmpty(original)
        val existing = HashSet<String>(array.length() + 32)
        for (i in 0 until array.length()) {
            val pkg = array.optJSONObject(i)?.optString("pkg").orEmpty()
            if (pkg.isNotEmpty()) existing.add(pkg)
        }

        val candidates = LinkedHashSet<String>()
        if (context != null) {
            candidates.addAll(loadAssetProfilePackages(context))
            candidates.addAll(collectInstalledGames(context))
        }
        var added = 0
        for (pkg in candidates) {
            if (pkg.isNotEmpty() && pkg !in existing) {
                array.put(
                    JSONObject().apply {
                        put("pkg", pkg)
                        put("support_vrs_type", 1)
                    }
                )
                existing.add(pkg)
                added++
            }
        }
        Log.i(TAG, "getSupportVRSAppStatus expanded: native=${existing.size - added}, added=$added")
        return array.toString()
    }

    private fun buildExpandedUpqJson(original: String?): String {
        val array = parseJsonArrayOrEmpty(original)
        val existing = HashSet<String>(array.length() + YSRE_NATIVE_GAMES.size)
        for (i in 0 until array.length()) {
            val pkg = array.optJSONObject(i)?.optString("pkg").orEmpty()
            if (pkg.isNotEmpty()) existing.add(pkg)
        }

        var added = 0
        for (pkg in YSRE_NATIVE_GAMES) {
            if (pkg !in existing) {
                array.put(JSONObject().apply { put("pkg", pkg) })
                existing.add(pkg)
                added++
            }
        }
        Log.i(TAG, "getSupportUPQModeAppList expanded: native=${existing.size - added}, added=$added")
        return array.toString()
    }

    private fun parseJsonArrayOrEmpty(raw: String?): JSONArray {
        if (raw.isNullOrBlank()) return JSONArray()
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    private fun loadAssetProfilePackages(context: Context): Set<String> {
        cachedAssetProfilePackages?.let { return it }
        val result = LinkedHashSet<String>()
        val sourceDir = context.applicationInfo?.sourceDir
        if (!sourceDir.isNullOrEmpty()) {
            runCatching {
                ZipFile(File(sourceDir)).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement().name
                        if (!name.startsWith("assets/") || !name.endsWith("-gpu")) continue
                        val slash = name.lastIndexOf('/')
                        if (slash < 0) continue
                        val pkg = name.substring(slash + 1, name.length - 4)
                        if (pkg.isNotEmpty() && '.' in pkg && !isNonGame(pkg)) {
                            result.add(pkg)
                        }
                    }
                }
            }
        }
        cachedAssetProfilePackages = result
        return result
    }

    private fun collectInstalledGames(context: Context): Set<String> {
        val result = LinkedHashSet<String>()
        runCatching {
            val apps = context.packageManager.getInstalledApplications(0)
            for (ai in apps) {
                val pkg = ai.packageName ?: continue
                if (isNonGame(pkg)) continue
                @Suppress("DEPRECATION")
                val isGame = ai.category == ApplicationInfo.CATEGORY_GAME ||
                    (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
                if (isGame) {
                    result.add(pkg)
                }
            }
        }
        return result
    }

    private fun isNonGame(pkg: String): Boolean {
        for (prefix in NON_GAME_PREFIXES) {
            if (pkg == prefix || pkg.startsWith(prefix)) return true
        }
        return false
    }
}
