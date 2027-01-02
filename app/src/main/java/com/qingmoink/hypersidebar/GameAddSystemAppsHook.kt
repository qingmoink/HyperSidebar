package com.qingmoink.hypersidebar

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipFile

/**
 * Unlocks adding system apps (including official UI services without a desktop
 * launcher icon, such as `com.xiaomi.minigame` "小游戏服务" and `com.miui.hybrid`)
 * in HyperOS Game Space (`SelectGameActivity` / `SelectGameLandActivity`) while
 * preventing `GameModeSettingsActivity` from purging them on reload.
 *
 * All overrides are strictly scoped via a thread-local depth counter active
 * only inside the Game Space picker / settings loaders so SecurityCenter's
 * antivirus scanner and auto-game discovery remain completely untouched.
 */
internal object GameAddSystemAppsHook {
    private const val TAG = "HGT-AddSysApps"
    private const val SELECT_GAME_ACTIVITY = "com.miui.gamebooster.ui.SelectGameActivity"
    private const val SELECT_GAME_LAND_ACTIVITY = "com.miui.gamebooster.ui.SelectGameLandActivity"
    private const val GAME_MODE_SETTINGS_ACTIVITY =
        "com.miui.gamebooster.gamemode.GameModeSettingsActivity"
    private const val GAME_MANAGE_LOAD_COROUTINE =
        "com.miui.gamebooster.homepage.manage.GameManageRepository\$loadInstalledApps\$2"
    private const val MANAGE_APP_ENTRY_CLASS =
        "com.miui.gamebooster.homepage.manage.model.ManageAppEntry"
    private const val APP_PM_CLASS = "android.app.ApplicationPackageManager"

    /**
     * Curated iconless official services that host real user-facing mini-games /
     * quick-apps and have no desktop launcher icon of their own.
     */
    private val ICONLESS_ALLOWED_PACKAGES = setOf(
        "com.xiaomi.minigame",
        "com.miui.hybrid"
    )

    private val EXCLUDED_PACKAGES = setOf(
        // Core Android & shell / launcher / lockscreen
        "android",
        "com.android.systemui",
        "com.android.launcher",
        "com.android.launcher3",
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.mi.android.globallauncher-poco",
        "com.android.provision",
        "com.android.keyguard",
        "com.miui.aod",
        "com.miui.personalassistant",
        "com.xiaomi.misubscreenui",
        // Security / Game Turbo / module infrastructure
        "com.miui.securitycenter",
        "com.miui.securityadd",
        "com.miui.securitymanager",
        "com.miui.securitycore",
        "com.lbe.security.miui",
        "com.xiaomi.joyose",
        "com.xiaomi.macro",
        "com.miui.powerkeeper",
        "com.xiaomi.xmsf",
        "com.xiaomi.finddevice",
        "com.qingmoink.hypersidebar",
        // Telephony / Bluetooth / NFC / system dialogs & plumbing
        "com.android.phone",
        "com.android.incallui",
        "com.android.server.telecom",
        "com.android.stk",
        "com.android.bluetooth",
        "com.xiaomi.bluetooth",
        "com.android.nfc",
        "com.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.intentresolver",
        "com.android.printspooler",
        "com.android.vpndialogs",
        "com.android.shell",
        "com.android.externalstorage",
        "com.android.mtp",
        "com.android.certinstaller",
        "com.android.captiveportallogin",
        "com.android.companiondevicemanager",
        "com.android.credentialmanager",
        "com.android.wallpaperpicker",
        "com.android.wallpapercropper",
        "com.miui.miwallpaper",
        "com.miui.mishare.connectivity",
        "com.xiaomi.mibrain.speech",
        "com.miui.voiceassist",
        "com.miui.voiceassistProxy",
        "com.miui.core",
        "com.miui.rom",
        "com.miui.system",
        "com.miui.cit",
        "com.miui.daemon",
        "com.miui.analytics",
        "com.miui.cloudservice",
        "com.miui.cloudbackup",
        "com.miui.notification",
        "com.miui.freeform",
        "com.miui.contentcatcher",
        "com.miui.contentextension",
        "com.miui.phrase",
        "com.miui.securityinputmethod",
        "com.miui.accessibility",
        "com.miui.face",
        "com.android.traceur",
        "com.google.android.accessibility.switchaccess",
        "com.android.systemui.accessibility.accessibilitymenu",
        "com.google.android.marvin.talkback",
        "com.android.contactspicker"
    )

    private val scopeDepth = ThreadLocal<Int>()
    private val filterInitLock = Any()
    @Volatile
    private var filterInitialized = false
    @Volatile
    private var filterSummary = "pending"

    private inline fun <T> withScope(block: () -> T): T {
        val prev = scopeDepth.get() ?: 0
        scopeDepth.set(prev + 1)
        return try {
            block()
        } finally {
            if (prev <= 0) scopeDepth.remove() else scopeDepth.set(prev)
        }
    }

    private fun inScope(): Boolean = (scopeDepth.get() ?: 0) > 0

    fun install(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        apkPath: String?,
        isEnabled: () -> Boolean
    ) {
        val summary = ArrayList<String>()

        // 1. Scope entry hooks on SelectGameActivity & SelectGameLandActivity loaders
        var loaderHooks = 0
        for (activityName in arrayOf(SELECT_GAME_ACTIVITY, SELECT_GAME_LAND_ACTIVITY)) {
            val activityClass = runCatching {
                Class.forName(activityName, false, classLoader)
            }.getOrNull() ?: continue
            val shortName = activityName.substringAfterLast('.')
            for (inner in activityClass.declaredClasses) {
                val loadMethod = runCatching {
                    inner.getDeclaredMethod("loadInBackground")
                }.getOrNull() ?: continue
                runCatching {
                    loadMethod.isAccessible = true
                    xposed.hook(loadMethod)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/addsys-loader-$shortName-${inner.simpleName}")
                        .intercept(XposedInterface.Hooker { chain ->
                            if (!isEnabled()) return@Hooker chain.proceed()
                            ensureFilterHooked(xposed, classLoader, apkPath, isEnabled)
                            withScope { chain.proceed() }
                        })
                    loaderHooks++
                }
            }
        }
        summary.add("loaders=$loaderHooks")

        // 2. Scope entry hook on GameModeSettingsActivity list loader so added system apps
        //    are never purged when opening Game Space settings.
        var settingsHooks = 0
        val settingsClass = runCatching {
            Class.forName(GAME_MODE_SETTINGS_ACTIVITY, false, classLoader)
        }.getOrNull()
        if (settingsClass != null) {
            for (m in settingsClass.declaredMethods) {
                if (m.parameterCount == 0 && List::class.java.isAssignableFrom(m.returnType)) {
                    runCatching {
                        m.isAccessible = true
                        xposed.hook(m)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .setId("hgt-perftheme/addsys-settings-${m.name}")
                            .intercept(XposedInterface.Hooker { chain ->
                                if (!isEnabled()) return@Hooker chain.proceed()
                                ensureFilterHooked(xposed, classLoader, apkPath, isEnabled)
                                withScope { chain.proceed() }
                            })
                        settingsHooks++
                    }
                }
            }
        }
        summary.add("settings=$settingsHooks")

        // 3. Locate & hook the static (ApplicationInfo) -> Boolean filter method asynchronously
        //    so SecurityCenter startup pays zero DEX-scan latency; also guaranteed before first load.
        Thread({
            ensureFilterHooked(xposed, classLoader, apkPath, isEnabled)
        }, "HGT-AddSysAppsScan").apply { isDaemon = true }.start()

        // 4. Hook ApplicationPackageManager.getLaunchIntentForPackage(String) strictly inside
        //    our Game Space loader scope so official UI services without a desktop launcher icon
        //    (e.g. com.xiaomi.minigame, com.miui.hybrid) can also be added.
        runCatching {
            val pmClass = Class.forName(APP_PM_CLASS, false, classLoader)
            val m = pmClass.getMethod("getLaunchIntentForPackage", String::class.java)
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/addsys-launch-intent")
                .intercept(XposedInterface.Hooker { chain ->
                    val original = chain.proceed() as? Intent
                    if (original != null || !inScope() || !isEnabled()) {
                        return@Hooker original
                    }
                    val pkg = chain.args.getOrNull(0) as? String ?: return@Hooker null
                    if (isExcludedPackage(pkg)) return@Hooker null
                    if (pkg in ICONLESS_ALLOWED_PACKAGES) {
                        Intent(Intent.ACTION_MAIN).setPackage(pkg)
                    } else {
                        null
                    }
                })
            summary.add("launchIntent=ok")
        }.onFailure {
            summary.add("launchIntent=miss")
            Log.w(TAG, "Failed to hook getLaunchIntentForPackage", it)
        }

        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "AddSysApps",
            "Game Space system-app hooks installed (${summary.joinToString(", ")}, filter=$filterSummary, enabled=${isEnabled()})"
        )
    }

    /**
     * Hooks `com.miui.securityadd`'s modern HyperOS 3/4 Game Space manager
     * (`GameManageRepository.loadInstalledApps`) so system apps and official UI
     * services without a desktop launcher icon (e.g. `com.xiaomi.minigame`) are
     * appended alongside normal user apps when enabled.
     */
    fun installInSecurityAdd(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        isEnabled: () -> Boolean
    ) {
        val coroutineClass = runCatching {
            Class.forName(GAME_MANAGE_LOAD_COROUTINE, false, classLoader)
        }.getOrNull()
        val entryClass = runCatching {
            Class.forName(MANAGE_APP_ENTRY_CLASS, false, classLoader)
        }.getOrNull()
        if (coroutineClass == null || entryClass == null) {
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "AddSysApps",
                "SecurityAdd GameManageRepository not present on this ROM (coro=${coroutineClass != null}, entry=${entryClass != null})"
            )
            return
        }

        val invokeSuspend = runCatching {
            coroutineClass.getDeclaredMethod("invokeSuspend", Any::class.java)
        }.getOrNull()
        val entryCtor: Constructor<*>? = runCatching {
            entryClass.getDeclaredConstructor(
                String::class.java,
                String::class.java,
                Drawable::class.java,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                List::class.java,
                Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }
        }.getOrNull()
        val getPackageNameMethod = runCatching {
            entryClass.getMethod("getPackageName")
        }.getOrNull()
        val getAppNameMethod = runCatching {
            entryClass.getMethod("getAppName")
        }.getOrNull()

        if (invokeSuspend == null || entryCtor == null ||
            getPackageNameMethod == null || getAppNameMethod == null
        ) {
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "AddSysApps",
                "SecurityAdd GameManageRepository signature mismatch"
            )
            return
        }

        runCatching {
            invokeSuspend.isAccessible = true
            xposed.hook(invokeSuspend)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/secadd-load-installed-apps")
                .intercept(XposedInterface.Hooker { chain ->
                    val original = chain.proceed()
                    if (!isEnabled()) return@Hooker original
                    val baseList = original as? List<*> ?: return@Hooker original
                    val coroutineObj = chain.thisObject ?: return@Hooker original
                    val repo = runCatching {
                        coroutineObj.javaClass.getDeclaredField("this\$0").apply {
                            isAccessible = true
                        }.get(coroutineObj)
                    }.getOrNull() ?: return@Hooker original
                    val ctx = runCatching {
                        repo.javaClass.getDeclaredField("context").apply {
                            isAccessible = true
                        }.get(repo) as? Context
                    }.getOrNull() ?: return@Hooker original
                    ModuleLogger.bindXposedContext(ctx)

                    val hiddenApps = runCatching {
                        @Suppress("UNCHECKED_CAST")
                        (repo.javaClass.getDeclaredField("hiddenApps").apply {
                            isAccessible = true
                        }.get(repo) as? Collection<String>)?.toSet()
                    }.getOrNull().orEmpty()
                    val isProtectedMethod = runCatching {
                        repo.javaClass.getDeclaredMethod("isProtectedDataApp", String::class.java).apply {
                            isAccessible = true
                        }
                    }.getOrNull()

                    val existingPkgs = HashSet<String>(baseList.size * 2)
                    val merged = ArrayList<Any>(baseList.size + 64)
                    for (item in baseList) {
                        if (item != null) {
                            val pkg = runCatching { getPackageNameMethod.invoke(item) as? String }.getOrNull()
                            if (!pkg.isNullOrBlank()) {
                                // Deduplicate packages that declare multiple LAUNCHER activities
                                // (e.g. com.android.contacts: PeopleActivity + TwelveKeyDialer)
                                // and strip any core excluded package.
                                if (isExcludedPackage(pkg) || !existingPkgs.add(pkg)) continue
                            }
                            merged.add(item)
                        }
                    }

                    val pm = ctx.packageManager
                    val installed = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
                    var addedCount = 0
                    for (ai in installed) {
                        val pkg = ai.packageName ?: continue
                        if (pkg in existingPkgs || pkg in hiddenApps || isExcludedPackage(pkg)) continue
                        val protectedApp = runCatching {
                            isProtectedMethod?.invoke(repo, pkg) as? Boolean ?: false
                        }.getOrDefault(false)
                        if (protectedApp) continue
                        // Query CATEGORY_LAUNCHER strictly (unlike getLaunchIntentForPackage, which
                        // also matches CATEGORY_INFO packages such as System Tracing & Switch Access).
                        val launchableOrUi = runCatching {
                            hasLauncherActivity(pm, pkg) || pkg in ICONLESS_ALLOWED_PACKAGES
                        }.getOrDefault(false)
                        if (!launchableOrUi) continue

                        val label = runCatching {
                            pm.getApplicationLabel(ai).toString().trim()
                        }.getOrNull().takeUnless { it.isNullOrBlank() } ?: pkg
                        val icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull()
                        val entry = runCatching {
                            entryCtor.newInstance(
                                pkg,
                                label,
                                icon,
                                false,
                                false,
                                emptyList<Int>(),
                                false
                            )
                        }.getOrNull() ?: continue
                        merged.add(entry)
                        existingPkgs.add(pkg)
                        addedCount++
                    }

                    if (addedCount > 0) {
                        merged.sortWith { a, b ->
                            val na = runCatching { getAppNameMethod.invoke(a) as? String }.getOrNull().orEmpty()
                            val nb = runCatching { getAppNameMethod.invoke(b) as? String }.getOrNull().orEmpty()
                            na.compareTo(nb)
                        }
                        ModuleLogger.xposed(
                            LogEntryLevel.INFO,
                            "AddSysApps",
                            "Appended $addedCount system/official apps to Game Space manager (total=${merged.size})",
                            context = ctx
                        )
                    }
                    merged
                })
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "AddSysApps",
                "SecurityAdd GameManageRepository hook installed (enabled=${isEnabled()})"
            )
        }.onFailure {
            Log.w(TAG, "Failed to hook SecurityAdd GameManageRepository", it)
        }
    }

    private fun ensureFilterHooked(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        apkPath: String?,
        isEnabled: () -> Boolean
    ) {
        if (filterInitialized) return
        synchronized(filterInitLock) {
            if (filterInitialized) return
            val filterMethod = findSystemFilterMethod(classLoader, apkPath)
            if (filterMethod != null) {
                runCatching {
                    filterMethod.isAccessible = true
                    xposed.hook(filterMethod)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/addsys-filter-${filterMethod.declaringClass.simpleName}-${filterMethod.name}")
                        .intercept(XposedInterface.Hooker { chain ->
                            if (inScope() && isEnabled()) {
                                val ai = chain.args.getOrNull(0) as? ApplicationInfo
                                if (ai != null && !isExcludedPackage(ai.packageName)) {
                                    return@Hooker true
                                }
                            }
                            chain.proceed()
                        })
                    filterSummary = "${filterMethod.declaringClass.simpleName}.${filterMethod.name}"
                    ModuleLogger.xposed(
                        LogEntryLevel.INFO,
                        "AddSysApps",
                        "Hooked Game Space system-app filter: $filterSummary"
                    )
                }.onFailure {
                    filterSummary = "err"
                    Log.w(TAG, "Failed to hook system app filter method", it)
                }
            } else {
                filterSummary = "miss"
                ModuleLogger.xposed(
                    LogEntryLevel.WARN,
                    "AddSysApps",
                    "Failed to locate Game Space system-app filter method"
                )
            }
            filterInitialized = true
        }
    }

    private fun hasLauncherActivity(pm: PackageManager, pkg: String): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(pkg)
        }
        return runCatching { pm.queryIntentActivities(intent, 0).isNotEmpty() }.getOrDefault(false)
    }

    private fun isExcludedPackage(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return true
        if (pkg in EXCLUDED_PACKAGES) return true
        if (pkg.startsWith("com.android.internal.")) return true
        if (pkg.startsWith("com.android.providers.") && pkg != "com.android.providers.downloads.ui") return true
        if (pkg.startsWith("com.google.android.overlay.")) return true
        if (pkg.startsWith("com.qualcomm.") || pkg.startsWith("com.qti.")) return true
        if (pkg.contains(".overlay") || pkg.contains(".auto_generated_rro")) return true
        return false
    }

    private fun findSystemFilterMethod(classLoader: ClassLoader, apkPath: String?): Method? {
        // 1. Version-proof DEX discovery: inspect SelectGameActivity's inner AsyncTaskLoader
        //    to find the exact static boolean(ApplicationInfo) predicate it invokes.
        if (!apkPath.isNullOrBlank()) {
            val pair = runCatching { findFilterMethodRefInApk(apkPath) }.getOrNull()
            if (pair != null) {
                val m = runCatching {
                    Class.forName(pair.first, false, classLoader)
                        .getDeclaredMethod(pair.second, ApplicationInfo::class.java)
                }.getOrNull()
                if (m != null && Modifier.isStatic(m.modifiers) && m.returnType == Boolean::class.javaPrimitiveType) {
                    return m
                }
            }
        }

        // 2. Direct fallback for known HyperOS 3/4 SecurityCenter mapping (com.miui.common.utils.q1.U)
        val known = runCatching {
            Class.forName("com.miui.common.utils.q1", false, classLoader)
                .getDeclaredMethod("U", ApplicationInfo::class.java)
        }.getOrNull()
        if (known != null && Modifier.isStatic(known.modifiers) && known.returnType == Boolean::class.javaPrimitiveType) {
            return known
        }
        return null
    }

    private fun findFilterMethodRefInApk(apkPath: String): Pair<String, String>? {
        val targetPrefixes = arrayOf(
            "Lcom/miui/gamebooster/ui/SelectGameActivity$",
            "Lcom/miui/gamebooster/ui/SelectGameLandActivity$"
        )
        ZipFile(File(apkPath)).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (!name.startsWith("classes") || !name.endsWith(".dex") || '/' in name) continue
                val dex = zip.getInputStream(entry).use { it.readBytes() }
                val found = scanDexForSelectGameFilter(dex, targetPrefixes)
                if (found != null) return found
            }
        }
        return null
    }

    private fun scanDexForSelectGameFilter(
        dex: ByteArray,
        targetPrefixes: Array<String>
    ): Pair<String, String>? {
        if (dex.size < 112) return null
        val buf = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN)
        val stringIdsOff = buf.getInt(60)
        val typeIdsSize = buf.getInt(64)
        val typeIdsOff = buf.getInt(68)
        val protoIdsSize = buf.getInt(72)
        val protoIdsOff = buf.getInt(76)
        val methodIdsSize = buf.getInt(88)
        val methodIdsOff = buf.getInt(92)
        val classDefsSize = buf.getInt(96)
        val classDefsOff = buf.getInt(100)

        // Find proto id matching (Landroid/content/pm/ApplicationInfo;)Z
        val matchingProtoIds = HashSet<Int>()
        for (p in 0 until protoIdsSize) {
            val pOff = protoIdsOff + p * 12
            val retTypeIdx = buf.getInt(pOff + 4)
            val paramsOff = buf.getInt(pOff + 8)
            if (paramsOff == 0 || retTypeIdx !in 0 until typeIdsSize) continue
            val retDesc = readTypeDesc(dex, buf, stringIdsOff, typeIdsOff, retTypeIdx)
            if (retDesc != "Z") continue
            val paramCount = buf.getInt(paramsOff)
            if (paramCount != 1) continue
            val p0Idx = buf.getShort(paramsOff + 4).toInt() and 0xFFFF
            if (p0Idx !in 0 until typeIdsSize) continue
            val p0Desc = readTypeDesc(dex, buf, stringIdsOff, typeIdsOff, p0Idx)
            if (p0Desc == "Landroid/content/pm/ApplicationInfo;") {
                matchingProtoIds.add(p)
            }
        }
        if (matchingProtoIds.isEmpty()) return null

        val posHolder = IntArray(1)
        for (i in 0 until classDefsSize) {
            val defOff = classDefsOff + i * 32
            if (defOff + 32 > dex.size) break
            val classIdx = buf.getInt(defOff)
            val classDataOff = buf.getInt(defOff + 24)
            if (classDataOff <= 0 || classDataOff >= dex.size || classIdx !in 0 until typeIdsSize) {
                continue
            }
            val classDesc = readTypeDesc(dex, buf, stringIdsOff, typeIdsOff, classIdx) ?: continue
            if (targetPrefixes.none { classDesc.startsWith(it) }) continue

            posHolder[0] = classDataOff
            val sf = readUleb128(dex, posHolder)
            val iff = readUleb128(dex, posHolder)
            val dm = readUleb128(dex, posHolder)
            val vm = readUleb128(dex, posHolder)
            repeat(sf + iff) {
                readUleb128(dex, posHolder)
                readUleb128(dex, posHolder)
            }

            for (methodCount in intArrayOf(dm, vm)) {
                var midx = 0
                repeat(methodCount) {
                    midx += readUleb128(dex, posHolder)
                    readUleb128(dex, posHolder)
                    val codeOff = readUleb128(dex, posHolder)
                    if (codeOff > 0 && codeOff + 16 <= dex.size) {
                        val insnsSize = buf.getInt(codeOff + 12)
                        val insnsStart = codeOff + 16
                        if (insnsSize > 0 && insnsStart + insnsSize * 2 <= dex.size) {
                            var pc = 0
                            while (pc < insnsSize) {
                                val w0 = buf.getShort(insnsStart + pc * 2).toInt() and 0xFFFF
                                if (w0 == 0x0100 && pc + 2 < insnsSize) {
                                    val sz = buf.getShort(insnsStart + (pc + 1) * 2).toInt() and 0xFFFF
                                    pc += 4 + sz * 2
                                    continue
                                } else if (w0 == 0x0200 && pc + 2 < insnsSize) {
                                    val sz = buf.getShort(insnsStart + (pc + 1) * 2).toInt() and 0xFFFF
                                    pc += 2 + sz * 4
                                    continue
                                } else if (w0 == 0x0300 && pc + 4 <= insnsSize) {
                                    val ew = buf.getShort(insnsStart + (pc + 1) * 2).toInt() and 0xFFFF
                                    val sz = buf.getInt(insnsStart + (pc + 2) * 2)
                                    pc += 4 + (sz * ew + 1) / 2
                                    continue
                                }
                                val op = w0 and 0xFF
                                if ((op == 0x71 || op == 0x77) && pc + 2 < insnsSize) {
                                    // invoke-static / invoke-static/range
                                    val calledMid = buf.getShort(insnsStart + (pc + 1) * 2).toInt() and 0xFFFF
                                    if (calledMid in 0 until methodIdsSize) {
                                        val mOff = methodIdsOff + calledMid * 8
                                        val protoIdx = buf.getShort(mOff + 2).toInt() and 0xFFFF
                                        if (protoIdx in matchingProtoIds) {
                                            val ownerIdx = buf.getShort(mOff).toInt() and 0xFFFF
                                            val nameIdx = buf.getInt(mOff + 4)
                                            val ownerDesc = readTypeDesc(dex, buf, stringIdsOff, typeIdsOff, ownerIdx)
                                            val mName = readDexString(dex, buf, stringIdsOff, nameIdx)
                                            if (ownerDesc != null && mName != null &&
                                                ownerDesc.startsWith("Lcom/miui/") &&
                                                ownerDesc.endsWith(";")
                                            ) {
                                                val clsName = ownerDesc.substring(1, ownerDesc.length - 1)
                                                    .replace('/', '.')
                                                return clsName to mName
                                            }
                                        }
                                    }
                                }
                                pc += dalvikInsnUnits(op)
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun readTypeDesc(
        dex: ByteArray,
        buf: ByteBuffer,
        stringIdsOff: Int,
        typeIdsOff: Int,
        typeIdx: Int
    ): String? {
        val strIdx = buf.getInt(typeIdsOff + typeIdx * 4)
        return readDexString(dex, buf, stringIdsOff, strIdx)
    }

    private fun readDexString(dex: ByteArray, buf: ByteBuffer, stringIdsOff: Int, idx: Int): String? {
        if (idx < 0) return null
        val offPos = stringIdsOff + idx * 4
        if (offPos + 4 > dex.size) return null
        val dataOff = buf.getInt(offPos)
        if (dataOff <= 0 || dataOff >= dex.size) return null
        val p = IntArray(1).apply { this[0] = dataOff }
        readUleb128(dex, p)
        val start = p[0]
        var end = start
        while (end < dex.size && dex[end].toInt() != 0) end++
        return String(dex, start, end - start, StandardCharsets.UTF_8)
    }

    private fun readUleb128(data: ByteArray, pos: IntArray): Int {
        var result = 0
        var shift = 0
        var p = pos[0]
        while (p < data.size) {
            val b = data[p++].toInt() and 0xFF
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
        }
        pos[0] = p
        return result
    }

    private fun dalvikInsnUnits(op: Int): Int = when (op) {
        0x00, 0x01, 0x04, 0x07, in 0x0a..0x12, 0x1d, 0x1e, 0x21, 0x27, 0x28,
        in 0x7b..0x8f, in 0xb0..0xcf -> 1
        0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20,
        0x22, 0x23, 0x29, in 0x2d..0x3d, in 0x44..0x6d, in 0x90..0xaf, in 0xd0..0xe2 -> 2
        0x03, 0x06, 0x09, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c,
        in 0x6e..0x78 -> 3
        0x18 -> 5
        else -> 1
    }
}
