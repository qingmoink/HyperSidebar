package com.qingmoink.hypersidebar

import android.content.ContentResolver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import io.github.libxposed.api.XposedInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Field
import java.util.LinkedHashSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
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
    private const val GPU_TUNER_SERVICE_CLASS = "com.xiaomi.joyose.securitycenter.GPUTunerService"
    private const val GPU_TUNER_STUB_CLASS = "com.xiaomi.joyose.securitycenter.GPUTunerService\$1"
    private const val PROP_SUPPORT_YSRE = "persist.sys.smartop.support_ysre"
    private const val SETTING_COOLER_BT_STATUS = "MI_COOLER_BT_STATUS"
    private const val GPP_APP_LIST_PATH = "/system_ext/etc/gpp_app_list"

    private val GPP_FALLBACK_GAMES = setOf(
        "com.miHoYo.Yuanshen",
        "com.miHoYo.ys.bilibili",
        "com.miHoYo.ys.mi",
        "com.miHoYo.hkrpg"
    )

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
    @Volatile
    private var cachedGppAppList: Set<String>? = null
    @Volatile
    private var cachedGppAppListMtime: Long = -1L
    @Volatile
    private var activeFrcPkg: String? = null
    private val frcToggleStates = ConcurrentHashMap<String, Boolean>()
    private val frcExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "HGT-JoyoseFrc").apply { isDaemon = true }
    }
    private val hookedStubClasses = java.util.Collections.synchronizedSet(HashSet<String>())

    fun install(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        isGpuTunerEnabled: () -> Boolean,
        isUpqEnabled: () -> Boolean,
        isVrsEnabled: () -> Boolean,
        isGpuFrcEnabled: () -> Boolean
    ) {
        val summary = ArrayList<String>()

        // 1a. Dynamic version-proof hook on GPUTunerService.onBind(Intent):
        // discovers the exact IGPUTunerInterface.Stub subclass even if anonymous class
        // numbering ($1 -> $2) or R8 naming changes across Joyose versions.
        runCatching {
            val svcClass = Class.forName(GPU_TUNER_SERVICE_CLASS, false, classLoader)
            val onBind = svcClass.getDeclaredMethod("onBind", android.content.Intent::class.java)
            onBind.isAccessible = true
            xposed.hook(onBind)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-gputuner-onbind")
                .intercept(XposedInterface.Hooker { chain ->
                    val svc = chain.thisObject as? Context
                    if (svc != null) {
                        ModuleLogger.bindXposedContext(svc)
                    }
                    val binder = chain.proceed()
                    if (binder != null) {
                        hookStubClass(
                            xposed,
                            binder.javaClass,
                            svc,
                            isGpuTunerEnabled,
                            isUpqEnabled,
                            isVrsEnabled,
                            isGpuFrcEnabled
                        )
                    }
                    binder
                })
            summary.add("onBind=ok")
        }.onFailure {
            summary.add("onBind=miss(${it.javaClass.simpleName})")
            Log.w(TAG, "Failed to hook GPUTunerService.onBind", it)
        }

        // 1b. Eager fast-path for GPUTunerService$1 if present
        val eagerStub = runCatching {
            Class.forName(GPU_TUNER_STUB_CLASS, false, classLoader)
        }.getOrNull()
        if (eagerStub != null) {
            val hooked = hookStubClass(
                xposed,
                eagerStub,
                null,
                isGpuTunerEnabled,
                isUpqEnabled,
                isVrsEnabled,
                isGpuFrcEnabled
            )
            summary.add("stub\$1=$hooked")
        }

        // 2. Hook SystemProperties (android.os + miuix.core.util) for YSRE and GPP GFRC inside Joyose
        for (propClassName in arrayOf("android.os.SystemProperties", "miuix.core.util.SystemProperties")) {
            val tag = if (propClassName.startsWith("android")) "sysprop" else "miuixprop"
            runCatching {
                val sysProps = Class.forName(propClassName, false, classLoader)
                runCatching {
                    val getStr2 = sysProps.getMethod("get", String::class.java, String::class.java)
                    xposed.hook(getStr2)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/joyose-$tag-str2")
                        .intercept(XposedInterface.Hooker { chain ->
                            val key = chain.args.getOrNull(0) as? String
                            if (shouldOverrideTrueProp(key, isUpqEnabled, isGpuFrcEnabled)) {
                                return@Hooker "true"
                            }
                            chain.proceed()
                        })
                }
                runCatching {
                    val getStr1 = sysProps.getMethod("get", String::class.java)
                    xposed.hook(getStr1)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/joyose-$tag-str1")
                        .intercept(XposedInterface.Hooker { chain ->
                            val key = chain.args.getOrNull(0) as? String
                            if (shouldOverrideTrueProp(key, isUpqEnabled, isGpuFrcEnabled)) {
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
                        .setId("hgt-perftheme/joyose-$tag-bool")
                        .intercept(XposedInterface.Hooker { chain ->
                            val key = chain.args.getOrNull(0) as? String
                            if (shouldOverrideTrueProp(key, isUpqEnabled, isGpuFrcEnabled)) {
                                return@Hooker true
                            }
                            chain.proceed()
                        })
                }
                summary.add("$tag=ok")
            }
        }

        // 3. Hook Settings.Global.getString / getStringForUser for MI_COOLER_BT_STATUS and GPUTUNER_SWITCH
        runCatching {
            val getGlobal = Settings.Global::class.java.getMethod(
                "getString",
                ContentResolver::class.java,
                String::class.java
            )
            xposed.hook(getGlobal)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-global-settings")
                .intercept(XposedInterface.Hooker { chain ->
                    when (chain.args.getOrNull(1)) {
                        SETTING_COOLER_BT_STATUS -> if (isUpqEnabled()) return@Hooker "1"
                        ThemePrefs.SETTING_GPU_TUNER_SWITCH ->
                            if (isGpuTunerEnabled() || isVrsEnabled()) return@Hooker "true"
                    }
                    chain.proceed()
                })
            runCatching {
                val getGlobalForUser = Settings.Global::class.java.getDeclaredMethod(
                    "getStringForUser",
                    ContentResolver::class.java,
                    String::class.java,
                    Int::class.javaPrimitiveType
                )
                getGlobalForUser.isAccessible = true
                xposed.hook(getGlobalForUser)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/joyose-global-settings-user")
                    .intercept(XposedInterface.Hooker { chain ->
                        when (chain.args.getOrNull(1)) {
                            SETTING_COOLER_BT_STATUS -> if (isUpqEnabled()) return@Hooker "1"
                            ThemePrefs.SETTING_GPU_TUNER_SWITCH ->
                                if (isGpuTunerEnabled() || isVrsEnabled()) return@Hooker "true"
                        }
                        chain.proceed()
                    })
            }
            summary.add("globalSettings=ok")
        }.onFailure { Log.w(TAG, "Failed to hook Settings.Global in Joyose", it) }

        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "JoyoseGpu",
            "Joyose GPU Tuner hooks installed (${summary.joinToString(", ")}, gpuTuner=${isGpuTunerEnabled()}, upq=${isUpqEnabled()}, vrs=${isVrsEnabled()}, gfrc=${isGpuFrcEnabled()})"
        )
    }

    private fun shouldOverrideTrueProp(
        key: String?,
        isUpqEnabled: () -> Boolean,
        isGpuFrcEnabled: () -> Boolean
    ): Boolean = when (key) {
        PROP_SUPPORT_YSRE -> isUpqEnabled()
        ThemePrefs.PROP_GAME_GPP_FRC_SUPPORT -> isGpuFrcEnabled()
        else -> false
    }

    private fun hookStubClass(
        xposed: XposedInterface,
        stubClass: Class<*>,
        serviceCtx: Context?,
        isGpuTunerEnabled: () -> Boolean,
        isUpqEnabled: () -> Boolean,
        isVrsEnabled: () -> Boolean,
        isGpuFrcEnabled: () -> Boolean
    ): Int {
        if (!hookedStubClasses.add(stubClass.name)) return 0
        if (outerServiceField == null) {
            outerServiceField = runCatching {
                stubClass.declaredFields.firstOrNull {
                    Context::class.java.isAssignableFrom(it.type)
                }?.apply { isAccessible = true }
            }.getOrNull()
        }
        var count = 0

        runCatching {
            val m = stubClass.getMethod("checkSupportGpuTuner")
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-gputuner-support-${stubClass.simpleName}")
                .intercept(XposedInterface.Hooker { chain ->
                    if (isGpuTunerEnabled() || isUpqEnabled() || isVrsEnabled()) {
                        return@Hooker true
                    }
                    chain.proceed()
                })
            count++
        }.onFailure { Log.w(TAG, "Failed to hook checkSupportGpuTuner on ${stubClass.name}", it) }

        runCatching {
            val m = stubClass.getMethod("getSupportVRSAppStatus")
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-vrs-apps-${stubClass.simpleName}")
                .intercept(XposedInterface.Hooker { chain ->
                    val original = chain.proceed() as? String
                    if (!isVrsEnabled()) return@Hooker original
                    val ctx = extractContext(chain.thisObject) ?: serviceCtx
                    if (ctx != null) ModuleLogger.bindXposedContext(ctx)
                    runCatching { buildExpandedVrsJson(original, ctx) }
                        .onFailure { Log.w(TAG, "Failed to expand VRS app status", it) }
                        .getOrDefault(original)
                })
            count++
        }.onFailure { Log.w(TAG, "Failed to hook getSupportVRSAppStatus on ${stubClass.name}", it) }

        runCatching {
            val m = stubClass.getMethod("getSupportUPQModeAppList")
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-upq-apps-${stubClass.simpleName}")
                .intercept(XposedInterface.Hooker { chain ->
                    val original = chain.proceed() as? String
                    if (!isUpqEnabled()) return@Hooker original
                    val ctx = extractContext(chain.thisObject) ?: serviceCtx
                    if (ctx != null) ModuleLogger.bindXposedContext(ctx)
                    runCatching { buildExpandedUpqJson(original) }
                        .onFailure { Log.w(TAG, "Failed to expand UPQ app list", it) }
                        .getOrDefault(original)
                })
            count++
        }.onFailure { Log.w(TAG, "Failed to hook getSupportUPQModeAppList on ${stubClass.name}", it) }

        // --- Snapdragon Hardware AI Frame Interpolation (GFRC / GPP) ---
        runCatching {
            val m = stubClass.getMethod("isSupportGameEnhancePkg", String::class.java)
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-gfrc-support-pkg-${stubClass.simpleName}")
                .intercept(XposedInterface.Hooker { chain ->
                    val original = chain.proceed() as? Int ?: 0
                    val pkg = chain.args.getOrNull(0) as? String
                    if (original == 0 && isGpuFrcEnabled() && isGppEligiblePackage(pkg)) {
                        return@Hooker 1
                    }
                    original
                })
            count++
        }

        runCatching {
            val m = stubClass.getMethod("getPictureEnhanceSupportType", String::class.java)
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-gfrc-support-types-${stubClass.simpleName}")
                .intercept(XposedInterface.Hooker { chain ->
                    val original = chain.proceed() as? IntArray
                    val pkg = chain.args.getOrNull(0) as? String
                    if (!isGpuFrcEnabled() || !isGppEligiblePackage(pkg)) {
                        return@Hooker original
                    }
                    if (original != null && 1 in original) {
                        return@Hooker original
                    }
                    val merged = LinkedHashSet<Int>()
                    original?.forEach { merged.add(it) }
                    merged.add(1) // 1 = FrameInsert (GFRC)
                    merged.toIntArray()
                })
            count++
        }

        runCatching {
            val m = stubClass.getMethod("getFrameInsertingOrSuperResolution", String::class.java)
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-gfrc-get-mode-${stubClass.simpleName}")
                .intercept(XposedInterface.Hooker { chain ->
                    val original = chain.proceed() as? Int ?: 0
                    val pkg = chain.args.getOrNull(0) as? String
                    if (original == 0 &&
                        isGpuFrcEnabled() &&
                        pkg != null &&
                        isGppEligiblePackage(pkg) &&
                        frcToggleStates[pkg] == true
                    ) {
                        return@Hooker 1
                    }
                    original
                })
            count++
        }

        runCatching {
            val m = stubClass.getMethod(
                "setFrameInsertingOrSuperResolution",
                String::class.java,
                Int::class.javaPrimitiveType
            )
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-gfrc-set-mode-${stubClass.simpleName}")
                .intercept(XposedInterface.Hooker { chain ->
                    val res = chain.proceed()
                    val pkg = chain.args.getOrNull(0) as? String
                    val type = chain.args.getOrNull(1) as? Int ?: 0
                    if (isGpuFrcEnabled() && pkg != null && isGppEligiblePackage(pkg)) {
                        val wantOn = (type == 1 || type == 4)
                        frcToggleStates[pkg] = wantOn
                        val ctx = extractContext(chain.thisObject) ?: serviceCtx
                        dispatchGfrcPropertySync(ctx, pkg, wantOn, "setFISR($type)")
                    }
                    res
                })
            count++
        }

        runCatching {
            val m = stubClass.getMethod(
                "setPictureEnhancement",
                String::class.java,
                Boolean::class.javaPrimitiveType
            )
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/joyose-gfrc-set-switch-${stubClass.simpleName}")
                .intercept(XposedInterface.Hooker { chain ->
                    val res = chain.proceed()
                    val pkg = chain.args.getOrNull(0) as? String
                    val enabled = chain.args.getOrNull(1) as? Boolean ?: false
                    if (isGpuFrcEnabled() && pkg != null && isGppEligiblePackage(pkg)) {
                        val effectiveOn = enabled && (frcToggleStates[pkg] != false)
                        if (!enabled && activeFrcPkg == pkg) {
                            val ctx = extractContext(chain.thisObject) ?: serviceCtx
                            dispatchGfrcPropertySync(ctx, pkg, false, "setSwitch(false)")
                        } else if (effectiveOn && frcToggleStates[pkg] == true) {
                            val ctx = extractContext(chain.thisObject) ?: serviceCtx
                            dispatchGfrcPropertySync(ctx, pkg, true, "setSwitch(true)")
                        }
                    }
                    res
                })
            count++
        }

        if (serviceCtx != null) {
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "JoyoseGpu",
                "Hooked runtime GPUTuner binder ${stubClass.name} ($count/8 methods)",
                context = serviceCtx
            )
        }
        return count
    }

    private fun isGppEligiblePackage(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        return pkg in loadGppAppList()
    }

    private fun loadGppAppList(): Set<String> {
        val file = File(GPP_APP_LIST_PATH)
        val mtime = runCatching { if (file.exists()) file.lastModified() else -1L }.getOrDefault(-1L)
        val cached = cachedGppAppList
        if (cached != null && mtime == cachedGppAppListMtime) {
            return cached
        }
        val parsed = LinkedHashSet<String>()
        if (mtime >= 0L) {
            runCatching {
                file.forEachLine { raw ->
                    val line = raw.trim()
                    if (line.isNotEmpty() && !line.startsWith("#") && line != "com.qcom.gpp.testapp") {
                        parsed.add(line)
                    }
                }
            }
        }
        val result = if (parsed.isNotEmpty()) parsed else GPP_FALLBACK_GAMES
        cachedGppAppList = result
        cachedGppAppListMtime = mtime
        return result
    }

    private fun dispatchGfrcPropertySync(
        context: Context?,
        pkg: String,
        enable: Boolean,
        trigger: String
    ) {
        if (enable) {
            activeFrcPkg = pkg
        } else if (activeFrcPkg == pkg) {
            activeFrcPkg = null
        }
        frcExecutor.execute {
            applyGfrcPropertiesIfNeeded(context, pkg, enable, trigger)
        }
    }

    private fun applyGfrcPropertiesIfNeeded(
        context: Context?,
        pkg: String,
        enable: Boolean,
        trigger: String
    ) {
        val targetEnable = if (enable) "0x22" else "0x21"
        val currentEnable = readSysProp(ThemePrefs.PROP_GAME_GPP_FRC_ENABLE)
        if (currentEnable.equals(targetEnable, ignoreCase = true)) {
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "JoyoseGpu",
                "GFRC already $targetEnable via native Joyose ($trigger, pkg=$pkg)",
                context = context
            )
            return
        }

        val platform = readSysProp("ro.board.platform").lowercase()
        val isSun = platform == "sun"
        val interpProp = if (isSun) ThemePrefs.PROP_GAME_GPP_SUN_INTERP else ThemePrefs.PROP_GAME_GPP_GFRC_INTERP
        val upscaleProp = if (isSun) ThemePrefs.PROP_GAME_GPP_SUN_UPSCALE else ThemePrefs.PROP_GAME_GPP_GFRC_UPSCALE
        val interpVal = if (enable) "1" else "0"

        // Step 1: Try direct SystemProperties.set inside Joyose first (zero root needed if SELinux permits).
        setSysProp(interpProp, interpVal)
        setSysProp(upscaleProp, "0")
        setSysProp(ThemePrefs.PROP_GAME_GPP_FRC_ENABLE, targetEnable)
        val afterDirect = readSysProp(ThemePrefs.PROP_GAME_GPP_FRC_ENABLE)
        if (afterDirect.equals(targetEnable, ignoreCase = true)) {
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "JoyoseGpu",
                "GFRC applied directly in Joyose ($trigger, pkg=$pkg, platform=$platform, enable=$afterDirect)",
                context = context
            )
            return
        }

        // Step 2: SELinux blocked Joyose from writing vendor.gpp.*; fall back to HyperSidebar PreviewProvider root channel.
        if (context == null) {
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "JoyoseGpu",
                "GFRC direct setprop failed (got '$afterDirect') and context is null ($trigger, pkg=$pkg)"
            )
            return
        }
        val reply = runCatching {
            val extras = Bundle().apply {
                putBoolean(PreviewProvider.EXTRA_FRC_ENABLE, enable)
                putString(PreviewProvider.EXTRA_FRC_PLATFORM, platform)
            }
            context.contentResolver.call(
                PreviewProvider.CONTENT_URI,
                PreviewProvider.METHOD_SET_GPU_FRC_ROOT,
                null,
                extras
            )
        }.getOrNull()
        val ok = reply?.getBoolean(PreviewProvider.EXTRA_FRC_OK, false) == true
        val diag = reply?.getString(PreviewProvider.EXTRA_FRC_DIAG).orEmpty()
        ModuleLogger.xposed(
            if (ok) LogEntryLevel.INFO else LogEntryLevel.WARN,
            "JoyoseGpu",
            "GFRC root fallback ${if (ok) "ok" else "failed"} ($trigger, pkg=$pkg, platform=$platform, diag=$diag)",
            context = context
        )
    }

    private fun readSysProp(key: String): String = runCatching {
        val m = Class.forName("android.os.SystemProperties")
            .getMethod("get", String::class.java, String::class.java)
        (m.invoke(null, key, "") as? String)?.trim().orEmpty()
    }.getOrDefault("")

    private fun setSysProp(key: String, value: String) {
        runCatching {
            val m = Class.forName("android.os.SystemProperties")
                .getMethod("set", String::class.java, String::class.java)
            m.invoke(null, key, value)
        }
    }

    private fun extractContext(stubInstance: Any?): Context? {
        if (stubInstance == null) return null
        val ctx = runCatching { outerServiceField?.get(stubInstance) as? Context }.getOrNull()
        return ctx?.applicationContext ?: ctx
    }

    internal fun buildExpandedVrsJson(original: String?, context: Context?): String {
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
        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "JoyoseGpu",
            "VRS app list expanded: native=${existing.size - added}, added=$added",
            context = context
        )
        return array.toString()
    }

    internal fun buildExpandedUpqJson(original: String?): String {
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
        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "JoyoseGpu",
            "UPQ app list expanded: native=${existing.size - added}, added=$added"
        )
        return array.toString()
    }

    private fun parseJsonArrayOrEmpty(raw: String?): JSONArray {
        if (raw.isNullOrBlank()) return JSONArray()
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    private fun loadAssetProfilePackages(context: Context): Set<String> {
        cachedAssetProfilePackages?.let { return it }
        val result = LinkedHashSet<String>()
        val sourceDir = if (context.packageName == ThemeEntry.JOYOSE_PACKAGE) {
            context.applicationInfo?.sourceDir
        } else {
            runCatching {
                context.packageManager.getApplicationInfo(ThemeEntry.JOYOSE_PACKAGE, 0).sourceDir
            }.getOrNull()
        }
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
