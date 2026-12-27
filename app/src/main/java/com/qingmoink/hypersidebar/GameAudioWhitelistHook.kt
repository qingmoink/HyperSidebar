package com.qingmoink.hypersidebar

import android.content.Context
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Hooks MIUI/HyperOS system_server's [com.android.server.audio.AudioGameEffect]
 * so games not listed in `/odm/etc/audio_game_effect_items.xml` can still use
 * the native Game Audio Effect (including BOSE / Xiaomi immersive sound DSP
 * tuning) with the standard universal game profile (`0-100-2-0`).
 *
 * All native whitelisted packages (including FPS games with custom footstep
 * profiles) are left completely untouched.
 */
internal object GameAudioWhitelistHook {
    private const val TAG = "HGT-AudioGameEffect"
    private const val TARGET_CLASS = "com.android.server.audio.AudioGameEffect"
    private const val UNIVERSAL_GAME_PARAM = "0-100-2-0"
    private const val GAME_CACHE_TTL_MS = 30_000L
    private const val GAME_NEGATIVE_CACHE_TTL_MS = 2_000L

    private val NON_GAME_PREFIXES = arrayOf(
        "android",
        "com.android.",
        "com.miui.",
        "com.xiaomi.xmsf",
        "com.xiaomi.market",
        "com.xiaomi.account",
        "com.xiaomi.finddevice",
        "com.xiaomi.joyose",
        "com.xiaomi.macro",
        "com.xiaomi.migameservice",
        "com.xiaomi.misettings",
        "com.qingmoink.hypersidebar"
    )

    private val lock = Any()
    private var instanceRef: WeakReference<Any>? = null
    private var preparedConfigHash: Int = 0
    private var universalIndex: Int = -1
    private val nativePackages = ConcurrentHashMap.newKeySet<String>()
    private val injectedPackages = ConcurrentHashMap.newKeySet<String>()
    private val gameDecisionCache = ConcurrentHashMap<String, Pair<Boolean, Long>>()

    // Cached reflection handles
    private var fContext: Field? = null
    private var fGameEffectConfig: Field? = null
    private var fCurrentEnablePkg: Field? = null
    private var fMainDisplayForegroundPkg: Field? = null
    private var fIsEffectOn: Field? = null
    private var fEnablePackages: Field? = null
    private var fGameEffects: Field? = null
    private var fDeviceEffects: Field? = null
    private var mStopGameEffect: Method? = null
    private var mSendMsgDelay: Method? = null

    @Volatile
    private var enabledProvider: (() -> Boolean)? = null

    fun install(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        isUnlockEnabled: () -> Boolean
    ) {
        enabledProvider = isUnlockEnabled
        val targetClass = try {
            Class.forName(TARGET_CLASS, false, classLoader)
        } catch (_: ClassNotFoundException) {
            Log.i(TAG, "AudioGameEffect not present on this ROM; skipping system hook")
            return
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load AudioGameEffect", t)
            return
        }

        if (!resolveFields(targetClass)) {
            Log.w(TAG, "AudioGameEffect fields missing; skipping system hook")
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "AudioWhitelist",
                "AudioGameEffect fields missing on this ROM; system hook skipped"
            )
            return
        }

        // 1. Hook initConfigurations() to snapshot native whitelist & prepare thread-safe maps
        runCatching {
            val initConfig = targetClass.getDeclaredMethod("initConfigurations")
            initConfig.isAccessible = true
            xposed.hook(initConfig)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/sys-audio-init")
                .intercept(XposedInterface.Hooker { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { instance ->
                        runCatching { prepareInstance(instance, forceReset = true) }
                            .onFailure { Log.w(TAG, "prepareInstance failed", it) }
                    }
                    res
                })
        }.onFailure { Log.w(TAG, "Failed to hook initConfigurations", it) }

        // 2. Hook isPackageEnabled(String) to admit non-whitelisted games on demand
        runCatching {
            val isPkgEnabled = targetClass.getDeclaredMethod("isPackageEnabled", String::class.java)
            isPkgEnabled.isAccessible = true
            xposed.hook(isPkgEnabled)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/sys-audio-pkg-enabled")
                .intercept(XposedInterface.Hooker { chain ->
                    val instance = chain.thisObject
                    val pkg = chain.args.getOrNull(0) as? String
                    if (pkg.isNullOrEmpty()) return@Hooker false
                    val original = (chain.proceed() as? Boolean) == true
                    if (instance == null) return@Hooker original

                    runCatching { prepareInstance(instance, forceReset = false) }

                    // Native whitelisted packages always keep stock behavior untouched.
                    if (pkg in nativePackages) return@Hooker original

                    val unlockActive = runCatching { enabledProvider?.invoke() == true }.getOrDefault(false)
                    if (!unlockActive) {
                        // If this package was previously injected and user turned the toggle off,
                        // let ForegroundInfoReceiver stop the effect cleanly if it was the last pkg,
                        // otherwise remove it immediately.
                        if (pkg in injectedPackages) {
                            removeInjectedPackage(instance, pkg)
                            val curPkg = runCatching { fCurrentEnablePkg?.get(instance) as? String }.getOrNull()
                            return@Hooker (curPkg == pkg)
                        }
                        return@Hooker false
                    }

                    if (original) return@Hooker true

                    val ctx = runCatching { fContext?.get(instance) as? Context }.getOrNull()
                        ?: return@Hooker false
                    ModuleLogger.bindXposedContext(ctx)
                    if (isGamePackage(ctx, pkg)) {
                        if (injectPackage(instance, pkg)) {
                            ModuleLogger.xposed(
                                LogEntryLevel.INFO,
                                "AudioWhitelist",
                                "Admitted non-whitelisted game for AudioGameEffect: $pkg",
                                context = ctx
                            )
                            return@Hooker true
                        }
                    }
                    false
                })
        }.onFailure { Log.w(TAG, "Failed to hook isPackageEnabled", it) }

        // 3. Hook isAudioGameEffectSupported() so toggling on while already inside a game
        //    takes effect immediately when the user opens the Game Turbo sidebar.
        runCatching {
            val isSupported = targetClass.getDeclaredMethod("isAudioGameEffectSupported")
            isSupported.isAccessible = true
            xposed.hook(isSupported)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/sys-audio-supported")
                .intercept(XposedInterface.Hooker { chain ->
                    val instance = chain.thisObject
                    if (instance != null) {
                        runCatching {
                            val ctx = fContext?.get(instance) as? Context
                            if (ctx != null) ModuleLogger.bindXposedContext(ctx)
                            prepareInstance(instance, forceReset = false)
                            val unlockActive = enabledProvider?.invoke() == true
                            if (unlockActive) {
                                val effectOn = (fIsEffectOn?.get(instance) as? Boolean) == true
                                maybeAdmitCurrentForeground(instance, startEffect = !effectOn)
                            }
                        }
                    }
                    chain.proceed()
                })
        }.onFailure { Log.w(TAG, "Failed to hook isAudioGameEffectSupported", it) }

        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "AudioWhitelist",
            "AudioGameEffect whitelist bypass hooks installed in system_server"
        )
    }

    fun onUnlockStateChanged(enabled: Boolean) {
        val instance = instanceRef?.get() ?: return
        runCatching {
            prepareInstance(instance, forceReset = false)
            if (enabled) {
                maybeAdmitCurrentForeground(instance, startEffect = true)
            } else {
                clearAllInjected(instance)
            }
        }.onFailure { Log.w(TAG, "onUnlockStateChanged failed", it) }
    }

    private fun resolveFields(targetClass: Class<*>): Boolean {
        return runCatching {
            fContext = targetClass.getDeclaredField("mContext").apply { isAccessible = true }
            fGameEffectConfig = targetClass.getDeclaredField("mGameEffectConfig").apply { isAccessible = true }
            fCurrentEnablePkg = targetClass.getDeclaredField("mCurrentEnablePkg").apply { isAccessible = true }
            fMainDisplayForegroundPkg = runCatching {
                targetClass.getDeclaredField("mMainDisplayForegroundPkg").apply { isAccessible = true }
            }.getOrNull()
            fIsEffectOn = runCatching {
                targetClass.getDeclaredField("isEffectOn").apply { isAccessible = true }
            }.getOrNull()
            mStopGameEffect = runCatching {
                targetClass.getDeclaredMethod("stopGameEffect").apply { isAccessible = true }
            }.getOrNull()
            mSendMsgDelay = runCatching {
                targetClass.getDeclaredMethod(
                    "sendMsgDelay",
                    Int::class.javaPrimitiveType,
                    Long::class.javaPrimitiveType
                ).apply { isAccessible = true }
            }.getOrNull()
            fContext != null && fGameEffectConfig != null && fCurrentEnablePkg != null
        }.getOrDefault(false)
    }

    @Suppress("UNCHECKED_CAST")
    private fun prepareInstance(instance: Any, forceReset: Boolean) {
        synchronized(lock) {
            instanceRef = WeakReference(instance)
            val config = fGameEffectConfig?.get(instance) ?: return
            val configHash = System.identityHashCode(config)
            if (!forceReset && configHash == preparedConfigHash && universalIndex >= 0) {
                return
            }
            val cfgClass = config.javaClass
            if (fEnablePackages == null) {
                fEnablePackages = cfgClass.getDeclaredField("mEnablePackages").apply { isAccessible = true }
                fGameEffects = cfgClass.getDeclaredField("mGameEffects").apply { isAccessible = true }
                fDeviceEffects = cfgClass.getDeclaredField("mDeviceEffects").apply { isAccessible = true }
            }

            val rawEnable = fEnablePackages?.get(config) as? Collection<String?> ?: return
            val rawGameEffects = fGameEffects?.get(config) as? Map<String?, Int?> ?: return
            val rawDeviceEffects = fDeviceEffects?.get(config) as? MutableMap<String, ArrayList<String>> ?: return

            // Upgrade Set/Map to null-safe concurrent implementations:
            // Stock HashSet/HashMap accept null lookups (e.g. ForegroundInfoReceiver passes
            // null mLastForegroundPackageName during boot), whereas raw ConcurrentHashMap
            // throws NullPointerException on null keys and crashes system_server.
            val concurrentEnable = NullSafeStringSet()
            nativePackages.clear()
            for (pkg in rawEnable) {
                if (!pkg.isNullOrEmpty()) {
                    concurrentEnable.add(pkg)
                    nativePackages.add(pkg)
                }
            }
            fEnablePackages?.set(config, concurrentEnable)

            val concurrentGameEffects = NullSafeEffectMap()
            for ((pkg, idx) in rawGameEffects) {
                if (!pkg.isNullOrEmpty() && idx != null) {
                    concurrentGameEffects[pkg] = idx
                }
            }
            fGameEffects?.set(config, concurrentGameEffects)
            injectedPackages.clear()

            // Align headsets and speaker lists and append one dedicated universal profile slot.
            val headsets = rawDeviceEffects["headsets"] ?: ArrayList<String>().also {
                rawDeviceEffects["headsets"] = it
            }
            val speaker = rawDeviceEffects["speaker"] ?: ArrayList<String>().also {
                rawDeviceEffects["speaker"] = it
            }
            val alignedSize = maxOf(headsets.size, speaker.size)
            while (headsets.size < alignedSize) headsets.add("null")
            while (speaker.size < alignedSize) speaker.add("null")
            headsets.add(UNIVERSAL_GAME_PARAM)
            speaker.add(UNIVERSAL_GAME_PARAM)
            universalIndex = alignedSize
            preparedConfigHash = configHash

            Log.i(
                TAG,
                "Prepared AudioGameEffect config: native=${nativePackages.size}, universalIndex=$universalIndex"
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun injectPackage(instance: Any, pkg: String): Boolean {
        synchronized(lock) {
            if (universalIndex < 0) return false
            val config = fGameEffectConfig?.get(instance) ?: return false
            val enableSet = fEnablePackages?.get(config) as? MutableSet<String> ?: return false
            val gameEffects = fGameEffects?.get(config) as? MutableMap<String, Int> ?: return false
            gameEffects[pkg] = universalIndex
            enableSet.add(pkg)
            injectedPackages.add(pkg)
            return true
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun removeInjectedPackage(instance: Any, pkg: String) {
        synchronized(lock) {
            val config = fGameEffectConfig?.get(instance) ?: return
            val enableSet = fEnablePackages?.get(config) as? MutableSet<String>
            val gameEffects = fGameEffects?.get(config) as? MutableMap<String, Int>
            if (pkg !in nativePackages) {
                enableSet?.remove(pkg)
                gameEffects?.remove(pkg)
            }
            injectedPackages.remove(pkg)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun clearAllInjected(instance: Any) {
        var shouldStop = false
        synchronized(lock) {
            val config = fGameEffectConfig?.get(instance)
            val enableSet = config?.let { fEnablePackages?.get(it) as? MutableSet<String> }
            val gameEffects = config?.let { fGameEffects?.get(it) as? MutableMap<String, Int> }
            val currentPkg = runCatching { fCurrentEnablePkg?.get(instance) as? String }.getOrNull()
            for (pkg in injectedPackages) {
                if (pkg !in nativePackages) {
                    enableSet?.remove(pkg)
                    gameEffects?.remove(pkg)
                }
                if (pkg == currentPkg) {
                    shouldStop = true
                }
            }
            injectedPackages.clear()
            if (shouldStop) {
                runCatching { fCurrentEnablePkg?.set(instance, "") }
            }
        }
        if (shouldStop) {
            runCatching {
                val effectOn = (fIsEffectOn?.get(instance) as? Boolean) == true
                if (effectOn) {
                    mStopGameEffect?.invoke(instance)
                }
            }
            Log.i(TAG, "Disabled AudioGameEffect whitelist bypass and stopped active injected effect")
        }
    }

    private fun maybeAdmitCurrentForeground(instance: Any, startEffect: Boolean) {
        val ctx = runCatching { fContext?.get(instance) as? Context }.getOrNull() ?: return
        val fgPkg = runCatching {
            (fMainDisplayForegroundPkg?.get(instance) as? String)?.takeIf { it.isNotEmpty() }
                ?: Settings.Secure.getString(ctx.contentResolver, "gb_boosting_pkg_name")
                    ?.takeIf { it.isNotEmpty() && it != "null" }
        }.getOrNull() ?: return
        if (fgPkg in nativePackages) return
        if (!isGamePackage(ctx, fgPkg)) return
        if (injectPackage(instance, fgPkg)) {
            val cur = runCatching { fCurrentEnablePkg?.get(instance) as? String }.getOrNull()
            if (cur.isNullOrEmpty()) {
                runCatching { fCurrentEnablePkg?.set(instance, fgPkg) }
            }
            if (startEffect) {
                // MSG_START_GAME_EFFECT = 2
                runCatching { mSendMsgDelay?.invoke(instance, 2, 0L) }
            }
        }
    }

    private fun isGamePackage(context: Context, pkg: String): Boolean {
        if (pkg.isBlank() || pkg == "null") return false
        for (prefix in NON_GAME_PREFIXES) {
            if (pkg == prefix || pkg.startsWith(prefix)) return false
        }

        // Fast-path 1: Game Turbo is actively boosting this exact package right now.
        val cr = context.contentResolver
        val activeBoosting = runCatching {
            Settings.Secure.getInt(cr, "gb_boosting", 0) == 1 &&
                Settings.Secure.getString(cr, "gb_boosting_pkg_name") == pkg
        }.getOrDefault(false)
        if (activeBoosting) {
            gameDecisionCache[pkg] = true to System.currentTimeMillis()
            return true
        }

        // Fast-path 2: Cached decision within TTL (short TTL for negative decisions so games
        // launched slightly before Game Turbo sets gb_boosting=1 are admitted promptly).
        val now = System.currentTimeMillis()
        gameDecisionCache[pkg]?.let { (cached, ts) ->
            val ttl = if (cached) GAME_CACHE_TTL_MS else GAME_NEGATIVE_CACHE_TTL_MS
            if (now - ts < ttl) return cached
        }

        // Check 3: Recorded in Game Turbo's cross-process performance table.
        val inGameTurboTable = runCatching {
            Settings.Secure.getInt(cr, "gamebooster_perf_level_cross_process_$pkg", -1) != -1
        }.getOrDefault(false)
        if (inGameTurboTable) {
            gameDecisionCache[pkg] = true to now
            return true
        }

        // Check 4: APK declares Android game category or legacy FLAG_IS_GAME.
        val isManifestGame = runCatching {
            val ai = context.packageManager.getApplicationInfo(pkg, 0)
            @Suppress("DEPRECATION")
            ai.category == ApplicationInfo.CATEGORY_GAME ||
                (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
        }.getOrDefault(false)
        gameDecisionCache[pkg] = isManifestGame to now
        return isManifestGame
    }

    /**
     * Thread-safe [MutableSet] backed by [ConcurrentHashMap] that safely ignores `null`
     * queries and mutations, matching [java.util.HashSet] null semantics without
     * throwing [NullPointerException] or [ConcurrentModificationException].
     */
    private class NullSafeStringSet : java.util.AbstractSet<String?>() {
        private val map = ConcurrentHashMap<String, Boolean>()

        override val size: Int get() = map.size

        override fun contains(element: String?): Boolean {
            if (element == null) return false
            return map.containsKey(element)
        }

        override fun add(element: String?): Boolean {
            if (element == null) return false
            return map.put(element, java.lang.Boolean.TRUE) == null
        }

        override fun remove(element: String?): Boolean {
            if (element == null) return false
            return map.remove(element) != null
        }

        override fun clear() {
            map.clear()
        }

        override fun iterator(): MutableIterator<String?> {
            @Suppress("UNCHECKED_CAST")
            return map.keys.iterator() as MutableIterator<String?>
        }
    }

    /**
     * Thread-safe [MutableMap] backed by [ConcurrentHashMap] that safely handles `null`
     * keys/values on lookup and mutation, matching [java.util.HashMap] null semantics.
     */
    private class NullSafeEffectMap : java.util.AbstractMap<String?, Int?>() {
        private val map = ConcurrentHashMap<String, Int>()

        override val size: Int get() = map.size

        override fun containsKey(key: String?): Boolean {
            if (key == null) return false
            return map.containsKey(key)
        }

        override fun containsValue(value: Int?): Boolean {
            if (value == null) return false
            return map.containsValue(value)
        }

        override fun get(key: String?): Int? {
            if (key == null) return null
            return map[key]
        }

        override fun getOrDefault(key: String?, defaultValue: Int?): Int? {
            if (key == null) return defaultValue
            return map[key] ?: defaultValue
        }

        override fun put(key: String?, value: Int?): Int? {
            if (key == null || value == null) return null
            return map.put(key, value)
        }

        override fun remove(key: String?): Int? {
            if (key == null) return null
            return map.remove(key)
        }

        override fun clear() {
            map.clear()
        }

        override val entries: MutableSet<MutableMap.MutableEntry<String?, Int?>>
            get() {
                @Suppress("UNCHECKED_CAST")
                return map.entries as MutableSet<MutableMap.MutableEntry<String?, Int?>>
            }
    }
}
