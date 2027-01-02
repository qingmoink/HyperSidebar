package com.qingmoink.hypersidebar

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * Entry point for the add-on theme.
 *
 * The host game toolbox is a floating overlay in com.miui.securitycenter:ui.
 * Its content view, GameToolboxMainView, is handed its root container through
 * setRootView(<version-specific container>).  Hooking that method is much less
 * version-sensitive than hooking the obfuscated container class itself.
 */
class ThemeEntry : XposedModule() {
    private val mainHandler: Handler by lazy(LazyThreadSafetyMode.NONE) {
        Handler(Looper.getMainLooper())
    }
    private val sessions = WeakHashMap<ViewGroup, PanelTheme>()
    private val videoSessions = WeakHashMap<ViewGroup, Boolean>()
    private val dockSessions = WeakHashMap<ViewGroup, Boolean>()
    private val turboLayoutsTracked = WeakHashMap<ViewGroup, Boolean>()
    private var remotePrefs: SharedPreferences? = null
    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    @Volatile
    private var themeEnabled = true
    @Volatile
    private var visibleMetrics: Set<SidebarMetric> = SidebarMetric.DEFAULT_ENABLED
    @Volatile
    private var detailedCoreUsage = false
    @Volatile
    private var chartMetric: ChartMetric = ChartMetric.DEFAULT
    @Volatile
    private var hideGameHeader: Boolean = false
    @Volatile
    private var sidebarMaterial: SidebarMaterialStyle = SidebarMaterialStyle.DEFAULT
    @Volatile
    private var fullDockCapsule: Boolean = false
    @Volatile
    private var landscapeTwoColDock: Boolean = false
    @Volatile
    private var unlockedFeatures: Set<ExclusiveFeature> = emptySet()
    @Volatile
    private var nativeFeaturesReported = false
    private val probingNative = ThreadLocal<Boolean>()
    @Volatile
    private var liveBackgroundEnabled: Boolean? = null
    @Volatile
    private var liveBackgroundOpacity: Float? = null
    @Volatile
    private var liveBackgroundSyncMode: BackgroundSyncMode? = null
    @Volatile
    private var liveVideoResumePosition: Boolean? = null
    @Volatile
    private var liveBackgroundRevision: Int = -1
    @Volatile
    private var liveStyleConfig: SidebarStyleConfig? = null
    private val liveSlots = java.util.concurrent.ConcurrentHashMap<String, LiveBgSlot>()
    private val slideStates = HashMap<String, SlideState>()
    private val slideRandom = java.util.Random()
    private val backgroundGeneration = WeakHashMap<ViewGroup, Int>()
    private val previewCaptureKeys = WeakHashMap<ViewGroup, String>()
    private val activeBgSources = WeakHashMap<ViewGroup, ActiveBgSource>()
    private val headerLayoutStates = WeakHashMap<ViewGroup, HeaderLayoutState>()
    private val modeToastAnchorFix = ThreadLocal<ModeToastAnchorFix>()

    private data class ModeToastAnchorFix(
        val panel: View,
        val anchor: View?,
        val deltaY: Int,
        val overrideY: Int?
    )

    private data class HeaderLayoutState(
        val origTitleVisibility: Int,
        val origDualVisibility: Int,
        val origSingleVisibility: Int,
        val origRootTopMargin: Int,
        val scrollView: ViewGroup?,
        val origScrollPaddingTop: Int,
        val origScrollClipToPadding: Boolean
    )

    private data class ActiveBgSource(
        val bitmap: Bitmap?,
        val opacity: Float,
        val isVideo: Boolean
    )

    private data class LiveBgSlot(
        val opacity: Float,
        val slotSet: Boolean,
        val mediaType: BackgroundMediaType,
        val videoCrop: VideoCropRect,
        val gallery: List<String>,
        val activeImage: String?,
        val slideshowEnabled: Boolean,
        val slideshowOrder: SlideshowOrder,
        val videoEnabled: Boolean,
        val videoSet: Boolean,
        val useDefault: Boolean
    )

    private data class SlideState(
        var index: Int = -1,
        var currentId: String? = null,
        var lastAdvanceMs: Long = 0L
    )

    private data class SlotKeys(
        val id: String,
        val target: SidebarTarget,
        val isLandscape: Boolean,
        val opacityKey: String,
        val setKey: String,
        val typeKey: String,
        val videoCropKey: String,
        val galleryKey: String,
        val activeImageKey: String,
        val slideshowEnabledKey: String,
        val slideshowOrderKey: String,
        val videoEnabledKey: String,
        val videoSetKey: String,
        val useDefaultKey: String,
        val legacyFile: String,
        val videoFile: String,
        val videoPosterFile: String
    )

    private fun slotKeysFor(target: SidebarTarget, isLandscape: Boolean): SlotKeys = when (target) {
        SidebarTarget.GAME -> if (isLandscape) {
            SlotKeys(
                id = "game_land",
                target = SidebarTarget.GAME,
                isLandscape = true,
                opacityKey = ThemePrefs.KEY_LANDSCAPE_OPACITY,
                setKey = ThemePrefs.KEY_LANDSCAPE_SET,
                typeKey = ThemePrefs.KEY_LANDSCAPE_TYPE,
                videoCropKey = ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP,
                galleryKey = ThemePrefs.KEY_LANDSCAPE_GALLERY,
                activeImageKey = ThemePrefs.KEY_LANDSCAPE_ACTIVE_IMAGE,
                slideshowEnabledKey = ThemePrefs.KEY_LANDSCAPE_SLIDESHOW_ENABLED,
                slideshowOrderKey = ThemePrefs.KEY_LANDSCAPE_SLIDESHOW_ORDER,
                videoEnabledKey = ThemePrefs.KEY_LANDSCAPE_VIDEO_ENABLED,
                videoSetKey = ThemePrefs.KEY_LANDSCAPE_VIDEO_SET,
                useDefaultKey = ThemePrefs.KEY_LANDSCAPE_USE_DEFAULT,
                legacyFile = ThemePrefs.LANDSCAPE_FILE,
                videoFile = ThemePrefs.LANDSCAPE_VIDEO_FILE,
                videoPosterFile = ThemePrefs.LANDSCAPE_VIDEO_POSTER_FILE
            )
        } else {
            SlotKeys(
                id = "game_port",
                target = SidebarTarget.GAME,
                isLandscape = false,
                opacityKey = ThemePrefs.KEY_PORTRAIT_OPACITY,
                setKey = ThemePrefs.KEY_PORTRAIT_SET,
                typeKey = ThemePrefs.KEY_PORTRAIT_TYPE,
                videoCropKey = ThemePrefs.KEY_PORTRAIT_VIDEO_CROP,
                galleryKey = ThemePrefs.KEY_PORTRAIT_GALLERY,
                activeImageKey = ThemePrefs.KEY_PORTRAIT_ACTIVE_IMAGE,
                slideshowEnabledKey = ThemePrefs.KEY_PORTRAIT_SLIDESHOW_ENABLED,
                slideshowOrderKey = ThemePrefs.KEY_PORTRAIT_SLIDESHOW_ORDER,
                videoEnabledKey = ThemePrefs.KEY_PORTRAIT_VIDEO_ENABLED,
                videoSetKey = ThemePrefs.KEY_PORTRAIT_VIDEO_SET,
                useDefaultKey = ThemePrefs.KEY_PORTRAIT_USE_DEFAULT,
                legacyFile = ThemePrefs.PORTRAIT_FILE,
                videoFile = ThemePrefs.PORTRAIT_VIDEO_FILE,
                videoPosterFile = ThemePrefs.PORTRAIT_VIDEO_POSTER_FILE
            )
        }
        SidebarTarget.VIDEO -> if (isLandscape) {
            SlotKeys(
                id = "video_land",
                target = SidebarTarget.VIDEO,
                isLandscape = true,
                opacityKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_OPACITY,
                setKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_SET,
                typeKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_TYPE,
                videoCropKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_CROP,
                galleryKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_GALLERY,
                activeImageKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_ACTIVE_IMAGE,
                slideshowEnabledKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_SLIDESHOW_ENABLED,
                slideshowOrderKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_SLIDESHOW_ORDER,
                videoEnabledKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_ENABLED,
                videoSetKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_SET,
                useDefaultKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_USE_DEFAULT,
                legacyFile = ThemePrefs.VIDEO_LANDSCAPE_FILE,
                videoFile = ThemePrefs.VIDEO_LANDSCAPE_VIDEO_FILE,
                videoPosterFile = ThemePrefs.VIDEO_LANDSCAPE_VIDEO_POSTER_FILE
            )
        } else {
            SlotKeys(
                id = "video_port",
                target = SidebarTarget.VIDEO,
                isLandscape = false,
                opacityKey = ThemePrefs.KEY_VIDEO_PORTRAIT_OPACITY,
                setKey = ThemePrefs.KEY_VIDEO_PORTRAIT_SET,
                typeKey = ThemePrefs.KEY_VIDEO_PORTRAIT_TYPE,
                videoCropKey = ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_CROP,
                galleryKey = ThemePrefs.KEY_VIDEO_PORTRAIT_GALLERY,
                activeImageKey = ThemePrefs.KEY_VIDEO_PORTRAIT_ACTIVE_IMAGE,
                slideshowEnabledKey = ThemePrefs.KEY_VIDEO_PORTRAIT_SLIDESHOW_ENABLED,
                slideshowOrderKey = ThemePrefs.KEY_VIDEO_PORTRAIT_SLIDESHOW_ORDER,
                videoEnabledKey = ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_ENABLED,
                videoSetKey = ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_SET,
                useDefaultKey = ThemePrefs.KEY_VIDEO_PORTRAIT_USE_DEFAULT,
                legacyFile = ThemePrefs.VIDEO_PORTRAIT_FILE,
                videoFile = ThemePrefs.VIDEO_PORTRAIT_VIDEO_FILE,
                videoPosterFile = ThemePrefs.VIDEO_PORTRAIT_VIDEO_POSTER_FILE
            )
        }
    }

    private fun allSlotKeys(): List<SlotKeys> = listOf(
        slotKeysFor(SidebarTarget.GAME, isLandscape = false),
        slotKeysFor(SidebarTarget.GAME, isLandscape = true),
        slotKeysFor(SidebarTarget.VIDEO, isLandscape = false),
        slotKeysFor(SidebarTarget.VIDEO, isLandscape = true)
    )

    private fun readSlotFromPrefs(p: SharedPreferences, keys: SlotKeys, fallbackOpacity: Float): LiveBgSlot {
        val defaultOp = if (keys.target == SidebarTarget.GAME) fallbackOpacity else ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        val slotSet = p.getBoolean(keys.setKey, false)
        val mediaType = BackgroundMediaType.parse(p.getString(keys.typeKey, null))
        val videoSet = if (p.contains(keys.videoSetKey)) {
            p.getBoolean(keys.videoSetKey, false)
        } else {
            slotSet && mediaType == BackgroundMediaType.VIDEO
        }
        val videoEnabled = if (p.contains(keys.videoEnabledKey)) {
            p.getBoolean(keys.videoEnabledKey, false)
        } else {
            videoSet
        }
        return LiveBgSlot(
            opacity = p.getFloat(keys.opacityKey, defaultOp),
            slotSet = slotSet,
            mediaType = mediaType,
            videoCrop = VideoCropRect.parse(p.getString(keys.videoCropKey, null)),
            gallery = ThemePrefs.parseGalleryIds(p.getString(keys.galleryKey, null)),
            activeImage = p.getString(keys.activeImageKey, null),
            slideshowEnabled = p.getBoolean(keys.slideshowEnabledKey, false),
            slideshowOrder = SlideshowOrder.parse(p.getString(keys.slideshowOrderKey, null)),
            videoEnabled = videoEnabled,
            videoSet = videoSet,
            useDefault = p.getBoolean(keys.useDefaultKey, false)
        )
    }

    private fun readSlotFromBundle(bundle: android.os.Bundle, keys: SlotKeys, fallbackOpacity: Float): LiveBgSlot {
        val prev = liveSlots[keys.id]
        val defaultOp = if (keys.target == SidebarTarget.GAME) fallbackOpacity else ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        val slotSet = if (bundle.containsKey(keys.setKey)) {
            bundle.getBoolean(keys.setKey, false)
        } else {
            prev?.slotSet ?: false
        }
        val mediaType = if (bundle.containsKey(keys.typeKey)) {
            BackgroundMediaType.parse(bundle.getString(keys.typeKey))
        } else {
            prev?.mediaType ?: BackgroundMediaType.IMAGE
        }
        val videoSet = if (bundle.containsKey(keys.videoSetKey)) {
            bundle.getBoolean(keys.videoSetKey, false)
        } else {
            prev?.videoSet ?: (slotSet && mediaType == BackgroundMediaType.VIDEO)
        }
        val videoEnabled = if (bundle.containsKey(keys.videoEnabledKey)) {
            bundle.getBoolean(keys.videoEnabledKey, false)
        } else {
            prev?.videoEnabled ?: videoSet
        }
        return LiveBgSlot(
            opacity = bundle.getFloat(keys.opacityKey, prev?.opacity ?: defaultOp),
            slotSet = slotSet,
            mediaType = mediaType,
            videoCrop = if (bundle.containsKey(keys.videoCropKey)) {
                VideoCropRect.parse(bundle.getString(keys.videoCropKey))
            } else {
                prev?.videoCrop ?: VideoCropRect.DEFAULT
            },
            gallery = if (bundle.containsKey(keys.galleryKey)) {
                ThemePrefs.parseGalleryIds(bundle.getString(keys.galleryKey))
            } else {
                prev?.gallery ?: emptyList()
            },
            activeImage = if (bundle.containsKey(keys.activeImageKey)) {
                bundle.getString(keys.activeImageKey)
            } else {
                prev?.activeImage
            },
            slideshowEnabled = if (bundle.containsKey(keys.slideshowEnabledKey)) {
                bundle.getBoolean(keys.slideshowEnabledKey, false)
            } else {
                prev?.slideshowEnabled ?: false
            },
            slideshowOrder = if (bundle.containsKey(keys.slideshowOrderKey)) {
                SlideshowOrder.parse(bundle.getString(keys.slideshowOrderKey))
            } else {
                prev?.slideshowOrder ?: SlideshowOrder.DEFAULT
            },
            videoEnabled = videoEnabled,
            videoSet = videoSet,
            useDefault = if (bundle.containsKey(keys.useDefaultKey)) {
                bundle.getBoolean(keys.useDefaultKey, false)
            } else {
                prev?.useDefault ?: false
            }
        )
    }

    private fun readStyleConfigFromPrefs(p: SharedPreferences): SidebarStyleConfig {
        return SidebarStyleConfig(
            mode = SidebarStyleMode.parse(p.getString(ThemePrefs.KEY_STYLE_MODE, null)),
            videoRealtime = p.getBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, true),
            contrastBoost = p.getBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, true),
            customTextColor = p.getInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, ThemePrefs.DEFAULT_STYLE_TEXT_COLOR),
            customSubtextColor = p.getInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR),
            customIconColor = p.getInt(ThemePrefs.KEY_STYLE_ICON_COLOR, ThemePrefs.DEFAULT_STYLE_ICON_COLOR),
            customAccentColor = p.getInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR),
            customFontEnabled = p.getBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, false),
            styleRevision = p.getInt(ThemePrefs.KEY_STYLE_REVISION, 0)
        )
    }

    private fun readStyleConfigFromBundle(b: android.os.Bundle): SidebarStyleConfig {
        val prev = liveStyleConfig ?: SidebarStyleConfig()
        return SidebarStyleConfig(
            mode = if (b.containsKey(ThemePrefs.KEY_STYLE_MODE)) {
                SidebarStyleMode.parse(b.getString(ThemePrefs.KEY_STYLE_MODE))
            } else prev.mode,
            videoRealtime = b.getBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, prev.videoRealtime),
            contrastBoost = b.getBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, prev.contrastBoost),
            customTextColor = b.getInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, prev.customTextColor),
            customSubtextColor = b.getInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, prev.customSubtextColor),
            customIconColor = b.getInt(ThemePrefs.KEY_STYLE_ICON_COLOR, prev.customIconColor),
            customAccentColor = b.getInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, prev.customAccentColor),
            customFontEnabled = b.getBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, prev.customFontEnabled),
            styleRevision = b.getInt(ThemePrefs.KEY_STYLE_REVISION, prev.styleRevision)
        )
    }

    private fun isStylePrefKey(key: String?): Boolean {
        return key == ThemePrefs.KEY_STYLE_MODE ||
            key == ThemePrefs.KEY_STYLE_VIDEO_REALTIME ||
            key == ThemePrefs.KEY_STYLE_CONTRAST_BOOST ||
            key == ThemePrefs.KEY_STYLE_TEXT_COLOR ||
            key == ThemePrefs.KEY_STYLE_SUBTEXT_COLOR ||
            key == ThemePrefs.KEY_STYLE_ICON_COLOR ||
            key == ThemePrefs.KEY_STYLE_ACCENT_COLOR ||
            key == ThemePrefs.KEY_CUSTOM_FONT_ENABLED ||
            key == ThemePrefs.KEY_CUSTOM_FONT_NAME ||
            key == ThemePrefs.KEY_STYLE_REVISION
    }

    private fun currentStyleConfig(): SidebarStyleConfig {
        return liveStyleConfig ?: currentPrefs()?.let { readStyleConfigFromPrefs(it) }
            ?: SidebarStyleConfig()
    }

    private fun applyAppearanceForRoot(
        root: ViewGroup,
        sourceBitmap: Bitmap?,
        opacity: Float,
        isVideo: Boolean
    ) {
        activeBgSources[root] = ActiveBgSource(sourceBitmap, opacity, isVideo)
        if (!themeEnabled) {
            SidebarAppearance.clear(root)
            return
        }
        val config = currentStyleConfig()
        if (!config.customFontEnabled) {
            SidebarAppearance.apply(root, config, sourceBitmap, opacity, isVideo)
            return
        }
        val appCtx = root.context.applicationContext ?: root.context
        Thread {
            SidebarAppearance.loadRemoteTypeface(appCtx, config.styleRevision) {
                openRemoteFileOrNull(ThemePrefs.CUSTOM_FONT_REMOTE_FILE)
            }
            mainHandler.post {
                if (themeEnabled) {
                    val latest = activeBgSources[root]
                    SidebarAppearance.apply(
                        root = root,
                        config = currentStyleConfig(),
                        sourceBitmap = latest?.bitmap ?: sourceBitmap,
                        opacity = latest?.opacity ?: opacity,
                        isVideo = latest?.isVideo ?: isVideo
                    )
                }
            }
        }.start()
    }

    private fun reapplyStyles() {
        val allRoots = LinkedHashSet<ViewGroup>().apply {
            addAll(sessions.keys)
            addAll(videoSessions.keys)
        }
        for (root in allRoots) {
            val src = activeBgSources[root]
            applyAppearanceForRoot(
                root = root,
                sourceBitmap = src?.bitmap,
                opacity = src?.opacity ?: ThemePrefs.DEFAULT_BACKGROUND_OPACITY,
                isVideo = src?.isVideo ?: false
            )
        }
    }

    private fun isBackgroundPrefKey(key: String?): Boolean {
        if (key == null) return false
        if (key == ThemePrefs.KEY_BACKGROUND_ENABLED ||
            key == ThemePrefs.KEY_BACKGROUND_OPACITY ||
            key == ThemePrefs.KEY_BACKGROUND_REVISION ||
            key == ThemePrefs.KEY_BACKGROUND_SYNC_MODE ||
            key == ThemePrefs.KEY_VIDEO_RESUME_POSITION
        ) return true
        return allSlotKeys().any { s ->
            key == s.opacityKey || key == s.setKey || key == s.typeKey ||
                key == s.videoCropKey || key == s.galleryKey || key == s.activeImageKey ||
                key == s.slideshowEnabledKey || key == s.slideshowOrderKey ||
                key == s.videoEnabledKey || key == s.videoSetKey || key == s.useDefaultKey
        }
    }

    @Volatile
    private var inSystemServer = false
    @Volatile
    private var inJoyose = false
    @Volatile
    private var inPhone = false
    @Volatile
    private var inSecurityAdd = false
    @Volatile
    private var hostAppContext: Context? = null
    @Volatile
    private var lastSystemPrefsAttemptMs = 0L
    private val systemPrefsLock = Any()

    private fun isSystemFeatureUnlocked(prefKey: String, feature: ExclusiveFeature): Boolean {
        if (remotePrefs == null) {
            synchronized(systemPrefsLock) {
                if (remotePrefs == null) {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastSystemPrefsAttemptMs >= 5_000L) {
                        lastSystemPrefsAttemptMs = now
                        initRemotePreferences()
                    }
                }
            }
        }
        val p = remotePrefs
        return if (p != null) {
            val enabled = runCatching { p.getBoolean(ThemePrefs.KEY_ENABLED, true) }.getOrDefault(themeEnabled)
            val flag = runCatching { p.getBoolean(prefKey, false) }.getOrDefault(feature in unlockedFeatures)
            enabled && flag
        } else {
            themeEnabled && (feature in unlockedFeatures)
        }
    }

    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        inSystemServer = true
        // Never call getRemotePreferences() synchronously during system_server early boot;
        // initialize lazily on first hook callback once system services & LSPosed are ready.
        GameAudioWhitelistHook.install(this, param.classLoader) {
            isSystemFeatureUnlocked(
                ThemePrefs.KEY_UNLOCK_GAME_AUDIO_WHITELIST,
                ExclusiveFeature.GAME_AUDIO_WHITELIST
            )
        }
        FreeformBlacklistHook.installInSystemServer(this, param.classLoader) {
            isSystemFeatureUnlocked(
                ThemePrefs.KEY_UNLOCK_OTHER_FREEFORM_BLACKLIST,
                ExclusiveFeature.OTHER_FREEFORM_BLACKLIST
            )
        }
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName == JOYOSE_PACKAGE) {
            inJoyose = true
            initRemotePreferences()
            JoyoseGpuHook.install(
                xposed = this,
                classLoader = param.classLoader,
                isGpuTunerEnabled = { isUnlocked(ExclusiveFeature.GAME_GPU_TUNER) },
                isUpqEnabled = { isUnlocked(ExclusiveFeature.GAME_UPQ) },
                isVrsEnabled = { isUnlocked(ExclusiveFeature.GAME_VRS) },
                isGpuFrcEnabled = { isUnlocked(ExclusiveFeature.GAME_GPU_FRC) }
            )
            JoyoseFpsLimitHook.install(
                xposed = this,
                classLoader = param.classLoader,
                apkPath = param.applicationInfo.sourceDir,
                isEnabled = { isUnlocked(ExclusiveFeature.GAME_NO_CLOUD_FPS_LIMIT) }
            )
            return
        }
        if (param.packageName == PHONE_PACKAGE) {
            inPhone = true
            initRemotePreferences()
            PhoneSecondarySimHook.install(
                xposed = this,
                classLoader = param.classLoader,
                isEnabled = { isUnlocked(ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM) }
            )
            return
        }
        if (param.packageName == SECURITY_ADD_PACKAGE) {
            inSecurityAdd = true
            initRemotePreferences()
            GameAddSystemAppsHook.installInSecurityAdd(
                xposed = this,
                classLoader = param.classLoader,
                isEnabled = { isUnlocked(ExclusiveFeature.GAME_ADD_SYSTEM_APPS) }
            )
            return
        }
        if (param.packageName != TARGET_PACKAGE) return
        initRemotePreferences()
        installFeatureUnlockHooks(param.classLoader)
        GameAddSystemAppsHook.install(
            xposed = this,
            classLoader = param.classLoader,
            apkPath = param.applicationInfo.sourceDir,
            isEnabled = { isUnlocked(ExclusiveFeature.GAME_ADD_SYSTEM_APPS) }
        )
        FreeformBlacklistHook.installInSecurityCenter(
            xposed = this,
            classLoader = param.classLoader,
            isUnlockEnabled = { isUnlocked(ExclusiveFeature.OTHER_FREEFORM_BLACKLIST) }
        )
        installHostNativeProbeHook(param.classLoader)

        val contentClass = try {
            Class.forName(CONTENT_CLASS, false, param.classLoader)
        } catch (t: Throwable) {
            Log.w(TAG, "GameToolboxMainView not present on this ROM", t)
            return
        }

        val setRootView: Method = contentClass.declaredMethods.firstOrNull {
            it.name == "setRootView" && it.parameterCount == 1
        } ?: run {
            Log.w(TAG, "GameToolboxMainView.setRootView(...) not found; this theme needs OS3/OS4 Game Turbo")
            return
        }
        setRootView.isAccessible = true

        try {
            hook(setRootView)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/root")
                .intercept(XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val root = chain.thisObject as? ViewGroup
                    val prefs = currentPrefs()
                    themeEnabled = prefs?.getBoolean(ThemePrefs.KEY_ENABLED, themeEnabled) ?: themeEnabled
                    if (root != null) {
                        ModuleLogger.bindXposedContext(root.context)
                        if (themeEnabled) {
                            mainHandler.post { ensureSession(root) }
                        } else {
                            mainHandler.post {
                                FpsRecorder.reset(root.context)
                                syncConfigFromProvider(root.context, pendingRoot = root)
                            }
                        }
                    }
                    result
                })
            ModuleLogger.xposed(LogEntryLevel.INFO, "ThemeEntry", "Performance theme hook installed")
        } catch (t: Throwable) {
            ModuleLogger.xposed(LogEntryLevel.ERROR, "ThemeEntry", "Failed to install performance theme hook", t)
        }

        installGameContextHook(setRootView.parameterTypes[0], param.classLoader)
        installGpuCallbackHooks(param.classLoader)
        installModeSwitchHook(param.classLoader)
        installFrameRatePersistenceHooks(param.classLoader)
        installFrameRatePointHook(param.classLoader)
        installBypassNotificationStopHook(param.classLoader)
        installVideoToolboxBackgroundHook(param.classLoader)
        installGlobalSidebarMaterialHook(param.classLoader)
        LandscapeTwoColDock.install(this, param.classLoader) {
            themeEnabled && landscapeTwoColDock
        }
        installGlassTouchGlowHook()
    }

    private fun initRemotePreferences() {
        try {
            val prefs = getRemotePreferences(ThemePrefs.GROUP)
            remotePrefs = prefs
            themeEnabled = prefs.getBoolean(ThemePrefs.KEY_ENABLED, true)
            unlockedFeatures = readUnlockedFeatures(prefs)
            if (!inSystemServer && !inJoyose && !inPhone && !inSecurityAdd) {
                visibleMetrics = SidebarMetric.parse(prefs.getString(ThemePrefs.KEY_VISIBLE_METRICS, null))
                detailedCoreUsage = prefs.getBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, false)
                chartMetric = ChartMetric.parse(prefs.getString(ThemePrefs.KEY_CHART_METRIC, null))
                hideGameHeader = prefs.getBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, false)
                sidebarMaterial = SidebarMaterialStyle.parse(
                    prefs.getString(ThemePrefs.KEY_SIDEBAR_MATERIAL, null)
                )
                fullDockCapsule = prefs.getBoolean(ThemePrefs.KEY_FULL_DOCK_CAPSULE, false)
                landscapeTwoColDock = prefs.getBoolean(ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK, false)
                ModuleLogger.outputLevel = LogOutputLevel.parse(prefs.getString(ThemePrefs.KEY_LOG_LEVEL, null))
                FpsRecorder.setActiveChartMetric(null, chartMetric)
            }
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
                if (inSystemServer) {
                    if (key == null ||
                        key == ThemePrefs.KEY_ENABLED ||
                        key == ThemePrefs.KEY_UNLOCK_GAME_AUDIO_WHITELIST ||
                        key == ThemePrefs.KEY_UNLOCK_OTHER_FREEFORM_BLACKLIST
                    ) {
                        themeEnabled = p.getBoolean(ThemePrefs.KEY_ENABLED, true)
                        unlockedFeatures = readUnlockedFeatures(p)
                        if (key == null ||
                            key == ThemePrefs.KEY_ENABLED ||
                            key == ThemePrefs.KEY_UNLOCK_GAME_AUDIO_WHITELIST
                        ) {
                            GameAudioWhitelistHook.onUnlockStateChanged(
                                themeEnabled && (ExclusiveFeature.GAME_AUDIO_WHITELIST in unlockedFeatures)
                            )
                        }
                    }
                    return@OnSharedPreferenceChangeListener
                }
                if (inJoyose) {
                    if (key == null ||
                        key == ThemePrefs.KEY_ENABLED ||
                        key == ThemePrefs.KEY_UNLOCK_GAME_GPU_TUNER ||
                        key == ThemePrefs.KEY_UNLOCK_GAME_UPQ ||
                        key == ThemePrefs.KEY_UNLOCK_GAME_VRS ||
                        key == ThemePrefs.KEY_UNLOCK_GAME_GPU_FRC ||
                        key == ThemePrefs.KEY_UNLOCK_GAME_NO_CLOUD_FPS_LIMIT
                    ) {
                        themeEnabled = p.getBoolean(ThemePrefs.KEY_ENABLED, true)
                        unlockedFeatures = readUnlockedFeatures(p)
                        if (key == null ||
                            key == ThemePrefs.KEY_ENABLED ||
                            key == ThemePrefs.KEY_UNLOCK_GAME_NO_CLOUD_FPS_LIMIT
                        ) {
                            JoyoseFpsLimitHook.onUnlockStateChanged(
                                isUnlocked(ExclusiveFeature.GAME_NO_CLOUD_FPS_LIMIT)
                            )
                        }
                    }
                    return@OnSharedPreferenceChangeListener
                }
                if (inPhone) {
                    if (key == null ||
                        key == ThemePrefs.KEY_ENABLED ||
                        key == ThemePrefs.KEY_UNLOCK_GAME_DISABLE_SECONDARY_SIM
                    ) {
                        themeEnabled = p.getBoolean(ThemePrefs.KEY_ENABLED, true)
                        unlockedFeatures = readUnlockedFeatures(p)
                        PhoneSecondarySimHook.onUnlockStateChanged(
                            isUnlocked(ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM)
                        )
                    }
                    return@OnSharedPreferenceChangeListener
                }
                if (inSecurityAdd) {
                    if (key == null ||
                        key == ThemePrefs.KEY_ENABLED ||
                        key == ThemePrefs.KEY_UNLOCK_GAME_ADD_SYSTEM_APPS
                    ) {
                        themeEnabled = p.getBoolean(ThemePrefs.KEY_ENABLED, true)
                        unlockedFeatures = readUnlockedFeatures(p)
                    }
                    return@OnSharedPreferenceChangeListener
                }
                when (key) {
                    ThemePrefs.KEY_ENABLED, null -> {
                        themeEnabled = p.getBoolean(ThemePrefs.KEY_ENABLED, true)
                        visibleMetrics = SidebarMetric.parse(
                            p.getString(ThemePrefs.KEY_VISIBLE_METRICS, null)
                        )
                        detailedCoreUsage = p.getBoolean(
                            ThemePrefs.KEY_DETAILED_CORE_USAGE,
                            false
                        )
                        chartMetric = ChartMetric.parse(
                            p.getString(ThemePrefs.KEY_CHART_METRIC, null)
                        )
                        hideGameHeader = p.getBoolean(
                            ThemePrefs.KEY_HIDE_GAME_HEADER,
                            false
                        )
                        sidebarMaterial = SidebarMaterialStyle.parse(
                            p.getString(ThemePrefs.KEY_SIDEBAR_MATERIAL, null)
                        )
                        fullDockCapsule = p.getBoolean(
                            ThemePrefs.KEY_FULL_DOCK_CAPSULE,
                            false
                        )
                        landscapeTwoColDock = p.getBoolean(
                            ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK,
                            false
                        )
                        unlockedFeatures = readUnlockedFeatures(p)
                        ModuleLogger.outputLevel = LogOutputLevel.parse(
                            p.getString(ThemePrefs.KEY_LOG_LEVEL, null)
                        )
                        mainHandler.post {
                            reapplyTheming()
                            reapplyVisibleMetrics()
                            reapplyGameHeaderVisibility()
                            reapplySidebarMaterial()
                            LandscapeTwoColDock.reapplyAllTracked()
                        }
                    }
                    ThemePrefs.KEY_HIDE_GAME_HEADER -> {
                        hideGameHeader = p.getBoolean(
                            ThemePrefs.KEY_HIDE_GAME_HEADER,
                            false
                        )
                        mainHandler.post { reapplyGameHeaderVisibility() }
                    }
                    ThemePrefs.KEY_SIDEBAR_MATERIAL -> {
                        sidebarMaterial = SidebarMaterialStyle.parse(
                            p.getString(ThemePrefs.KEY_SIDEBAR_MATERIAL, null)
                        )
                        mainHandler.post { reapplySidebarMaterial() }
                    }
                    ThemePrefs.KEY_FULL_DOCK_CAPSULE -> {
                        fullDockCapsule = p.getBoolean(
                            ThemePrefs.KEY_FULL_DOCK_CAPSULE,
                            false
                        )
                        mainHandler.post { reapplySidebarMaterial() }
                    }
                    ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK -> {
                        landscapeTwoColDock = p.getBoolean(
                            ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK,
                            false
                        )
                        mainHandler.post {
                            LandscapeTwoColDock.reapplyAllTracked()
                            reapplySidebarMaterial()
                        }
                    }
                    ThemePrefs.KEY_LOG_LEVEL -> {
                        ModuleLogger.outputLevel = LogOutputLevel.parse(
                            p.getString(ThemePrefs.KEY_LOG_LEVEL, null)
                        )
                        ModuleLogger.xposed(
                            LogEntryLevel.INFO,
                            "Config",
                            "Log output level updated: ${ModuleLogger.outputLevel.key}"
                        )
                    }
                    in ExclusiveFeature.ALL_KEYS -> {
                        unlockedFeatures = readUnlockedFeatures(p)
                        ModuleLogger.xposed(
                            LogEntryLevel.INFO,
                            "FeatureUnlock",
                            "Unlock flags updated: ${unlockedFeatures.joinToString(",") { it.prefKey }}"
                        )
                    }
                    ThemePrefs.KEY_VISIBLE_METRICS,
                    ThemePrefs.KEY_DETAILED_CORE_USAGE,
                    ThemePrefs.KEY_CHART_METRIC -> {
                        visibleMetrics = SidebarMetric.parse(
                            p.getString(ThemePrefs.KEY_VISIBLE_METRICS, null)
                        )
                        detailedCoreUsage = p.getBoolean(
                            ThemePrefs.KEY_DETAILED_CORE_USAGE,
                            false
                        )
                        chartMetric = ChartMetric.parse(
                            p.getString(ThemePrefs.KEY_CHART_METRIC, null)
                        )
                        mainHandler.post { reapplyVisibleMetrics() }
                    }
                    else -> if (isStylePrefKey(key)) {
                        liveStyleConfig = readStyleConfigFromPrefs(p)
                        mainHandler.post { reapplyStyles() }
                    } else if (isBackgroundPrefKey(key)) {
                        liveBackgroundEnabled = p.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false)
                        val fallbackOpacity = p.getFloat(
                            ThemePrefs.KEY_BACKGROUND_OPACITY,
                            ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                        )
                        liveBackgroundOpacity = fallbackOpacity
                        liveBackgroundSyncMode = BackgroundSyncMode.parse(
                            p.getString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE, null)
                        )
                        liveVideoResumePosition = p.getBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, false)
                        liveBackgroundRevision = p.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0)
                        for (slotKeys in allSlotKeys()) {
                            liveSlots[slotKeys.id] = readSlotFromPrefs(p, slotKeys, fallbackOpacity)
                        }
                        mainHandler.post { reapplyBackgrounds() }
                    }
                }
            }
            prefsListener = listener
            prefs.registerOnSharedPreferenceChangeListener(listener)
            Log.i(
                TAG,
                "remote preferences connected: enabled=$themeEnabled " +
                    "detailedCores=$detailedCoreUsage chart=${chartMetric.key} " +
                    "metrics=${SidebarMetric.encode(visibleMetrics)}"
            )
        } catch (t: Throwable) {
            Log.w(TAG, "remote preferences unavailable; module stays enabled by default", t)
        }
    }

    private fun currentPrefs(): SharedPreferences? {
        return try {
            getRemotePreferences(ThemePrefs.GROUP).also { remotePrefs = it }
        } catch (_: Throwable) {
            remotePrefs
        }
    }

    private fun readUnlockedFeatures(prefs: SharedPreferences): Set<ExclusiveFeature> {
        val result = LinkedHashSet<ExclusiveFeature>()
        for (feature in ExclusiveFeature.entries) {
            if (prefs.getBoolean(feature.prefKey, false)) {
                result.add(feature)
            }
        }
        return result
    }

    private fun isUnlocked(feature: ExclusiveFeature): Boolean =
        themeEnabled && (feature in unlockedFeatures) && probingNative.get() != true

    private fun hasAnyVtbUnlock(): Boolean {
        if (!themeEnabled || probingNative.get() == true) return false
        val active = unlockedFeatures
        if (active.isEmpty()) return false
        return active.any {
            it.category == FeatureCategory.VIDEO_TOOLBOX ||
                it.category == FeatureCategory.VIDEO_AUDIO_ENHANCE
        }
    }

    private fun resolveSysPropOverride(key: String?): Boolean? {
        if (key == null || !themeEnabled || probingNative.get() == true || unlockedFeatures.isEmpty()) {
            return null
        }
        return when (key) {
            // Game Turbo software / framework properties
            ThemePrefs.PROP_GAME_GYRO_BOOST ->
                if (isUnlocked(ExclusiveFeature.GAME_GYRO_BOOST)) true else null
            ThemePrefs.PROP_GAME_HDR_MTK ->
                if (isUnlocked(ExclusiveFeature.GAME_HDR)) true else null
            ThemePrefs.PROP_GAME_SUPPORT_YSRE ->
                if (isUnlocked(ExclusiveFeature.GAME_UPQ)) true else null
            ThemePrefs.PROP_GAME_GPP_FRC_SUPPORT ->
                if (isUnlocked(ExclusiveFeature.GAME_GPU_FRC)) true else null

            // Video Toolbox & Audio properties
            ThemePrefs.PROP_VIDEO_STYLE_SUPPORT ->
                if (isUnlocked(ExclusiveFeature.VTB_DISPLAY_STYLE)) true else null
            ThemePrefs.PROP_AUDIO_CINEMA_SUPPORT ->
                if (isUnlocked(ExclusiveFeature.VTB_THEATRE_MODE)) true else null
            ThemePrefs.PROP_VIDEO_FRC_VENDOR,
            ThemePrefs.PROP_VIDEO_FRC_DEBUG,
            ThemePrefs.PROP_VIDEO_MIMEMC_DEBUG ->
                if (isUnlocked(ExclusiveFeature.VTB_FRC)) true else null
            ThemePrefs.PROP_DUAL_DPU_SUPPORT -> {
                if (!isUnlocked(ExclusiveFeature.VTB_DUAL_CORE_VISUAL)) return null
                // Avoid overriding <clinit> or Game Turbo's DisplayEnhanceHelper/GameBoxVisionEnhanceUtils,
                // which would route video FRC to PowerKeeper or fake hardware dual-DPU in Game Turbo.
                val stack = Throwable().stackTrace
                val safeForVisualEntry = stack.none { frame ->
                    frame.methodName == "<clinit>" ||
                        frame.className.contains("performancetab") ||
                        frame.className.contains("GameBoxVisionEnhance")
                }
                if (safeForVisualEntry) true else null
            }
            ThemePrefs.PROP_VIDEO_AIS_DEBUG ->
                if (isUnlocked(ExclusiveFeature.VTB_SUPER_RES)) true else null
            ThemePrefs.PROP_VIDEO_VPP_VENDOR,
            ThemePrefs.PROP_VIDEO_AIE_DEBUG ->
                if (isUnlocked(ExclusiveFeature.VTB_VPP_AIE)) true else null
            ThemePrefs.PROP_VIDEO_DVE_DEBUG ->
                if (isUnlocked(ExclusiveFeature.VTB_DOLBY_VISION)) true else null
            ThemePrefs.PROP_AUDIO_DOLBY_DAX ->
                if (isUnlocked(ExclusiveFeature.VTB_AUDIO_DOLBY) ||
                    isUnlocked(ExclusiveFeature.VTB_THEATRE_MODE)
                ) true else null
            ThemePrefs.PROP_AUDIO_SURROUND,
            ThemePrefs.PROP_AUDIO_VOCAL,
            ThemePrefs.PROP_AUDIO_SPK_STEREO ->
                if (isUnlocked(ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL)) true else null
            ThemePrefs.PROP_AUDIO_SURROUND_HEADPHONE_ONLY ->
                if (isUnlocked(ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL)) false else null
            else -> null
        }
    }

    private fun mergeVppCapabilities(original: IntArray?): IntArray? {
        if (!hasAnyVtbUnlock()) return original
        val extra = ArrayList<Int>(5)
        if (isUnlocked(ExclusiveFeature.VTB_VPP_AIE)) extra.add(ThemePrefs.VPP_CAP_AIE)
        if (isUnlocked(ExclusiveFeature.VTB_FRC)) extra.add(ThemePrefs.VPP_CAP_FRC)
        if (isUnlocked(ExclusiveFeature.VTB_SUPER_RES)) extra.add(ThemePrefs.VPP_CAP_AIS_SUPER_RES)
        if (isUnlocked(ExclusiveFeature.VTB_THEATRE_MODE)) extra.add(ThemePrefs.VPP_CAP_CINEMA_3D_LUT)
        if (isUnlocked(ExclusiveFeature.VTB_DOLBY_VISION)) extra.add(ThemePrefs.VPP_CAP_DOLBY_VISION)
        if (extra.isEmpty()) return original
        val merged = LinkedHashSet<Int>()
        original?.forEach { merged.add(it) }
        merged.addAll(extra)
        return merged.toIntArray()
    }

    /**
     * Unlocks device-gated Game Turbo and Video Toolbox features inside
     * com.miui.securitycenter through Xiaomi's unobfuscated framework APIs:
     * FeatureParser, SystemProperties, VideoBoxVpp, AudioEffectCenter,
     * MiEffectUtils, and Android Spatializer.
     */
    private fun installFeatureUnlockHooks(classLoader: ClassLoader) {
        val okHooks = ArrayList<String>()
        val skippedHooks = ArrayList<String>()

        // 1. miui.util.FeatureParser (getBoolean / getStringArray)
        try {
            val parserClass = Class.forName("miui.util.FeatureParser", false, classLoader)
            val getBoolean = parserClass.getMethod(
                "getBoolean",
                String::class.java,
                Boolean::class.javaPrimitiveType
            )
            hook(getBoolean)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/feature-unlock-parser")
                .intercept(XposedInterface.Hooker { chain ->
                    if (themeEnabled && probingNative.get() != true && unlockedFeatures.isNotEmpty()) {
                        val key = chain.args.getOrNull(0) as? String
                        val overrideValue: Boolean? = when (key) {
                            ThemePrefs.FEATURE_GAME_GUNSIGHT ->
                                if (isUnlocked(ExclusiveFeature.GAME_GUNSIGHT)) true else null
                            ThemePrefs.FEATURE_GAME_DISPLAY_MODE ->
                                if (isUnlocked(ExclusiveFeature.GAME_HDR)) true else null
                            ThemePrefs.FEATURE_GAME_DISPLAY_HDR ->
                                if (isUnlocked(ExclusiveFeature.GAME_HDR)) true else null
                            ThemePrefs.FEATURE_GAME_WILD_BOOST ->
                                if (isUnlocked(ExclusiveFeature.GAME_WILD_BOOST)) true else null
                            ThemePrefs.FEATURE_GAME_WIFI_LOW_LATENCY,
                            ThemePrefs.FEATURE_GAME_NETWORK_RPS ->
                                if (isUnlocked(ExclusiveFeature.GAME_WIFI_LOW_LATENCY)) true else null
                            ThemePrefs.FEATURE_GAME_DISABLE_NDDS_SIM ->
                                if (isUnlocked(ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM)) true else null
                            ThemePrefs.FEATURE_REMOVE_SCREEN_OFF_HOLD_ON ->
                                if (isUnlocked(ExclusiveFeature.VTB_HANGUP) ||
                                    isUnlocked(ExclusiveFeature.GAME_HANGUP)
                                ) false else null
                            ThemePrefs.FEATURE_SUPPORT_HANGUP_SCREEN_OFF ->
                                if (isUnlocked(ExclusiveFeature.VTB_HANGUP) ||
                                    isUnlocked(ExclusiveFeature.GAME_HANGUP)
                                ) true else null
                            ThemePrefs.FEATURE_VTB_DISPLAY_EFFECT ->
                                if (isUnlocked(ExclusiveFeature.VTB_DISPLAY_STYLE) ||
                                    isUnlocked(ExclusiveFeature.VTB_FULL_DISPLAY_STYLE)
                                ) true else null
                            ThemePrefs.FEATURE_SIMPLIFIED_COLOR_MODE ->
                                if (isUnlocked(ExclusiveFeature.VTB_FULL_DISPLAY_STYLE)) false else null
                            ThemePrefs.FEATURE_VTB_CINEMA_3D_LUT ->
                                if (isUnlocked(ExclusiveFeature.VTB_THEATRE_MODE)) true else null
                            ThemePrefs.FEATURE_VIDEO_TOOL_BOX ->
                                if (hasAnyVtbUnlock()) true else null
                            else -> null
                        }
                        if (overrideValue != null) {
                            return@Hooker overrideValue
                        }
                    }
                    chain.proceed()
                })
            okHooks.add("FeatureParser")
            runCatching {
                val getStringArray = parserClass.getMethod("getStringArray", String::class.java)
                hook(getStringArray)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/feature-unlock-parser-strarr")
                    .intercept(XposedInterface.Hooker { chain ->
                        val key = chain.args.getOrNull(0) as? String
                        if (key == ThemePrefs.FEATURE_WILD_BOOST_REGION_WHITELIST &&
                            isUnlocked(ExclusiveFeature.GAME_WILD_BOOST)
                        ) {
                            return@Hooker null
                        }
                        chain.proceed()
                    })
            }
        } catch (t: Throwable) {
            skippedHooks.add("FeatureParser")
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "FeatureUnlock",
                "miui.util.FeatureParser.getBoolean unavailable on this ROM",
                t
            )
        }

        // 2. android.os.SystemProperties & miuix.core.util.SystemProperties (getBoolean / get / getInt)
        // UPQModeUtils and GpuUPQModeUtils read persist.sys.smartop.support_ysre via miuix.core.util.SystemProperties.
        for (propClassName in arrayOf("android.os.SystemProperties", "miuix.core.util.SystemProperties")) {
            val shortName = if (propClassName.startsWith("android")) "SysProp" else "MiuixSysProp"
            try {
                val sysProps = Class.forName(propClassName, false, classLoader)
                var hookedAny = false
                runCatching {
                    val getBool = sysProps.getMethod(
                        "getBoolean",
                        String::class.java,
                        Boolean::class.javaPrimitiveType
                    )
                    hook(getBool)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/feature-unlock-${shortName.lowercase()}-bool")
                        .intercept(XposedInterface.Hooker { chain ->
                            val override = resolveSysPropOverride(chain.args.getOrNull(0) as? String)
                            if (override != null) return@Hooker override
                            chain.proceed()
                        })
                    hookedAny = true
                }
                runCatching {
                    val getStrDef = sysProps.getMethod("get", String::class.java, String::class.java)
                    hook(getStrDef)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/feature-unlock-${shortName.lowercase()}-str2")
                        .intercept(XposedInterface.Hooker { chain ->
                            val override = resolveSysPropOverride(chain.args.getOrNull(0) as? String)
                            if (override != null) return@Hooker override.toString()
                            chain.proceed()
                        })
                    hookedAny = true
                }
                runCatching {
                    val getStr = sysProps.getMethod("get", String::class.java)
                    hook(getStr)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/feature-unlock-${shortName.lowercase()}-str1")
                        .intercept(XposedInterface.Hooker { chain ->
                            val override = resolveSysPropOverride(chain.args.getOrNull(0) as? String)
                            if (override != null) return@Hooker override.toString()
                            chain.proceed()
                        })
                    hookedAny = true
                }
                runCatching {
                    val getInt = sysProps.getMethod(
                        "getInt",
                        String::class.java,
                        Int::class.javaPrimitiveType
                    )
                    hook(getInt)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/feature-unlock-${shortName.lowercase()}-int")
                        .intercept(XposedInterface.Hooker { chain ->
                            val key = chain.args.getOrNull(0) as? String
                            val result = chain.proceed() as? Int ?: 0
                            if (key == ThemePrefs.PROP_VIDEO_BOX_VERSION &&
                                isUnlocked(ExclusiveFeature.VTB_FULL_DISPLAY_STYLE)
                            ) {
                                return@Hooker maxOf(result, 2)
                            }
                            result
                        })
                    hookedAny = true
                }
                if (hookedAny) okHooks.add(shortName) else skippedHooks.add(shortName)
            } catch (_: Throwable) {
                skippedHooks.add(shortName)
            }
        }

        // 3. android.media.VideoBoxVpp (new HyperOS Video Service API)
        runCatching {
            val vppClass = Class.forName("android.media.VideoBoxVpp", false, classLoader)
            var vppCount = 0
            runCatching {
                val getCap = vppClass.getMethod("getVppCapability")
                hook(getCap)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/feature-unlock-vpp-cap")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed() as? IntArray
                        mergeVppCapabilities(result)
                    })
                vppCount++
            }
            runCatching {
                val getWl = vppClass.getMethod("getWhitelistByClient", String::class.java)
                hook(getWl)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/feature-unlock-vpp-wl")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed() as? IntArray
                        mergeVppCapabilities(result)
                    })
                vppCount++
            }
            if (vppCount > 0) okHooks.add("VideoBoxVpp($vppCount)") else skippedHooks.add("VideoBoxVpp")
        }.onFailure { skippedHooks.add("VideoBoxVpp") }

        // 4. android.media.audiofx.AudioEffectCenter (Dolby / Spatial / Surround / Vocal)
        runCatching {
            val audioCenter = Class.forName("android.media.audiofx.AudioEffectCenter", false, classLoader)
            val isSupported = audioCenter.getMethod("isEffectSupported", String::class.java)
            hook(isSupported)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/feature-unlock-audio-center")
                .intercept(XposedInterface.Hooker { chain ->
                    if (hasAnyVtbUnlock()) {
                        val effect = chain.args.getOrNull(0) as? String
                        val unlocked = when (effect) {
                            "dolby" ->
                                isUnlocked(ExclusiveFeature.VTB_AUDIO_DOLBY) ||
                                    isUnlocked(ExclusiveFeature.VTB_THEATRE_MODE)
                            "spatial" ->
                                isUnlocked(ExclusiveFeature.VTB_AUDIO_IMMERSIVE) ||
                                    isUnlocked(ExclusiveFeature.VTB_THEATRE_MODE)
                            "surround", "surround_level", "vocal" ->
                                isUnlocked(ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL)
                            else -> false
                        }
                        if (unlocked) return@Hooker true
                    }
                    chain.proceed()
                })
            okHooks.add("AudioEffectCenter")
        }.onFailure { skippedHooks.add("AudioEffectCenter") }

        // 5. android.media.audiofx.MiEffectUtils (legacy audio & head-tracking helpers)
        runCatching {
            val miEffect = Class.forName("android.media.audiofx.MiEffectUtils", false, classLoader)
            var miCount = 0
            listOf(
                "isSupportVideoboxSwitch" to listOf(
                    ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL,
                    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING,
                    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST,
                    ExclusiveFeature.VTB_AUDIO_IMMERSIVE
                ),
                "isSupport3dSurround" to listOf(ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL),
                "isSupportSpatialAudio" to listOf(
                    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING,
                    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST
                ),
                "isSupportSpatializerforDevices" to listOf(
                    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING,
                    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST
                ),
                "isSpatialAudioDeviceConnect" to listOf(
                    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST
                )
            ).forEach { (methodName, triggers) ->
                runCatching {
                    val m = miEffect.getMethod(methodName)
                    hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("hgt-perftheme/feature-unlock-mieffect-$methodName")
                        .intercept(XposedInterface.Hooker { chain ->
                            if (triggers.any { isUnlocked(it) }) return@Hooker true
                            chain.proceed()
                        })
                    miCount++
                }
            }
            if (miCount > 0) okHooks.add("MiEffectUtils($miCount)") else skippedHooks.add("MiEffectUtils")
        }.onFailure { skippedHooks.add("MiEffectUtils") }

        // 6. android.media.Spatializer.getImmersiveAudioLevel() (API 32+)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S_V2) {
            runCatching {
                val spatializer = Class.forName("android.media.Spatializer", false, classLoader)
                val getLevel = spatializer.getMethod("getImmersiveAudioLevel")
                hook(getLevel)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/feature-unlock-spatializer")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed() as? Int ?: 0
                        if (result == 0 && (
                                isUnlocked(ExclusiveFeature.VTB_AUDIO_IMMERSIVE) ||
                                    isUnlocked(ExclusiveFeature.VTB_THEATRE_MODE)
                                )
                        ) {
                            return@Hooker 1
                        }
                        result
                    })
                okHooks.add("Spatializer")
            }.onFailure { skippedHooks.add("Spatializer") }
        }

        // 7. UPQ cooler check bypass & GPUTUNER_SWITCH unlock (Settings.Global),
        //    GpuUPQModeUtils game eligibility, AND IGPUTunerInterface$Stub$Proxy (AIDL client-side
        //    fallback so GPU Tuner / UPQ / VRS work even if Joyose's internal Stub class shifted).
        runCatching {
            val getGlobal = android.provider.Settings.Global::class.java.getMethod(
                "getString",
                android.content.ContentResolver::class.java,
                String::class.java
            )
            hook(getGlobal)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/feature-unlock-global-settings")
                .intercept(XposedInterface.Hooker { chain ->
                    if (probingNative.get() != true) {
                        when (chain.args.getOrNull(1)) {
                            "MI_COOLER_BT_STATUS" -> if (isUnlocked(ExclusiveFeature.GAME_UPQ)) {
                                return@Hooker "1"
                            }
                            ThemePrefs.SETTING_GPU_TUNER_SWITCH -> if (
                                isUnlocked(ExclusiveFeature.GAME_GPU_TUNER) ||
                                isUnlocked(ExclusiveFeature.GAME_VRS)
                            ) {
                                return@Hooker "true"
                            }
                        }
                    }
                    chain.proceed()
                })
            runCatching {
                val getGlobalForUser = android.provider.Settings.Global::class.java.getDeclaredMethod(
                    "getStringForUser",
                    android.content.ContentResolver::class.java,
                    String::class.java,
                    Int::class.javaPrimitiveType
                )
                getGlobalForUser.isAccessible = true
                hook(getGlobalForUser)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/feature-unlock-global-settings-user")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (probingNative.get() != true) {
                            when (chain.args.getOrNull(1)) {
                                "MI_COOLER_BT_STATUS" -> if (isUnlocked(ExclusiveFeature.GAME_UPQ)) {
                                    return@Hooker "1"
                                }
                                ThemePrefs.SETTING_GPU_TUNER_SWITCH -> if (
                                    isUnlocked(ExclusiveFeature.GAME_GPU_TUNER) ||
                                    isUnlocked(ExclusiveFeature.GAME_VRS)
                                ) {
                                    return@Hooker "true"
                                }
                            }
                        }
                        chain.proceed()
                    })
            }
            okHooks.add("GlobalSettings")
        }.onFailure { skippedHooks.add("GlobalSettings") }

        runCatching {
            val proxyClass = listOf(
                "com.xiaomi.joyose.securitycenter.IGPUTunerInterface\$Stub\$Proxy",
                "com.xiaomi.joyose.securitycenter.IGPUTunerInterface\$Stub\$a"
            ).firstNotNullOfOrNull { name ->
                runCatching { Class.forName(name, false, classLoader) }.getOrNull()
            } ?: throw ClassNotFoundException("IGPUTunerInterface proxy not found")
            var proxyCount = 0
            runCatching {
                val m = proxyClass.getMethod("checkSupportGpuTuner")
                hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/sc-gputuner-proxy-support")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (isUnlocked(ExclusiveFeature.GAME_GPU_TUNER) ||
                            isUnlocked(ExclusiveFeature.GAME_UPQ) ||
                            isUnlocked(ExclusiveFeature.GAME_VRS)
                        ) {
                            return@Hooker true
                        }
                        chain.proceed()
                    })
                proxyCount++
            }
            runCatching {
                val m = proxyClass.getMethod("getSupportVRSAppStatus")
                hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/sc-gputuner-proxy-vrs")
                    .intercept(XposedInterface.Hooker { chain ->
                        val original = chain.proceed() as? String
                        if (!isUnlocked(ExclusiveFeature.GAME_VRS)) return@Hooker original
                        runCatching {
                            JoyoseGpuHook.buildExpandedVrsJson(original, hostAppContext)
                        }.getOrDefault(original)
                    })
                proxyCount++
            }
            runCatching {
                val m = proxyClass.getMethod("getSupportUPQModeAppList")
                hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/sc-gputuner-proxy-upq")
                    .intercept(XposedInterface.Hooker { chain ->
                        val original = chain.proceed() as? String
                        if (!isUnlocked(ExclusiveFeature.GAME_UPQ)) return@Hooker original
                        runCatching {
                            JoyoseGpuHook.buildExpandedUpqJson(original)
                        }.getOrDefault(original)
                    })
                proxyCount++
            }
            if (proxyCount > 0) okHooks.add("GpuTunerProxy($proxyCount)") else skippedHooks.add("GpuTunerProxy")
        }.onFailure { skippedHooks.add("GpuTunerProxy") }

        runCatching {
            val gpuUpqUtils = Class.forName(
                "com.miui.gamebooster.utils.gpu.GpuUPQModeUtils",
                false,
                classLoader
            )
            val isPkgSupported = gpuUpqUtils.declaredMethods.firstOrNull { m ->
                m.parameterCount == 1 &&
                    m.parameterTypes[0] == String::class.java &&
                    m.returnType == Boolean::class.javaPrimitiveType
            }
            if (isPkgSupported != null) {
                isPkgSupported.isAccessible = true
                hook(isPkgSupported)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/feature-unlock-upq-gpu-pkg")
                    .intercept(XposedInterface.Hooker { chain ->
                        val pkg = chain.args.getOrNull(0) as? String
                        if (isUnlocked(ExclusiveFeature.GAME_UPQ) &&
                            pkg != null &&
                            pkg in JoyoseGpuHook.YSRE_NATIVE_GAMES
                        ) {
                            return@Hooker true
                        }
                        chain.proceed()
                    })
                okHooks.add("GpuUPQModeUtils")
            } else {
                skippedHooks.add("GpuUPQModeUtils")
            }
        }.onFailure { skippedHooks.add("GpuUPQModeUtils") }

        val activeList = unlockedFeatures.joinToString(",") { it.name }
        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "FeatureUnlock",
            "Feature unlock hooks installed (active=${unlockedFeatures.size}: [$activeList], " +
                "ok=[${okHooks.joinToString(",")}], skipped=[${skippedHooks.joinToString(",")}])"
        )
    }

    private fun installHostNativeProbeHook(classLoader: ClassLoader) {
        runCatching {
            val appClass = Class.forName("com.miui.securitycenter.Application", false, classLoader)
            val onCreate = appClass.getDeclaredMethod("onCreate")
            onCreate.isAccessible = true
            hook(onCreate)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/native-feature-probe")
                .intercept(XposedInterface.Hooker { chain ->
                    val res = chain.proceed()
                    val app = chain.thisObject as? Context
                    if (app != null) {
                        hostAppContext = app.applicationContext ?: app
                        ModuleLogger.bindXposedContext(app)
                        reportNativeFeaturesOnce(app)
                        val apkPath = app.applicationInfo?.sourceDir
                        GameHdrHook.install(
                            xposed = this,
                            context = app,
                            apkPath = apkPath,
                            classLoader = classLoader
                        ) {
                            isUnlocked(ExclusiveFeature.GAME_HDR)
                        }
                        MacroBlacklistHook.installAsync(
                            xposed = this,
                            apkPath = apkPath,
                            classLoader = classLoader
                        ) {
                            isUnlocked(ExclusiveFeature.GAME_MACRO_BLACKLIST)
                        }
                    }
                    res
                })
        }
    }

    private fun reportNativeFeaturesOnce(context: Context) {
        if (nativeFeaturesReported) return
        nativeFeaturesReported = true
        val appCtx = context.applicationContext ?: context
        Thread {
            try {
                probingNative.set(true)
                val probed = try {
                    DeviceFeatureProbe.probeAllStates(appCtx)
                } finally {
                    probingNative.set(false)
                }
                val bundle = android.os.Bundle().apply {
                    for ((feature, state) in probed) {
                        putInt(PreviewProvider.stateKey(feature), state.code)
                    }
                }
                appCtx.contentResolver.call(
                    PreviewProvider.CONTENT_URI,
                    PreviewProvider.METHOD_REPORT_NATIVE_FEATURES,
                    null,
                    bundle
                )
            } catch (_: Throwable) {
                // Provider may not be reachable when module app is stopped.
            }
        }.start()
    }

    private fun reapplyTheming() {
        if (!themeEnabled) {
            FpsRecorder.reset(sessions.keys.firstOrNull()?.context)
            sessions.keys.forEach {
                SidebarAppearance.clear(it)
                SidebarMaterial.clear(it)
                applyGameHeaderVisibility(it)
            }
            videoSessions.keys.forEach {
                SidebarAppearance.clear(it)
                SidebarMaterial.clear(it)
            }
            return
        }
        sessions.keys.forEach { root ->
            applyGameHeaderVisibility(root)
            applySidebarMaterial(root, SidebarTarget.GAME)
            applySidebarBackground(root, SidebarTarget.GAME)
        }
        videoSessions.keys.forEach { root ->
            applySidebarMaterial(root, SidebarTarget.VIDEO)
            applySidebarBackground(root, SidebarTarget.VIDEO)
        }
        dockSessions.keys.forEach { dock ->
            applyDockCapsuleMaterial(dock)
        }
    }

    private fun applySidebarMaterial(root: ViewGroup, target: SidebarTarget) {
        val effectiveStyle = if (themeEnabled) sidebarMaterial else SidebarMaterialStyle.STOCK_FROSTED
        SidebarMaterial.apply(root, effectiveStyle, target, fullCapsule = themeEnabled && fullDockCapsule)
    }

    private fun applyDockCapsuleMaterial(dock: ViewGroup) {
        val effectiveStyle = if (themeEnabled) sidebarMaterial else SidebarMaterialStyle.STOCK_FROSTED
        SidebarMaterial.applyDockCapsule(dock, effectiveStyle, fullCapsule = themeEnabled && fullDockCapsule)
    }

    private fun reapplySidebarMaterial() {
        sessions.keys.forEach { root ->
            applySidebarMaterial(root, SidebarTarget.GAME)
            schedulePreviewCapture(root, SidebarTarget.GAME, 350L)
        }
        videoSessions.keys.forEach { root ->
            applySidebarMaterial(root, SidebarTarget.VIDEO)
            schedulePreviewCapture(root, SidebarTarget.VIDEO, 350L)
        }
        dockSessions.keys.forEach { dock ->
            applyDockCapsuleMaterial(dock)
        }
    }

    private fun reapplyGameHeaderVisibility() {
        sessions.keys.forEach { root ->
            applyGameHeaderVisibility(root)
            schedulePreviewCapture(root, SidebarTarget.GAME, 350L)
        }
    }

    private fun findHostViewByName(container: ViewGroup, entryName: String): View? {
        val pkg = container.context.packageName
        val id = runCatching { container.resources.getIdentifier(entryName, "id", pkg) }.getOrDefault(0)
        if (id != 0) {
            container.findViewById<View>(id)?.let { return it }
        }
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            val name = runCatching {
                if (child.id != View.NO_ID) child.resources.getResourceEntryName(child.id) else ""
            }.getOrDefault("")
            if (name == entryName) return child
            if (child is ViewGroup) {
                findHostViewByName(child, entryName)?.let { return it }
            }
        }
        return null
    }

    private fun findPrimaryScrollContainer(root: ViewGroup): ViewGroup? {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is ViewGroup) {
                val cls = child.javaClass.name
                if (child is android.widget.ScrollView || cls.endsWith("NestedScrollView")) {
                    return child
                }
                findPrimaryScrollContainer(child)?.let { return it }
            }
        }
        return null
    }

    /**
     * Hides the stock "游戏工具 / 游戏中心" top tab bar (and single-tab title
     * banner) inside Game Toolbox so only a single unified panel remains,
     * switching off Game Center cleanly first and restoring original margins
     * when toggled back off.
     */
    private fun applyGameHeaderVisibility(root: ViewGroup) {
        val mainContainer = root.parent as? ViewGroup ?: return
        val shouldHide = themeEnabled && hideGameHeader
        val titleContainer = findHostViewByName(mainContainer, "layout_game_title")
        val titleDual = findHostViewByName(mainContainer, "layout_game_title_dual")
        val titleSingle = findHostViewByName(mainContainer, "layout_game_title_single")
        val titleRadio = findHostViewByName(mainContainer, "game_toolbox_title_radio") as? android.widget.RadioGroup
        val toolboxTab = findHostViewByName(mainContainer, "title_game_toolbox")
        val gameCenterView = findHostViewByName(mainContainer, "game_center_container_view")

        if (shouldHide) {
            if (titleRadio != null && toolboxTab != null &&
                toolboxTab.id != View.NO_ID &&
                titleRadio.checkedRadioButtonId != toolboxTab.id
            ) {
                runCatching { titleRadio.check(toolboxTab.id) }
            }
            val scrollView = findPrimaryScrollContainer(root)
            val lp = root.layoutParams as? ViewGroup.MarginLayoutParams
            val saved = headerLayoutStates.getOrPut(root) {
                HeaderLayoutState(
                    origTitleVisibility = titleContainer?.visibility ?: View.VISIBLE,
                    origDualVisibility = titleDual?.visibility ?: View.VISIBLE,
                    origSingleVisibility = titleSingle?.visibility ?: View.GONE,
                    origRootTopMargin = lp?.topMargin ?: 0,
                    scrollView = scrollView,
                    origScrollPaddingTop = scrollView?.paddingTop ?: 0,
                    origScrollClipToPadding = scrollView?.clipToPadding ?: true
                )
            }
            if (titleContainer != null) {
                titleContainer.visibility = View.GONE
            } else {
                titleDual?.visibility = View.GONE
                titleSingle?.visibility = View.GONE
            }
            gameCenterView?.visibility = View.GONE
            if (root.visibility != View.VISIBLE) {
                root.visibility = View.VISIBLE
            }
            val blankTopPx = saved.origRootTopMargin.takeIf { it > 0 }
                ?: titleContainer?.height?.takeIf { it > 0 }
                ?: run {
                    val res = root.resources
                    val id = res.getIdentifier(
                        "iv_game_toolbox_main_view_margin_top",
                        "dimen",
                        root.context.packageName
                    )
                    if (id != 0) res.getDimensionPixelOffset(id)
                    else (34f * res.displayMetrics.density + 0.5f).toInt()
                }
            val targetScroll = saved.scrollView ?: scrollView
            if (targetScroll != null) {
                if (lp != null && lp.topMargin != 0) {
                    lp.topMargin = 0
                    root.layoutParams = lp
                }
                val wantedPadTop = saved.origScrollPaddingTop + blankTopPx
                if (targetScroll.paddingTop != wantedPadTop || targetScroll.clipToPadding) {
                    targetScroll.setPadding(
                        targetScroll.paddingLeft,
                        wantedPadTop,
                        targetScroll.paddingRight,
                        targetScroll.paddingBottom
                    )
                    targetScroll.clipToPadding = false
                }
            } else if (lp != null && lp.topMargin != blankTopPx) {
                lp.topMargin = blankTopPx
                root.layoutParams = lp
            }
            root.requestLayout()
            mainContainer.requestLayout()
        } else {
            val saved = headerLayoutStates.remove(root) ?: return
            if (titleContainer != null) {
                titleContainer.visibility = saved.origTitleVisibility
            } else {
                titleDual?.visibility = saved.origDualVisibility
                titleSingle?.visibility = saved.origSingleVisibility
            }
            val lp = root.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null && lp.topMargin != saved.origRootTopMargin) {
                lp.topMargin = saved.origRootTopMargin
                root.layoutParams = lp
            }
            saved.scrollView?.let { sv ->
                sv.setPadding(
                    sv.paddingLeft,
                    saved.origScrollPaddingTop,
                    sv.paddingRight,
                    sv.paddingBottom
                )
                sv.clipToPadding = saved.origScrollClipToPadding
            }
            root.requestLayout()
            mainContainer.requestLayout()
        }
    }

    private fun reapplyBackgrounds() {
        sessions.keys.forEach { root -> applySidebarBackground(root, SidebarTarget.GAME) }
        videoSessions.keys.forEach { root -> applySidebarBackground(root, SidebarTarget.VIDEO) }
    }

    private fun reapplyVisibleMetrics() {
        val currentMetrics = visibleMetrics
        val currentDetailed = detailedCoreUsage
        val currentChart = chartMetric
        val ctx = sessions.keys.firstOrNull()?.context
        FpsRecorder.setActiveChartMetric(ctx, currentChart)
        sessions.values.forEach { session ->
            session.updateMetricConfig(currentMetrics, currentDetailed, currentChart)
        }
    }

    private fun syncConfigFromProvider(context: Context, pendingRoot: ViewGroup? = null) {
        val appCtx = context.applicationContext ?: context
        Thread {
            try {
                val bundle = appCtx.contentResolver.call(
                    PreviewProvider.CONTENT_URI,
                    PreviewProvider.METHOD_GET_CONFIG,
                    null,
                    null
                ) ?: return@Thread

                val newEnabled = bundle.getBoolean(ThemePrefs.KEY_ENABLED, themeEnabled)
                val newMetrics = SidebarMetric.parse(bundle.getString(ThemePrefs.KEY_VISIBLE_METRICS))
                val newDetailed = bundle.getBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, detailedCoreUsage)
                val newChart = ChartMetric.parse(bundle.getString(ThemePrefs.KEY_CHART_METRIC))
                val newHideGameHeader = bundle.getBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, hideGameHeader)
                val newMaterial = if (bundle.containsKey(ThemePrefs.KEY_SIDEBAR_MATERIAL)) {
                    SidebarMaterialStyle.parse(bundle.getString(ThemePrefs.KEY_SIDEBAR_MATERIAL))
                } else {
                    sidebarMaterial
                }
                val newFullDockCapsule = bundle.getBoolean(
                    ThemePrefs.KEY_FULL_DOCK_CAPSULE,
                    fullDockCapsule
                )
                val newLandscapeTwoColDock = bundle.getBoolean(
                    ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK,
                    landscapeTwoColDock
                )
                val newLogLevel = LogOutputLevel.parse(bundle.getString(ThemePrefs.KEY_LOG_LEVEL))
                ModuleLogger.outputLevel = newLogLevel
                val syncedUnlocks = LinkedHashSet<ExclusiveFeature>()
                for (feature in ExclusiveFeature.entries) {
                    val fallback = feature in unlockedFeatures
                    if (bundle.getBoolean(feature.prefKey, fallback)) {
                        syncedUnlocks.add(feature)
                    }
                }
                unlockedFeatures = syncedUnlocks
                reportNativeFeaturesOnce(appCtx)
                val newBgEnabled = bundle.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false)
                val newBgOpacity = bundle.getFloat(
                    ThemePrefs.KEY_BACKGROUND_OPACITY,
                    ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                )
                val newSyncMode = BackgroundSyncMode.parse(
                    bundle.getString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE)
                )
                val newVideoResume = bundle.getBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, false)
                val newBgRev = bundle.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0)
                val newSlots = HashMap<String, LiveBgSlot>(4)
                var slotsChanged = false
                for (slotKeys in allSlotKeys()) {
                    val slot = readSlotFromBundle(bundle, slotKeys, newBgOpacity)
                    newSlots[slotKeys.id] = slot
                    if (liveSlots[slotKeys.id] != slot) {
                        slotsChanged = true
                    }
                }

                val newStyleConfig = readStyleConfigFromBundle(bundle)
                val styleChanged = liveStyleConfig != newStyleConfig
                val bgChanged = liveBackgroundEnabled != newBgEnabled ||
                    liveBackgroundOpacity != newBgOpacity ||
                    liveBackgroundSyncMode != newSyncMode ||
                    liveVideoResumePosition != newVideoResume ||
                    liveBackgroundRevision != newBgRev ||
                    slotsChanged
                val enabledChanged = themeEnabled != newEnabled
                val headerChanged = hideGameHeader != newHideGameHeader
                val materialChanged = sidebarMaterial != newMaterial ||
                    fullDockCapsule != newFullDockCapsule
                val twoColChanged = landscapeTwoColDock != newLandscapeTwoColDock
                val configChanged = enabledChanged ||
                    visibleMetrics != newMetrics ||
                    detailedCoreUsage != newDetailed ||
                    chartMetric != newChart

                themeEnabled = newEnabled
                visibleMetrics = newMetrics
                detailedCoreUsage = newDetailed
                chartMetric = newChart
                hideGameHeader = newHideGameHeader
                sidebarMaterial = newMaterial
                fullDockCapsule = newFullDockCapsule
                landscapeTwoColDock = newLandscapeTwoColDock
                liveBackgroundEnabled = newBgEnabled
                liveBackgroundOpacity = newBgOpacity
                liveBackgroundSyncMode = newSyncMode
                liveVideoResumePosition = newVideoResume
                liveBackgroundRevision = newBgRev
                liveStyleConfig = newStyleConfig
                liveSlots.putAll(newSlots)
                ChartRecorder.setActiveMode(appCtx, newChart)

                mainHandler.post {
                    if (!newEnabled) {
                        FpsRecorder.reset(appCtx)
                    } else {
                        FpsRecorder.setActiveChartMetric(appCtx, newChart)
                    }
                    if (pendingRoot != null && newEnabled && sessions[pendingRoot] == null) {
                        ensureSession(pendingRoot)
                    } else {
                        if (configChanged) {
                            reapplyVisibleMetrics()
                        }
                        if (headerChanged || enabledChanged || !newEnabled) {
                            reapplyGameHeaderVisibility()
                        }
                        if (twoColChanged || enabledChanged || !newEnabled) {
                            LandscapeTwoColDock.reapplyAllTracked()
                        }
                        if (materialChanged || twoColChanged || enabledChanged || !newEnabled) {
                            reapplySidebarMaterial()
                        }
                        if (bgChanged || !newEnabled) {
                            reapplyBackgrounds()
                        } else if (styleChanged) {
                            reapplyStyles()
                        }
                    }
                }
            } catch (_: Throwable) {
                // Provider unavailable (e.g. module app stopped); fall back silently to RemotePreferences.
            }
        }.start()
    }

    private fun pickSlideshowImageId(
        slideKey: String,
        gallery: List<String>,
        order: SlideshowOrder,
        advance: Boolean
    ): String {
        val state = slideStates.getOrPut(slideKey) { SlideState() }
        val now = android.os.SystemClock.uptimeMillis()

        val existing = state.currentId
        if (existing != null && existing in gallery && (!advance || now - state.lastAdvanceMs < 400L)) {
            return existing
        }

        val nextIdx = if (gallery.size == 1) {
            0
        } else {
            val prevIdx = existing?.let { gallery.indexOf(it) }?.takeIf { it >= 0 } ?: state.index
            when (order) {
                SlideshowOrder.RANDOM -> {
                    if (prevIdx < 0) {
                        slideRandom.nextInt(gallery.size)
                    } else {
                        val pick = slideRandom.nextInt(gallery.size - 1)
                        if (pick >= prevIdx) pick + 1 else pick
                    }
                }
                SlideshowOrder.SEQUENTIAL -> {
                    if (prevIdx < 0) 0 else (prevIdx + 1) % gallery.size
                }
            }
        }
        val chosen = gallery[nextIdx]
        state.index = nextIdx
        state.currentId = chosen
        state.lastAdvanceMs = now
        return chosen
    }

    private fun applySidebarBackground(
        root: ViewGroup,
        target: SidebarTarget = SidebarTarget.GAME,
        advanceSlide: Boolean = false
    ) {
        val prefs = currentPrefs()
        val bgEnabled = liveBackgroundEnabled
            ?: (prefs?.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false) == true)
        val backgroundEnabled = themeEnabled && bgEnabled
        if (!backgroundEnabled) {
            backgroundGeneration[root] = (backgroundGeneration[root] ?: 0) + 1
            SidebarBackground.clear(root)
            applyAppearanceForRoot(root, null, ThemePrefs.DEFAULT_BACKGROUND_OPACITY, isVideo = false)
            return
        }

        val orientation = root.resources.configuration.orientation
        val isLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val syncMode = liveBackgroundSyncMode ?: BackgroundSyncMode.parse(
            prefs?.getString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE, null)
        )
        val effectiveTarget = when (syncMode) {
            BackgroundSyncMode.GAME_FOLLOWS_VIDEO ->
                if (target == SidebarTarget.GAME) SidebarTarget.VIDEO else target
            BackgroundSyncMode.VIDEO_FOLLOWS_GAME ->
                if (target == SidebarTarget.VIDEO) SidebarTarget.GAME else target
            BackgroundSyncMode.NONE -> target
        }
        val keys = slotKeysFor(effectiveTarget, isLandscape)
        val fallbackOpacity = liveBackgroundOpacity ?: prefs?.getFloat(
            ThemePrefs.KEY_BACKGROUND_OPACITY,
            ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        ) ?: ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        val slot = liveSlots[keys.id] ?: prefs?.let { readSlotFromPrefs(it, keys, fallbackOpacity) }
        if (slot == null || slot.useDefault) {
            backgroundGeneration[root] = (backgroundGeneration[root] ?: 0) + 1
            SidebarBackground.clear(root)
            applyAppearanceForRoot(root, null, ThemePrefs.DEFAULT_BACKGROUND_OPACITY, isVideo = false)
            return
        }

        val revision = if (liveBackgroundRevision >= 0) {
            liveBackgroundRevision
        } else {
            prefs?.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) ?: 0
        }
        val cornerRadiusPx = 24f * root.resources.displayMetrics.density

        if (slot.videoEnabled && slot.videoSet) {
            val videoKey = "${keys.videoFile}:$revision"
            val positionSlotKey = "${target.key}_${if (isLandscape) "land" else "port"}"
            val resumePlayback = liveVideoResumePosition
                ?: (prefs?.getBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, false) == true)
            if (SidebarBackground.isPlayingVideoKey(root, videoKey)) {
                SidebarBackground.updateOpacity(root, slot.opacity, slot.videoCrop, resumePlayback)
                applyAppearanceForRoot(root, activeBgSources[root]?.bitmap, slot.opacity, isVideo = true)
                return
            }
            val generation = (backgroundGeneration[root] ?: 0) + 1
            backgroundGeneration[root] = generation
            Thread {
                val poster = loadRemoteBitmap(keys.videoPosterFile) ?: loadRemoteBitmap(keys.legacyFile)
                val videoPfd = openRemoteFileOrNull(keys.videoFile)
                mainHandler.post {
                    if (backgroundGeneration[root] != generation || !root.isAttachedToWindow) {
                        runCatching { videoPfd?.close() }
                        return@post
                    }
                    val stillBgEnabled = liveBackgroundEnabled
                        ?: (currentPrefs()?.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false) == true)
                    val stillEnabled = themeEnabled && stillBgEnabled
                    if (stillEnabled && videoPfd != null) {
                        val latestResume = liveVideoResumePosition
                            ?: (currentPrefs()?.getBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, false) == true)
                        SidebarBackground.applyVideo(
                            root = root,
                            posterBitmap = poster,
                            videoPfd = videoPfd,
                            opacity = slot.opacity,
                            videoKey = videoKey,
                            cropRect = slot.videoCrop,
                            cornerRadiusPx = cornerRadiusPx,
                            positionSlotKey = positionSlotKey,
                            resumePlayback = latestResume
                        )
                        val paletteSource = if (latestResume) {
                            SidebarBackground.peekResumeFrame(root.context, positionSlotKey, videoKey) ?: poster
                        } else {
                            poster
                        }
                        SidebarMaterial.syncBackgroundRefraction(
                            root,
                            if (themeEnabled) sidebarMaterial else SidebarMaterialStyle.STOCK_FROSTED
                        )
                        applyAppearanceForRoot(root, paletteSource, slot.opacity, isVideo = true)
                    } else {
                        runCatching { videoPfd?.close() }
                        if (stillEnabled && poster != null) {
                            SidebarBackground.apply(root, poster, slot.opacity, cornerRadiusPx)
                            SidebarMaterial.syncBackgroundRefraction(
                                root,
                                if (themeEnabled) sidebarMaterial else SidebarMaterialStyle.STOCK_FROSTED
                            )
                            applyAppearanceForRoot(root, poster, slot.opacity, isVideo = false)
                        } else {
                            SidebarBackground.clear(root)
                            applyAppearanceForRoot(root, null, ThemePrefs.DEFAULT_BACKGROUND_OPACITY, isVideo = false)
                        }
                    }
                }
            }.start()
            return
        }

        if (slot.gallery.isNotEmpty()) {
            val slideKey = "${target.key}_${if (isLandscape) "land" else "port"}"
            val chosenId = if (slot.slideshowEnabled) {
                pickSlideshowImageId(slideKey, slot.gallery, slot.slideshowOrder, advance = advanceSlide)
            } else {
                slot.activeImage?.takeIf { it in slot.gallery } ?: slot.gallery.first()
            }
            val targetRemoteFile = ThemePrefs.galleryRemoteFile(isLandscape, chosenId, effectiveTarget)
            val generation = (backgroundGeneration[root] ?: 0) + 1
            backgroundGeneration[root] = generation
            Thread {
                val bitmap = loadRemoteBitmap(targetRemoteFile) ?: loadRemoteBitmap(keys.legacyFile)
                mainHandler.post {
                    if (backgroundGeneration[root] != generation) return@post
                    val stillBgEnabled = liveBackgroundEnabled
                        ?: (currentPrefs()?.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false) == true)
                    val stillEnabled = themeEnabled && stillBgEnabled
                    if (stillEnabled && bitmap != null) {
                        SidebarBackground.apply(root, bitmap, slot.opacity, cornerRadiusPx)
                        SidebarMaterial.syncBackgroundRefraction(
                            root,
                            if (themeEnabled) sidebarMaterial else SidebarMaterialStyle.STOCK_FROSTED
                        )
                        applyAppearanceForRoot(root, bitmap, slot.opacity, isVideo = false)
                    } else {
                        SidebarBackground.clear(root)
                        applyAppearanceForRoot(root, null, ThemePrefs.DEFAULT_BACKGROUND_OPACITY, isVideo = false)
                    }
                }
            }.start()
            return
        }

        if (!slot.slotSet || slot.mediaType != BackgroundMediaType.IMAGE) {
            backgroundGeneration[root] = (backgroundGeneration[root] ?: 0) + 1
            SidebarBackground.clear(root)
            applyAppearanceForRoot(root, null, ThemePrefs.DEFAULT_BACKGROUND_OPACITY, isVideo = false)
            return
        }

        val generation = (backgroundGeneration[root] ?: 0) + 1
        backgroundGeneration[root] = generation

        Thread {
            val bitmap = loadRemoteBitmap(keys.legacyFile)
            mainHandler.post {
                if (backgroundGeneration[root] != generation) return@post
                val stillBgEnabled = liveBackgroundEnabled
                    ?: (currentPrefs()?.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false) == true)
                val stillEnabled = themeEnabled && stillBgEnabled
                if (stillEnabled && bitmap != null) {
                    SidebarBackground.apply(root, bitmap, slot.opacity, cornerRadiusPx)
                    SidebarMaterial.syncBackgroundRefraction(
                        root,
                        if (themeEnabled) sidebarMaterial else SidebarMaterialStyle.STOCK_FROSTED
                    )
                    applyAppearanceForRoot(root, bitmap, slot.opacity, isVideo = false)
                } else {
                    SidebarBackground.clear(root)
                    applyAppearanceForRoot(root, null, ThemePrefs.DEFAULT_BACKGROUND_OPACITY, isVideo = false)
                }
            }
        }.start()
    }

    private fun openRemoteFileOrNull(name: String): ParcelFileDescriptor? {
        return try {
            openRemoteFile(name)
        } catch (t: Throwable) {
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "Background",
                "Sidebar video $name unavailable (${t.javaClass.simpleName}: ${t.message})"
            )
            null
        }
    }

    private fun loadRemoteBitmap(name: String): Bitmap? {
        return try {
            val descriptor = openRemoteFile(name)
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                BitmapFactory.decodeStream(input)
            }
        } catch (t: Throwable) {
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "Background",
                "Sidebar background $name unavailable (${t.javaClass.simpleName}: ${t.message})"
            )
            null
        }
    }

    /**
     * The host container constructor receives the current game package:
     * (Context, String gamePackage, int, boolean, boolean).  Use it to give
     * each game its own FPS history instead of showing the previous game's
     * curve in a newly opened game.
     */
    private fun installGameContextHook(hostClass: Class<*>, loader: ClassLoader) {
        val constructors = hostClass.declaredConstructors
        val gameCtor = constructors.firstOrNull {
            val t = it.parameterTypes
            t.size >= 2 &&
                t[0] == Context::class.java &&
                t[1] == String::class.java &&
                (t.size == 5 || t.size == 2)
        } ?: constructors.firstOrNull {
            val t = it.parameterTypes
            t.size >= 2 && t[0] == Context::class.java && t[1] == String::class.java
        }
        if (gameCtor == null) {
            Log.w(TAG, "host game-context constructor not found; FPS history cannot be split by game")
            return
        }
        gameCtor.isAccessible = true
        try {
            hook(gameCtor)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/game-context")
                .intercept(XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val context = chain.getArg(0) as? Context
                    val game = chain.getArg(1) as? String
                    if (themeEnabled && context != null && game != null && GAME_PACKAGE.matches(game)) {
                        mainHandler.post { FpsRecorder.onGameContext(context, game) }
                    }
                    result
                })
            Log.i(TAG, "game-context hook installed for per-game FPS history")
        } catch (t: Throwable) {
            Log.w(TAG, "failed to install game-context hook", t)
        }
    }

    private fun installFrameRatePointHook(loader: ClassLoader) {
        try {
            val viewClass = Class.forName(
                "com.miui.gamebooster.framerate.FrameRateView",
                false,
                loader
            )
            val setters = viewClass.declaredMethods.filter {
                it.name == "g" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == IntArray::class.java
            }
            for (setter in setters) {
                setter.isAccessible = true
                hook(setter)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/fps-points-${setter.name}")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        if (themeEnabled) FpsRecorder.onPoints(chain.getArg(0) as? IntArray)
                        result
                    })
                Log.i(TAG, "FrameRateView point-array hook installed")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "FrameRateView point-array hook unavailable", t)
        }
    }

    /**
     * The host's mode switch starts its own bar pop animation inside
     * PerformancePanelViewNew.onCheckedChanged and also anchors the Wild Boost
     * banner ("狂暴引擎已开启") via getLocationOnScreen() on PerformancePanelViewNew's
     * parent lane. Because our scrollable console lets that lane scroll upward
     * inside its ScrollView (and hide-header removes the 34dp title bar), we
     * compensate the reported screen Y during onCheckedChanged so the banner
     * always stays aligned to the top edge of the sidebar panel.
     */
    private fun installModeSwitchHook(loader: ClassLoader) {
        installModeToastLocationHook()
        try {
            val panelClass = Class.forName(PERFORMANCE_PANEL_CLASS, false, loader)
            val method = panelClass.declaredMethods.firstOrNull {
                it.name == "onCheckedChanged" &&
                    it.parameterCount == 2 &&
                    it.returnType == Void.TYPE
            } ?: run {
                Log.w(TAG, "PerformancePanelViewNew.onCheckedChanged(RadioGroup,int) not found")
                return
            }
            method.isAccessible = true
            hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/mode-switch")
                .intercept(XposedInterface.Hooker { chain ->
                    val panel = chain.thisObject as? View
                    val fix = if (themeEnabled && panel != null) {
                        computeModeToastAnchorFix(panel)
                    } else {
                        null
                    }
                    if (fix != null) {
                        modeToastAnchorFix.set(fix)
                    }
                    val result = try {
                        chain.proceed()
                    } finally {
                        if (fix != null) {
                            modeToastAnchorFix.remove()
                        }
                    }
                    if (themeEnabled && panel != null) dispatchModeChanged(panel)
                    result
                })
            Log.i(TAG, "mode-switch hook installed")
        } catch (t: Throwable) {
            Log.w(TAG, "failed to install mode-switch hook", t)
        }
    }

    private fun installModeToastLocationHook() {
        try {
            val getLocationOnScreen = View::class.java.getMethod(
                "getLocationOnScreen",
                IntArray::class.java
            )
            hook(getLocationOnScreen)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/mode-toast-anchor")
                .intercept(XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val fix = modeToastAnchorFix.get() ?: return@Hooker result
                    val self = chain.thisObject as? View ?: return@Hooker result
                    if (self === fix.anchor || self === fix.panel) {
                        val out = chain.getArg(0) as? IntArray
                        if (out != null && out.size >= 2) {
                            if (fix.overrideY != null) {
                                out[1] = fix.overrideY
                            } else if (fix.deltaY != 0) {
                                out[1] += fix.deltaY
                            }
                        }
                    }
                    result
                })
        } catch (t: Throwable) {
            Log.w(TAG, "failed to install mode-toast anchor hook", t)
        }
    }

    private fun computeModeToastAnchorFix(panel: View): ModeToastAnchorFix? {
        val anchor = panel.parent as? View ?: return null
        var totalScrollY = 0
        var current: View? = anchor
        while (current != null) {
            if (current is ViewGroup && sessions.containsKey(current)) {
                break
            }
            val parentView = current.parent as? View ?: break
            totalScrollY += parentView.scrollY
            current = parentView
        }
        if (totalScrollY == 0) return null
        return ModeToastAnchorFix(
            panel = panel,
            anchor = anchor,
            deltaY = totalScrollY,
            overrideY = null
        )
    }

    private fun dispatchModeChanged(panel: View) {
        var current: View? = panel
        while (current != null) {
            if (current is ViewGroup) {
                sessions[current]?.onHostModeChanged()
            }
            current = current.parent as? View
        }
    }

    /**
     * The stock FrameRateViewController release path pauses/stops its data
     * service and releases the view. Keeping exactly one controller/view alive
     * lets the host service continue sampling after the sidebar is closed.
     * Extra controllers created when the sidebar reopens are detached without
     * pausing the service; the persistent one remains the background recorder.
     */
    private fun installFrameRatePersistenceHooks(loader: ClassLoader) {
        try {
            val controllerClass = Class.forName(
                "com.miui.gamebooster.framerate.FrameRateViewController",
                false,
                loader
            )
            val release = controllerClass.declaredMethods.firstOrNull {
                it.name == "g" && it.parameterCount == 0 && it.returnType == Void.TYPE
            }
            if (release == null) {
                Log.w(TAG, "FrameRateViewController.g() not found; background FPS recording unavailable")
            } else {
                release.isAccessible = true
                hook(release)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/fps-release")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (!themeEnabled) {
                            chain.proceed()
                        } else {
                            val controller = chain.thisObject
                            val decision = try {
                                FpsRecorder.onControllerRelease(controller)
                            } catch (t: Throwable) {
                                Log.w(TAG, "FPS release hook failed; letting host release run", t)
                                FpsRecorder.ReleaseDecision(skipOriginal = false, contextForRestart = null)
                            }
                            if (decision.skipOriginal) {
                                null
                            } else {
                                val result = chain.proceed()
                                FpsRecorder.afterHostRelease(decision.contextForRestart)
                                result
                            }
                        }
                    })
                Log.i(TAG, "persistent FPS recorder hook installed on FrameRateViewController")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "FrameRateViewController unavailable; background FPS recording disabled", t)
        }

        try {
            val dockClass = Class.forName(
                "com.miui.gamebooster.service.DockWindowManagerService",
                false,
                loader
            )
            val destroy = dockClass.declaredMethods.firstOrNull {
                it.name == "onDestroy" && it.parameterCount == 0
            }
            if (destroy != null) {
                destroy.isAccessible = true
                hook(destroy)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/dock-destroy")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        FpsRecorder.reset(chain.thisObject as? Context)
                        result
                    })
                Log.i(TAG, "persistent FPS recorder reset hook installed on DockWindowManagerService")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "DockWindowManagerService.onDestroy unavailable", t)
        }

        installDockSessionHooks(loader)
    }

    /**
     * DockWindowManagerService stays alive across games (handling global
     * sidebar, video toolbox, and Game Turbo). Game sessions start and end via
     * GameBoosterWindowBinder's AIDL enterDockMode/exitDockMode calls rather
     * than Service.onDestroy(). Hooking them by exact signature stops
     * background recording and clears the 1-minute curve as soon as the user
     * exits or restarts a game.
     */
    private fun installDockSessionHooks(loader: ClassLoader) {
        try {
            val binderClass = Class.forName(
                "com.miui.gamebooster.service.DockWindowManagerService\$GameBoosterWindowBinder",
                false,
                loader
            )
            val outerContextField = binderClass.declaredFields.firstOrNull {
                Context::class.java.isAssignableFrom(it.type)
            }?.apply { isAccessible = true }

            val intType = Int::class.javaPrimitiveType
            val boolType = Boolean::class.javaPrimitiveType

            val enterMethod = binderClass.declaredMethods.firstOrNull { m ->
                Modifier.isPublic(m.modifiers) &&
                    !m.isSynthetic &&
                    m.returnType == Void.TYPE &&
                    m.parameterCount == 5 &&
                    m.parameterTypes[0] == intType &&
                    m.parameterTypes[1] == boolType &&
                    m.parameterTypes[2] == String::class.java &&
                    m.parameterTypes[3] == String::class.java &&
                    m.parameterTypes[4] == intType
            }
            if (enterMethod != null) {
                enterMethod.isAccessible = true
                hook(enterMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/dock-enter")
                    .intercept(XposedInterface.Hooker { chain ->
                        val dockType = chain.getArg(0) as? Int
                        val pkg = chain.getArg(2) as? String
                        val ctx = resolveBinderContext(chain.thisObject, outerContextField)
                        if (dockType == DOCK_TYPE_GAME) {
                            if (themeEnabled && ctx != null && pkg != null && GAME_PACKAGE.matches(pkg)) {
                                mainHandler.post {
                                    FpsRecorder.setActiveChartMetric(ctx, chartMetric)
                                    FpsRecorder.onGameContext(ctx, pkg)
                                    syncConfigFromProvider(ctx)
                                }
                            }
                        } else if (dockType != null) {
                            mainHandler.post {
                                FpsRecorder.onGameSessionPause(ctx, "enterDockMode($dockType,$pkg)")
                            }
                        }
                        chain.proceed()
                    })
                Log.i(TAG, "game session enter hook installed on GameBoosterWindowBinder.${enterMethod.name}")
            }

            val exitMethod = binderClass.declaredMethods.firstOrNull { m ->
                Modifier.isPublic(m.modifiers) &&
                    !m.isSynthetic &&
                    m.returnType == Void.TYPE &&
                    m.parameterCount == 1 &&
                    m.parameterTypes[0] == intType
            }
            if (exitMethod != null) {
                exitMethod.isAccessible = true
                hook(exitMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/dock-exit")
                    .intercept(XposedInterface.Hooker { chain ->
                        val dockType = chain.getArg(0) as? Int
                        if (dockType == DOCK_TYPE_GAME) {
                            val ctx = resolveBinderContext(chain.thisObject, outerContextField)
                            mainHandler.post {
                                FpsRecorder.onGameSessionPause(ctx, "exitDockMode(1)")
                            }
                        }
                        chain.proceed()
                    })
                Log.i(TAG, "game session exit hook installed on GameBoosterWindowBinder.${exitMethod.name}")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "GameBoosterWindowBinder session hooks unavailable", t)
        }
    }

    private fun resolveBinderContext(binder: Any?, field: Field?): Context? {
        if (binder == null || field == null) return null
        return runCatching { field.get(binder) as? Context }.getOrNull()
    }

    /**
     * Links the stock "智能充电生效中" notification's "关闭" button back to our
     * direct hardware bypass controller so tapping it turns off smart_chg (1024)
     * and dismisses the notification even when bypass was enabled manually below
     * SideRoadChargeManager's automatic SoC threshold.
     */
    private fun installBypassNotificationStopHook(loader: ClassLoader) {
        try {
            val serviceClass = Class.forName(
                "com.miui.powercenter.provider.PowerSaveService",
                false,
                loader
            )
            val onStart = serviceClass.declaredMethods.firstOrNull {
                it.name == "onStartCommand" && it.parameterCount == 3
            } ?: return
            onStart.isAccessible = true
            hook(onStart)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/bypass-stop-notif")
                .intercept(XposedInterface.Hooker { chain ->
                    val intent = chain.getArg(0) as? Intent
                    val ctx = chain.thisObject as? Context
                    if (ctx != null && intent?.action == BypassChargeController.ACTION_STOP_BYPASS_SESSION) {
                        BypassChargeController.onNotificationStopRequested(ctx)
                    }
                    chain.proceed()
                })
            Log.i(TAG, "bypass notification stop hook installed on PowerSaveService.onStartCommand")
        } catch (t: Throwable) {
            Log.w(TAG, "PowerSaveService.onStartCommand hook unavailable", t)
        }
    }

    /**
     * PerformancePanelViewNew receives host-computed CPU/GPU/memory
     * percentages in void callback methods shaped like (int,int,int).
     * HyperGameTools uses the same callbacks as its "原厂 GPU 使用率回调"
     * source.  Hooking them here is the only way to get a real GPU percentage
     * on ROMs where the kgsl sysfs node exists but is stuck at 0.
     */
    private fun installGpuCallbackHooks(loader: ClassLoader) {
        val panelClass = try {
            Class.forName(PERFORMANCE_PANEL_CLASS, false, loader)
        } catch (t: Throwable) {
            Log.w(TAG, "PerformancePanelViewNew unavailable; GPU uses kgsl fallback", t)
            return
        }
        val intType = Int::class.javaPrimitiveType
        val callbacks = panelClass.declaredMethods.filter { method ->
            method.returnType == Void.TYPE &&
                method.parameterTypes.size == 3 &&
                method.parameterTypes.all { it == intType }
        }
        if (callbacks.isEmpty()) {
            Log.w(TAG, "no (int,int,int) GPU callbacks in PerformancePanelViewNew; using kgsl fallback")
            return
        }
        for (method in callbacks) {
            method.isAccessible = true
            try {
                hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/gpu-${method.name}")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val gpu = chain.getArg(1) as? Int
                        val view = chain.thisObject as? View
                        if (themeEnabled && gpu != null && view != null) {
                            val cpu = chain.getArg(0) as? Int
                            val memory = chain.getArg(2) as? Int
                            mainHandler.post {
                                dispatchNativeGpu(view, cpu, gpu, memory)
                            }
                        }
                        result
                    })
                Log.i(TAG, "host GPU callback hook installed: ${panelClass.simpleName}.${method.name}(int,int,int)")
            } catch (t: Throwable) {
                Log.w(TAG, "failed to hook GPU callback ${method.name}", t)
            }
        }
    }

    private fun dispatchNativeGpu(view: View, cpu: Int?, gpu: Int, memory: Int?) {
        if (gpu !in 0..100) return
        if (cpu != null && cpu !in -1..100) return
        if (memory != null && memory !in -1..100) return
        var current: Any? = view
        while (current is View) {
            sessions[current as? ViewGroup]?.onNativeGpuSample(cpu, gpu, memory)
            current = current.parent
        }
    }

    private fun ensureSession(root: ViewGroup) {
        if (!themeEnabled) return
        val existing = sessions[root]
        if (existing != null) {
            existing.updateMetricConfig(visibleMetrics, detailedCoreUsage, chartMetric)
            applyGameHeaderVisibility(root)
            applySidebarMaterial(root, SidebarTarget.GAME)
            applySidebarBackground(root, advanceSlide = true)
            syncConfigFromProvider(root.context)
            return
        }
        currentPrefs()?.let { prefs ->
            visibleMetrics = SidebarMetric.parse(prefs.getString(ThemePrefs.KEY_VISIBLE_METRICS, null))
            detailedCoreUsage = prefs.getBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, false)
            chartMetric = ChartMetric.parse(prefs.getString(ThemePrefs.KEY_CHART_METRIC, null))
            hideGameHeader = prefs.getBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, false)
            sidebarMaterial = SidebarMaterialStyle.parse(
                prefs.getString(ThemePrefs.KEY_SIDEBAR_MATERIAL, null)
            )
            fullDockCapsule = prefs.getBoolean(ThemePrefs.KEY_FULL_DOCK_CAPSULE, false)
            landscapeTwoColDock = prefs.getBoolean(ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK, false)
        }
        FpsRecorder.setActiveChartMetric(root.context, chartMetric)
        val session = PanelTheme(
            root = root,
            initialMetrics = visibleMetrics,
            initialDetailedCoreUsage = detailedCoreUsage,
            initialChartMetric = chartMetric,
            onAttachSync = {
                syncConfigFromProvider(root.context)
                applyGameHeaderVisibility(root)
                applySidebarMaterial(root, SidebarTarget.GAME)
                root.post { applySidebarMaterial(root, SidebarTarget.GAME) }
                root.postDelayed({ applySidebarMaterial(root, SidebarTarget.GAME) }, 140L)
                applySidebarBackground(root, advanceSlide = true)
            }
        )
        sessions[root] = session
        applyGameHeaderVisibility(root)
        applySidebarMaterial(root, SidebarTarget.GAME)
        root.post {
            applyGameHeaderVisibility(root)
            applySidebarMaterial(root, SidebarTarget.GAME)
        }
        root.addOnAttachStateChangeListener(session)
        if (root.isAttachedToWindow) {
            session.onViewAttachedToWindow(root)
        }
        syncConfigFromProvider(root.context)
        val outerContainer = SidebarBackground.captureTarget(root)
        if (outerContainer !== root) {
            val styleOnLayout = View.OnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
                if (r - l > 0 && b - t > 0 && liveStyleConfig?.isActive == true) {
                    SidebarAppearance.reapplyCached(root)
                }
            }
            outerContainer.addOnLayoutChangeListener(styleOnLayout)
            for (i in 0 until outerContainer.childCount) {
                val sibling = outerContainer.getChildAt(i)
                if (sibling !== root.parent && !SidebarBackground.isCustomBackgroundView(sibling)) {
                    sibling.addOnLayoutChangeListener(styleOnLayout)
                }
            }
        }
        root.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            if (r - l > 0 && b - t > 0) {
                val vg = v as ViewGroup
                schedulePreviewCapture(vg, SidebarTarget.GAME, 350L)
                if (liveStyleConfig?.isActive == true) {
                    SidebarAppearance.reapplyCached(vg)
                }
            }
        }
        applySidebarBackground(root, SidebarTarget.GAME, advanceSlide = !root.isAttachedToWindow)
        schedulePreviewCapture(root, SidebarTarget.GAME, 800L)
        root.postDelayed({
            if (root.isAttachedToWindow && root.width > 0 && root.height > 0) {
                capturePreviewIfNeeded(root, SidebarTarget.GAME, force = true)
            }
        }, 2600L)
    }

    private fun installGlassTouchGlowHook() {
        try {
            val dispatchTouch = ViewGroup::class.java.getMethod(
                "dispatchTouchEvent",
                MotionEvent::class.java
            )
            hook(dispatchTouch)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/glass-touch-glow")
                .intercept(XposedInterface.Hooker { chain ->
                    val host = chain.thisObject as? ViewGroup
                    val ev = chain.getArg(0) as? MotionEvent
                    if (host != null && ev != null && SidebarMaterial.hasTouchGlowHost(host)) {
                        SidebarMaterial.onHostTouchEvent(host, ev)
                    }
                    chain.proceed()
                })
        } catch (t: Throwable) {
            Log.w(TAG, "Glass touch glow hook unavailable", t)
        }
    }

    private fun installGlobalSidebarMaterialHook(loader: ClassLoader) {
        try {
            val turboClass = Class.forName(TURBO_LAYOUT_CLASS, false, loader)
            for (ctor in turboClass.declaredConstructors) {
                ctor.isAccessible = true
                hook(ctor)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/global-sidebar-ctor-${ctor.parameterCount}")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val layout = chain.thisObject as? ViewGroup
                        if (layout != null) {
                            ModuleLogger.bindXposedContext(layout.context)
                            mainHandler.post { attachGlobalSidebarTracker(layout) }
                        }
                        result
                    })
            }
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "ThemeEntry",
                "Global Sidebar material hook installed on TurboLayout"
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Global Sidebar material hook unavailable", t)
        }
    }

    private fun attachGlobalSidebarTracker(turboLayout: ViewGroup) {
        LandscapeTwoColDock.syncTurboLayout(turboLayout)
        if (turboLayoutsTracked[turboLayout] == true) {
            scanTurboLayoutForDockCapsule(turboLayout)
            return
        }
        turboLayoutsTracked[turboLayout] = true
        turboLayout.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View?, child: View?) {
                val vg = child as? ViewGroup ?: return
                if (isGlobalDockCapsule(vg)) {
                    LandscapeTwoColDock.applyToDock(vg, turboLayout)
                    ensureDockCapsuleSession(vg)
                } else {
                    vg.post {
                        if (isGlobalDockCapsule(vg)) {
                            LandscapeTwoColDock.applyToDock(vg, turboLayout)
                            ensureDockCapsuleSession(vg)
                        }
                    }
                }
            }

            override fun onChildViewRemoved(parent: View?, child: View?) = Unit
        })
        turboLayout.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                LandscapeTwoColDock.syncTurboLayout(turboLayout)
                scanTurboLayoutForDockCapsule(turboLayout)
            }

            override fun onViewDetachedFromWindow(v: View) = Unit
        })
        scanTurboLayoutForDockCapsule(turboLayout)
    }

    private fun scanTurboLayoutForDockCapsule(turboLayout: ViewGroup) {
        for (i in 0 until turboLayout.childCount) {
            val child = turboLayout.getChildAt(i) as? ViewGroup ?: continue
            if (isGlobalDockCapsule(child)) {
                ensureDockCapsuleSession(child)
            }
        }
    }

    private fun isGlobalDockCapsule(view: ViewGroup): Boolean {
        val idName = runCatching {
            if (view.id != View.NO_ID) view.resources.getResourceEntryName(view.id) else ""
        }.getOrDefault("")
        if (idName.contains("dock") && !idName.contains("toolbox") && !idName.contains("panel")) {
            return true
        }
        return containsClassByName(view, DOCK_RECYCLER_CLASS, maxDepth = 3)
    }

    private fun containsClassByName(group: ViewGroup, className: String, maxDepth: Int): Boolean {
        if (maxDepth <= 0) return false
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.javaClass.name == className) return true
            if (child is ViewGroup && containsClassByName(child, className, maxDepth - 1)) {
                return true
            }
        }
        return false
    }

    private fun ensureDockCapsuleSession(dock: ViewGroup) {
        LandscapeTwoColDock.applyToDock(dock)
        if (dockSessions[dock] == true) {
            syncConfigFromProvider(dock.context)
            applyDockCapsuleMaterial(dock)
            dock.post {
                LandscapeTwoColDock.applyToDock(dock)
                applyDockCapsuleMaterial(dock)
            }
            dock.postDelayed({ applyDockCapsuleMaterial(dock) }, 200L)
            dock.postDelayed({ applyDockCapsuleMaterial(dock) }, 460L)
            return
        }
        dockSessions[dock] = true
        dock.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                syncConfigFromProvider(dock.context)
                LandscapeTwoColDock.applyToDock(dock)
                applyDockCapsuleMaterial(dock)
                dock.post {
                    LandscapeTwoColDock.applyToDock(dock)
                    applyDockCapsuleMaterial(dock)
                }
                dock.postDelayed({ applyDockCapsuleMaterial(dock) }, 200L)
                dock.postDelayed({ applyDockCapsuleMaterial(dock) }, 460L)
            }

            override fun onViewDetachedFromWindow(v: View) = Unit
        })
        // Re-apply immediately whenever TurboLayout's slide-in animation finishes and
        // calls setFinalNewDockBackground() -> setBackgroundResource(...) or resets outline.
        dock.viewTreeObserver.addOnPreDrawListener {
            val effectiveStyle = if (themeEnabled) sidebarMaterial else SidebarMaterialStyle.STOCK_FROSTED
            val effectiveFullCap = themeEnabled && fullDockCapsule
            if (dock.isAttachedToWindow &&
                SidebarMaterial.needsDockReapply(dock, effectiveStyle, effectiveFullCap)
            ) {
                applyDockCapsuleMaterial(dock)
            }
            true
        }
        syncConfigFromProvider(dock.context)
        applyDockCapsuleMaterial(dock)
        dock.post { applyDockCapsuleMaterial(dock) }
        dock.postDelayed({ applyDockCapsuleMaterial(dock) }, 200L)
        dock.postDelayed({ applyDockCapsuleMaterial(dock) }, 460L)
    }

    private fun installVideoToolboxBackgroundHook(loader: ClassLoader) {
        try {
            val detailClass = Class.forName(VIDEO_DETAIL_CLASS, false, loader)
            val onFinishInflate = detailClass.getDeclaredMethod("onFinishInflate")
            onFinishInflate.isAccessible = true
            hook(onFinishInflate)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/vtb-bg-inflate")
                .intercept(XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val detailView = chain.thisObject as? View
                    if (detailView != null) {
                        ModuleLogger.bindXposedContext(detailView.context)
                        mainHandler.post { ensureVideoToolboxSession(detailView) }
                    }
                    result
                })
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "ThemeEntry",
                "Video Toolbox background hook installed on DetailSettingsLayout.onFinishInflate"
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Video Toolbox background hook unavailable", t)
        }
    }

    private fun resolveVideoToolboxRoot(detailView: View): ViewGroup? {
        // videobox_main_layout is FrameLayout(id/root) -> FrameLayout(id/main_content) ->
        // [ListView(lv_main_container), DetailSettingsLayout, SettingsDescLayout].
        // VideoBoxViewAdapter applies MIUI hardware blur + #D1252525 blend colors + 24dp
        // clipToOutline directly on id/main_content (detailView.parent), so our background
        // child view must sit at index 0 inside id/main_content (above its blur/blend layer
        // and behind the transparent ListView / DetailSettingsLayout).
        return detailView.parent as? ViewGroup
    }

    private fun ensureVideoToolboxSession(detailView: View) {
        val root = resolveVideoToolboxRoot(detailView) ?: return
        if (videoSessions[root] == true) {
            applySidebarMaterial(root, SidebarTarget.VIDEO)
            applySidebarBackground(root, SidebarTarget.VIDEO, advanceSlide = true)
            syncConfigFromProvider(root.context)
            return
        }
        videoSessions[root] = true
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val vg = v as? ViewGroup ?: return
                syncConfigFromProvider(vg.context)
                applySidebarMaterial(vg, SidebarTarget.VIDEO)
                vg.post { applySidebarMaterial(vg, SidebarTarget.VIDEO) }
                applySidebarBackground(vg, SidebarTarget.VIDEO, advanceSlide = true)
                schedulePreviewCapture(vg, SidebarTarget.VIDEO, 700L)
            }

            override fun onViewDetachedFromWindow(v: View) {
                val vg = v as? ViewGroup ?: return
                SidebarBackground.releaseVideo(vg)
                SidebarAppearance.onDetached(vg)
            }
        })
        root.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            if (r - l > 0 && b - t > 0) {
                val vg = v as ViewGroup
                schedulePreviewCapture(vg, SidebarTarget.VIDEO, 350L)
                if (liveStyleConfig?.isActive == true) {
                    SidebarAppearance.reapplyCached(vg)
                }
            }
        }
        syncConfigFromProvider(root.context)
        applySidebarMaterial(root, SidebarTarget.VIDEO)
        root.post { applySidebarMaterial(root, SidebarTarget.VIDEO) }
        // DetailSettingsLayout.onFinishInflate posts ensureVideoToolboxSession; by the time
        // this runs, VideoBoxView has usually already attached root to WindowManager so
        // onViewAttachedToWindow will not fire for this open. Always pass advanceSlide = true
        // here (pickSlideshowImageId's 400ms debounce prevents double-advance if attach fires after).
        applySidebarBackground(root, SidebarTarget.VIDEO, advanceSlide = true)
        schedulePreviewCapture(root, SidebarTarget.VIDEO, 800L)
        root.postDelayed({
            if (root.isAttachedToWindow && root.width > 0 && root.height > 0) {
                capturePreviewIfNeeded(root, SidebarTarget.VIDEO, force = true)
            }
        }, 2000L)
    }

    private fun schedulePreviewCapture(
        root: ViewGroup,
        target: SidebarTarget = SidebarTarget.GAME,
        delayMs: Long = 350L
    ) {
        root.postDelayed({
            if (root.width > 0 && root.height > 0) {
                capturePreviewIfNeeded(root, target)
            }
        }, delayMs)
    }

    private fun capturePreviewIfNeeded(
        root: ViewGroup,
        target: SidebarTarget = SidebarTarget.GAME,
        force: Boolean = false
    ) {
        val captureView = SidebarBackground.captureTarget(root)
        if (captureView.width <= 0 || captureView.height <= 0) return
        if (target == SidebarTarget.GAME) {
            val mainContainer = root.parent as? View
            if (mainContainer != null && mainContainer.visibility != View.VISIBLE) return
        }
        val orientBase = if (
            root.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        ) "landscape" else "portrait"
        val orientation = if (target == SidebarTarget.VIDEO) "video_$orientBase" else orientBase
        val density = root.resources.displayMetrics.density
        val headerTag = if (target == SidebarTarget.GAME && themeEnabled && hideGameHeader) "nohdr" else "hdr"
        val matTag = if (themeEnabled) sidebarMaterial.key else SidebarMaterialStyle.DEFAULT.key
        val key = "$orientation-${captureView.width}x${captureView.height}-$density-$headerTag-$matTag"
        if (!force && previewCaptureKeys[root] == key) return

        val scale = minOf(1f, 2400f / maxOf(captureView.width, captureView.height))
        val currentBackground = captureView.background
        val defaultBackground = if (captureView === root && SidebarBackground.hasTrackedBackground(root)) {
            SidebarBackground.originalBackground(root)
        } else {
            currentBackground
        }
        val uiBitmap = renderSidebarPreview(root, captureView, ColorDrawable(Color.TRANSPARENT), scale)
        val defaultBitmap = renderSidebarPreview(root, captureView, defaultBackground, scale)
        if (uiBitmap == null && defaultBitmap == null) return
        previewCaptureKeys[root] = key

        val uiUri = previewUri(captureView, orientation, suffix = "")
        val defaultUri = previewUri(captureView, orientation, suffix = "_default")
        val resolver = root.context.contentResolver
        Thread {
            try {
                if (uiBitmap != null) {
                    resolver.openOutputStream(uiUri, "w")?.use { output ->
                        uiBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                    }
                }
                if (defaultBitmap != null) {
                    resolver.openOutputStream(defaultUri, "w")?.use { output ->
                        defaultBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "sidebar preview write failed", t)
            } finally {
                uiBitmap?.recycle()
                defaultBitmap?.recycle()
            }
        }.start()
    }

    private fun renderSidebarPreview(
        root: ViewGroup,
        captureView: ViewGroup,
        background: Drawable?,
        scale: Float
    ): Bitmap? {
        val originalCaptureBg = captureView.background
        val originalRootBg = if (captureView !== root) root.background else null
        SidebarBackground.setBackgroundVisibleForCapture(root, false)
        return try {
            val width = (captureView.width * scale).toInt().coerceAtLeast(1)
            val height = (captureView.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            captureView.background = background
            if (captureView !== root) {
                root.background = ColorDrawable(Color.TRANSPARENT)
            }
            captureView.draw(canvas)
            bitmap
        } catch (t: Throwable) {
            Log.w(TAG, "sidebar preview capture failed", t)
            null
        } finally {
            captureView.background = originalCaptureBg
            if (captureView !== root) {
                root.background = originalRootBg
            }
            SidebarBackground.setBackgroundVisibleForCapture(root, true)
        }
    }

    private fun previewUri(root: ViewGroup, orientation: String, suffix: String): Uri {
        return Uri.Builder()
            .scheme("content")
            .authority(PreviewProvider.AUTHORITY)
            .appendPath("sidebar")
            .appendPath(orientation + suffix)
            .appendQueryParameter("w", root.width.toString())
            .appendQueryParameter("h", root.height.toString())
            .appendQueryParameter("density", root.resources.displayMetrics.density.toString())
            .build()
    }

    companion object {
        const val TAG = "HGT-PerfTheme"
        const val TARGET_PACKAGE = "com.miui.securitycenter"
        const val SECURITY_ADD_PACKAGE = "com.miui.securityadd"
        const val JOYOSE_PACKAGE = "com.xiaomi.joyose"
        const val PHONE_PACKAGE = "com.android.phone"
        const val DOCK_TYPE_GAME = 1
        const val CONTENT_CLASS = "com.miui.gamebooster.windowmanager.newbox.GameToolboxMainView"
        const val TURBO_LAYOUT_CLASS = "com.miui.gamebooster.windowmanager.newbox.TurboLayout"
        const val DOCK_RECYCLER_CLASS = "com.miui.dock.base.FadingEdgeRecyclerView"
        const val VIDEO_DETAIL_CLASS = "com.miui.gamebooster.videobox.view.DetailSettingsLayout"
        const val PERFORMANCE_PANEL_CLASS =
            "com.miui.gamebooster.windowmanager.newbox.newpanel.PerformancePanelViewNew"
        val GAME_PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
    }
}
