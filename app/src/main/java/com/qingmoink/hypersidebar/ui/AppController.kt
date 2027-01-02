package com.qingmoink.hypersidebar.ui

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qingmoink.hypersidebar.BackgroundMediaType
import com.qingmoink.hypersidebar.BackgroundSyncMode
import com.qingmoink.hypersidebar.ChartMetric
import com.qingmoink.hypersidebar.DeviceFeatureProbe
import com.qingmoink.hypersidebar.ExclusiveFeature
import com.qingmoink.hypersidebar.FeatureSupportState
import com.qingmoink.hypersidebar.LogEntryLevel
import com.qingmoink.hypersidebar.LogOutputLevel
import com.qingmoink.hypersidebar.ModuleLogger
import com.qingmoink.hypersidebar.PreviewProvider
import com.qingmoink.hypersidebar.SidebarMaterialStyle
import com.qingmoink.hypersidebar.SidebarMetric
import com.qingmoink.hypersidebar.SidebarStyleMode
import com.qingmoink.hypersidebar.SidebarTarget
import com.qingmoink.hypersidebar.SlideshowOrder
import com.qingmoink.hypersidebar.ThemeEntry
import com.qingmoink.hypersidebar.ThemePrefs
import com.qingmoink.hypersidebar.VideoCropRect
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal data class UriFingerprint(
    val hash: String,
    val sizeBytes: Long
)

internal fun computeUriFingerprint(context: Context, uri: Uri): UriFingerprint? {
    return runCatching {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(32 * 1024)
            var hashed = 0
            val maxHashBytes = 512 * 1024
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                totalBytes += read
                if (hashed < maxHashBytes) {
                    val take = minOf(read, maxHashBytes - hashed)
                    digest.update(buf, 0, take)
                    hashed += take
                }
            }
        } ?: return null
        if (totalBytes <= 0L) return null
        digest.update(totalBytes.toString().toByteArray())
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        UriFingerprint(hash = hex, sizeBytes = totalBytes)
    }.getOrNull()
}

internal fun extractPickerMediaId(uri: Uri): Long {
    val segments = uri.pathSegments ?: return -1L
    if (segments.size >= 2 && segments[segments.lastIndex - 1] == "media") {
        val id = segments.last().toLongOrNull()
        if (id != null && id > 0L) return id
    }
    return -1L
}

internal data class GalleryItem(
    val id: String,
    val cropFile: File,
    val sourceFile: File,
    val preview: Bitmap?
)

internal data class VideoGalleryItem(
    val id: String,
    val videoFile: File,
    val posterFile: File,
    val cropRect: VideoCropRect,
    val poster: Bitmap?
)

internal data class BackgroundSlotState(
    val opacity: Float = ThemePrefs.DEFAULT_BACKGROUND_OPACITY,
    val hasBackground: Boolean = false,
    val gallery: List<GalleryItem> = emptyList(),
    val activeImageId: String? = null,
    val slideshowEnabled: Boolean = false,
    val slideshowOrder: SlideshowOrder = SlideshowOrder.DEFAULT,
    val videoGallery: List<VideoGalleryItem> = emptyList(),
    val activeVideoId: String? = null,
    val videoEnabled: Boolean = false,
    val hasVideo: Boolean = false,
    val videoPoster: Bitmap? = null,
    val mediaType: BackgroundMediaType = BackgroundMediaType.IMAGE,
    val videoFile: File? = null,
    val videoCrop: VideoCropRect = VideoCropRect.DEFAULT,
    val preview: Bitmap? = null,
    val useDefault: Boolean = false
)

internal data class CapturedPreviewState(
    val captured: Bitmap? = null,
    val defaultCaptured: Bitmap? = null,
    val widthDp: Float? = null,
    val heightDp: Float? = null
)

internal data class RuntimeStatus(
    val serviceConnected: Boolean,
    val frameworkName: String? = null,
    val frameworkVersion: String? = null,
    val scopeEnabled: Boolean = false,
    val targetLoaded: Boolean = false,
    val targetProcessCount: Int = 0,
    val systemScopeEnabled: Boolean = false,
    val systemLoaded: Boolean = false,
    val joyoseScopeEnabled: Boolean = false,
    val joyoseLoaded: Boolean = false,
    val phoneScopeEnabled: Boolean = false,
    val phoneLoaded: Boolean = false,
    val securityAddScopeEnabled: Boolean = false,
    val securityAddLoaded: Boolean = false,
    val error: String? = null
)

internal class AppController(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val galleryMetaPrefs by lazy {
        context.getSharedPreferences("gallery_source_meta", Context.MODE_PRIVATE)
    }
    private var registered = false
    private var prefs: SharedPreferences? = null

    var service by mutableStateOf<XposedService?>(null)
        private set

    var enabled by mutableStateOf(true)
        private set
    var visibleMetrics by mutableStateOf(SidebarMetric.DEFAULT_ENABLED)
        private set
    var detailedCoreUsage by mutableStateOf(false)
        private set
    var chartMetric by mutableStateOf(ChartMetric.DEFAULT)
        private set
    var hideGameHeader by mutableStateOf(false)
        private set
    var sidebarMaterial by mutableStateOf(SidebarMaterialStyle.DEFAULT)
        private set
    var fullDockCapsule by mutableStateOf(false)
        private set
    var landscapeTwoColDock by mutableStateOf(false)
        private set
    var logOutputLevel by mutableStateOf(LogOutputLevel.DEFAULT)
        private set
    var unlockedFeatures by mutableStateOf<Set<ExclusiveFeature>>(emptySet())
        private set
    var featureStates by mutableStateOf<Map<ExclusiveFeature, FeatureSupportState>>(emptyMap())
        private set
    var systemScopeEnabled by mutableStateOf(false)
        private set
    var systemLoaded by mutableStateOf(false)
        private set
    var joyoseScopeEnabled by mutableStateOf(false)
        private set
    var joyoseLoaded by mutableStateOf(false)
        private set
    var joyoseFpsBlockedCount by mutableStateOf(PreviewProvider.readJoyoseFpsBlockCount(context))
        private set
    var phoneScopeEnabled by mutableStateOf(false)
        private set
    var phoneLoaded by mutableStateOf(false)
        private set
    var securityAddScopeEnabled by mutableStateOf(false)
        private set
    var securityAddLoaded by mutableStateOf(false)
        private set
    val securityAddInstalled: Boolean = runCatching {
        context.packageManager.getPackageInfo(SECURITY_ADD_PACKAGE, 0)
        true
    }.getOrDefault(false)
    var backgroundEnabled by mutableStateOf(false)
        private set
    var backgroundOpacity by mutableStateOf(ThemePrefs.DEFAULT_BACKGROUND_OPACITY)
        private set
    var backgroundSyncMode by mutableStateOf(BackgroundSyncMode.DEFAULT)
        private set
    var videoResumePosition by mutableStateOf(false)
        private set
    var backgroundRevision by mutableStateOf(0)
        private set
    var sidebarStyleMode by mutableStateOf(SidebarStyleMode.DEFAULT_MODE)
        private set
    var styleVideoRealtime by mutableStateOf(true)
        private set
    var styleContrastBoost by mutableStateOf(true)
        private set
    var styleTextColor by mutableStateOf(ThemePrefs.DEFAULT_STYLE_TEXT_COLOR)
        private set
    var styleSubtextColor by mutableStateOf(ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR)
        private set
    var styleIconColor by mutableStateOf(ThemePrefs.DEFAULT_STYLE_ICON_COLOR)
        private set
    var styleAccentColor by mutableStateOf(ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR)
        private set
    var customFontEnabled by mutableStateOf(false)
        private set
    var customFontName by mutableStateOf("")
        private set
    var customFontTypeface by mutableStateOf<android.graphics.Typeface?>(null)
        private set
    var styleRevision by mutableStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    private val slots = mutableStateMapOf<BackgroundKind, BackgroundSlotState>()
    private val capturedSlots = mutableStateMapOf<BackgroundKind, CapturedPreviewState>()
    private val capturedStamps = HashMap<String, Long>()
    private val defaultStamps = HashMap<String, Long>()

    init {
        for (kind in BackgroundKind.entries) {
            slots[kind] = BackgroundSlotState()
            capturedSlots[kind] = CapturedPreviewState()
        }
        ModuleLogger.initApp(context)
        logOutputLevel = ModuleLogger.outputLevel
        refreshNativeFeatures()
        connect()
        loadLocalPreviews()
        refreshCapturedPreviews()
    }

    fun slot(kind: BackgroundKind): BackgroundSlotState = slots[kind] ?: BackgroundSlotState()

    private fun updateSlot(
        kind: BackgroundKind,
        transform: (BackgroundSlotState) -> BackgroundSlotState
    ) {
        slots[kind] = transform(slot(kind))
    }

    fun capturedFor(kind: BackgroundKind): CapturedPreviewState =
        capturedSlots[kind] ?: CapturedPreviewState()

    fun isSyncedToOther(target: SidebarTarget): Boolean = when (target) {
        SidebarTarget.GAME -> backgroundSyncMode == BackgroundSyncMode.GAME_FOLLOWS_VIDEO
        SidebarTarget.VIDEO -> backgroundSyncMode == BackgroundSyncMode.VIDEO_FOLLOWS_GAME
    }

    fun effectiveBackgroundKind(kind: BackgroundKind): BackgroundKind =
        if (isSyncedToOther(kind.target)) kind.mirrorInOtherTarget() else kind

    fun setSyncToOther(target: SidebarTarget, enabled: Boolean) {
        val next = when {
            !enabled -> if (isSyncedToOther(target)) BackgroundSyncMode.NONE else backgroundSyncMode
            target == SidebarTarget.GAME -> BackgroundSyncMode.GAME_FOLLOWS_VIDEO
            else -> BackgroundSyncMode.VIDEO_FOLLOWS_GAME
        }
        backgroundSyncMode = next
        val rev = backgroundRevision + 1
        backgroundRevision = rev
        writePrefs {
            it.putString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE, next.key)
                .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, rev)
        }
    }

    fun hasAnyCustomStyleChanges(): Boolean {
        return sidebarStyleMode != SidebarStyleMode.DEFAULT_MODE ||
            !styleVideoRealtime ||
            !styleContrastBoost ||
            styleTextColor != ThemePrefs.DEFAULT_STYLE_TEXT_COLOR ||
            styleSubtextColor != ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR ||
            styleIconColor != ThemePrefs.DEFAULT_STYLE_ICON_COLOR ||
            styleAccentColor != ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR ||
            customFontEnabled ||
            customFontName.isNotEmpty()
    }

    fun updateSidebarStyleMode(mode: SidebarStyleMode) {
        if (sidebarStyleMode == mode) return
        sidebarStyleMode = mode
        val rev = styleRevision + 1
        styleRevision = rev
        writePrefs {
            it.putString(ThemePrefs.KEY_STYLE_MODE, mode.key)
                .putInt(ThemePrefs.KEY_STYLE_REVISION, rev)
        }
    }

    fun updateStyleVideoRealtime(value: Boolean) {
        if (styleVideoRealtime == value) return
        styleVideoRealtime = value
        val rev = styleRevision + 1
        styleRevision = rev
        writePrefs {
            it.putBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, value)
                .putInt(ThemePrefs.KEY_STYLE_REVISION, rev)
        }
    }

    fun updateStyleContrastBoost(value: Boolean) {
        if (styleContrastBoost == value) return
        styleContrastBoost = value
        val rev = styleRevision + 1
        styleRevision = rev
        writePrefs {
            it.putBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, value)
                .putInt(ThemePrefs.KEY_STYLE_REVISION, rev)
        }
    }

    fun updateCustomColors(
        textColor: Int = styleTextColor,
        subtextColor: Int = styleSubtextColor,
        iconColor: Int = styleIconColor,
        accentColor: Int = styleAccentColor
    ) {
        styleTextColor = textColor
        styleSubtextColor = subtextColor
        styleIconColor = iconColor
        styleAccentColor = accentColor
        val rev = styleRevision + 1
        styleRevision = rev
        writePrefs {
            it.putInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, textColor)
                .putInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, subtextColor)
                .putInt(ThemePrefs.KEY_STYLE_ICON_COLOR, iconColor)
                .putInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, accentColor)
                .putInt(ThemePrefs.KEY_STYLE_REVISION, rev)
        }
    }

    fun updateCustomFontEnabled(value: Boolean) {
        if (value && !localCustomFontFile().exists()) {
            message = localized(
                context,
                "请先导入 .ttf 或 .otf 字体文件",
                "Please import a .ttf or .otf font file first"
            )
            return
        }
        customFontEnabled = value
        val rev = styleRevision + 1
        styleRevision = rev
        writePrefs {
            it.putBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, value)
                .putInt(ThemePrefs.KEY_STYLE_REVISION, rev)
        }
    }

    private fun localCustomFontFile(): File = File(context.filesDir, ThemePrefs.CUSTOM_FONT_LOCAL_FILE)

    private fun loadLocalCustomTypeface() {
        val f = localCustomFontFile()
        customFontTypeface = if (f.exists() && f.length() > 0L) {
            runCatching { android.graphics.Typeface.createFromFile(f) }.getOrNull()
        } else {
            null
        }
    }

    suspend fun importCustomFont(uri: Uri): Result<Unit> {
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val activeService = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                val displayName = resolveDocumentDisplayName(uri)
                    ?.takeIf { it.isNotBlank() }
                    ?: "CustomFont.ttf"
                val tmpFile = File(context.cacheDir, "tmp_import_font.ttf")
                var totalBytes = 0L
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > ThemePrefs.MAX_FONT_BYTES) {
                                error(
                                    localized(
                                        context,
                                        "字体文件不能超过 32 MB",
                                        "Font file cannot exceed 32 MB"
                                    )
                                )
                            }
                            output.write(buf, 0, read)
                        }
                    }
                } ?: error(localized(context, "无法读取字体文件", "Unable to read font file"))
                if (totalBytes < 128L) {
                    tmpFile.delete()
                    error(localized(context, "无效的字体文件", "Invalid font file"))
                }
                // Validate that Android can actually parse this font before installing it.
                val parsed = runCatching { android.graphics.Typeface.createFromFile(tmpFile) }.getOrNull()
                if (parsed == null) {
                    tmpFile.delete()
                    error(
                        localized(
                            context,
                            "不支持或已损坏的字体文件，请选择 .ttf / .otf 格式",
                            "Unsupported or corrupted font; please pick a .ttf / .otf file"
                        )
                    )
                }
                val localDest = localCustomFontFile()
                tmpFile.copyTo(localDest, overwrite = true)
                tmpFile.delete()

                val remotePfd = activeService.openRemoteFile(ThemePrefs.CUSTOM_FONT_REMOTE_FILE)
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(remotePfd).use { out ->
                    FileInputStream(localDest).use { input ->
                        input.copyTo(out, 16 * 1024)
                    }
                }

                val rev = preferences.getInt(ThemePrefs.KEY_STYLE_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, true)
                    .putString(ThemePrefs.KEY_CUSTOM_FONT_NAME, displayName)
                    .putInt(ThemePrefs.KEY_STYLE_REVISION, rev)
                    .apply()
                withContext(Dispatchers.Main) {
                    customFontName = displayName
                    customFontEnabled = true
                    customFontTypeface = parsed
                    styleRevision = rev
                    mirrorLiveConfig()
                    message = localized(
                        context,
                        "已导入字体：$displayName",
                        "Font imported: $displayName"
                    )
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                Log.w("PerfThemeApp", "import custom font failed", t)
                withContext(Dispatchers.Main) {
                    message = localized(
                        context,
                        "导入字体失败：${t.message ?: "未知错误"}",
                        "Failed to import font: ${t.message ?: "Unknown error"}"
                    )
                }
                Result.failure(t)
            }
        }
    }

    suspend fun clearCustomFont(): Result<Unit> {
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                runCatching { svc?.deleteRemoteFile(ThemePrefs.CUSTOM_FONT_REMOTE_FILE) }
                runCatching { localCustomFontFile().delete() }
                val rev = preferences.getInt(ThemePrefs.KEY_STYLE_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, false)
                    .putString(ThemePrefs.KEY_CUSTOM_FONT_NAME, "")
                    .putInt(ThemePrefs.KEY_STYLE_REVISION, rev)
                    .apply()
                withContext(Dispatchers.Main) {
                    customFontEnabled = false
                    customFontName = ""
                    customFontTypeface = null
                    styleRevision = rev
                    mirrorLiveConfig()
                    message = localized(context, "已清除自定义字体", "Custom font cleared")
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    suspend fun resetSidebarStyle(): Result<Unit> {
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                runCatching { svc?.deleteRemoteFile(ThemePrefs.CUSTOM_FONT_REMOTE_FILE) }
                runCatching { localCustomFontFile().delete() }
                val rev = preferences.getInt(ThemePrefs.KEY_STYLE_REVISION, 0) + 1
                preferences.edit()
                    .putString(ThemePrefs.KEY_STYLE_MODE, SidebarStyleMode.DEFAULT_MODE.key)
                    .putBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, true)
                    .putBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, true)
                    .putInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, ThemePrefs.DEFAULT_STYLE_TEXT_COLOR)
                    .putInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR)
                    .putInt(ThemePrefs.KEY_STYLE_ICON_COLOR, ThemePrefs.DEFAULT_STYLE_ICON_COLOR)
                    .putInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR)
                    .putBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, false)
                    .putString(ThemePrefs.KEY_CUSTOM_FONT_NAME, "")
                    .putInt(ThemePrefs.KEY_STYLE_REVISION, rev)
                    .apply()
                withContext(Dispatchers.Main) {
                    sidebarStyleMode = SidebarStyleMode.DEFAULT_MODE
                    styleVideoRealtime = true
                    styleContrastBoost = true
                    styleTextColor = ThemePrefs.DEFAULT_STYLE_TEXT_COLOR
                    styleSubtextColor = ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR
                    styleIconColor = ThemePrefs.DEFAULT_STYLE_ICON_COLOR
                    styleAccentColor = ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR
                    customFontEnabled = false
                    customFontName = ""
                    customFontTypeface = null
                    styleRevision = rev
                    mirrorLiveConfig()
                    message = localized(context, "已恢复默认文字与图标样式", "Default text & icon style restored")
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    private fun resolveDocumentDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    fun updateVideoResumePosition(enabled: Boolean) {
        if (videoResumePosition == enabled) return
        videoResumePosition = enabled
        writePrefs {
            it.putBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, enabled)
        }
    }

    fun hasAnyCustomBackgroundChanges(): Boolean {
        if (backgroundEnabled || backgroundSyncMode != BackgroundSyncMode.NONE || videoResumePosition) return true
        return BackgroundKind.entries.any { kind ->
            val s = slot(kind)
            s.hasBackground ||
                s.gallery.isNotEmpty() ||
                s.videoGallery.isNotEmpty() ||
                s.hasVideo ||
                s.slideshowEnabled ||
                abs(s.opacity - ThemePrefs.DEFAULT_BACKGROUND_OPACITY) > 0.005f
        }
    }

    fun refreshNativeFeatures() {
        val localProbe = DeviceFeatureProbe.probeAllStates(context)
        val hostProbe = PreviewProvider.readHostFeatureStates(context)
        if (hostProbe == null) {
            featureStates = localProbe
        } else {
            val merged = LinkedHashMap<ExclusiveFeature, FeatureSupportState>(localProbe)
            for ((feature, state) in hostProbe) {
                if (localProbe[feature] == FeatureSupportState.SUPERSEDED_BY_DSDA &&
                    state == FeatureSupportState.UNLOCKABLE
                ) {
                    continue
                }
                merged[feature] = state
            }
            featureStates = merged
        }
    }

    fun featureState(feature: ExclusiveFeature): FeatureSupportState =
        featureStates[feature] ?: FeatureSupportState.UNLOCKABLE

    fun isFeatureUnlocked(feature: ExclusiveFeature): Boolean =
        feature in unlockedFeatures

    fun reconnectIfNeeded() {
        if (service != null) return
        registered = false
        connect()
    }

    suspend fun refreshStatus(): RuntimeStatus {
        withContext(Dispatchers.Main) {
            if (service == null) {
                reconnectIfNeeded()
            } else {
                if (prefs == null) {
                    prefs = runCatching { service?.getRemotePreferences(ThemePrefs.GROUP) }.getOrNull()
                }
                readPreferences()
            }
            refreshNativeFeatures()
            refreshCapturedPreviews()
        }
        return inspectRuntime()
    }

    private fun connect() {
        if (registered) return
        registered = true
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                main.post {
                    this@AppController.service = service
                    try {
                        prefs = service.getRemotePreferences(ThemePrefs.GROUP)
                        readPreferences()
                        ModuleLogger.app(
                            LogEntryLevel.INFO,
                            "XposedService",
                            "Connected: ${service.frameworkName} ${service.frameworkVersion} (API ${service.apiVersion})"
                        )
                    } catch (t: Throwable) {
                        ModuleLogger.app(
                            LogEntryLevel.ERROR,
                            "XposedService",
                            "Remote preferences unavailable",
                            t
                        )
                        message = localized(
                            context,
                            "已连接 Xposed 服务，但读取模块设置失败",
                            "Connected to Xposed service, but failed to read module settings"
                        )
                    }
                }
            }

            override fun onServiceDied(service: XposedService) {
                main.post {
                    if (this@AppController.service === service) {
                        this@AppController.service = null
                        prefs = null
                        ModuleLogger.app(LogEntryLevel.WARN, "XposedService", "Xposed service disconnected")
                        message = localized(context, "Xposed 服务已断开", "Xposed service disconnected")
                    }
                }
            }
        })
    }

    private fun readPreferences() {
        val p = prefs ?: return
        enabled = p.getBoolean(ThemePrefs.KEY_ENABLED, true)
        visibleMetrics = SidebarMetric.parse(p.getString(ThemePrefs.KEY_VISIBLE_METRICS, null))
        detailedCoreUsage = p.getBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, false)
        chartMetric = ChartMetric.parse(p.getString(ThemePrefs.KEY_CHART_METRIC, null))
        hideGameHeader = p.getBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, false)
        sidebarMaterial = SidebarMaterialStyle.parse(
            p.getString(ThemePrefs.KEY_SIDEBAR_MATERIAL, null)
        )
        fullDockCapsule = p.getBoolean(ThemePrefs.KEY_FULL_DOCK_CAPSULE, false)
        landscapeTwoColDock = p.getBoolean(ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK, false)
        logOutputLevel = LogOutputLevel.parse(p.getString(ThemePrefs.KEY_LOG_LEVEL, null))
        ModuleLogger.outputLevel = logOutputLevel
        val loadedUnlocks = LinkedHashSet<ExclusiveFeature>()
        for (feature in ExclusiveFeature.entries) {
            if (p.getBoolean(feature.prefKey, false)) {
                loadedUnlocks.add(feature)
            }
        }
        unlockedFeatures = loadedUnlocks
        backgroundEnabled = p.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false)
        backgroundSyncMode = BackgroundSyncMode.parse(
            p.getString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE, null)
        )
        videoResumePosition = p.getBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, false)
        val fallbackOpacity = p.getFloat(
            ThemePrefs.KEY_BACKGROUND_OPACITY,
            ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        ).coerceIn(0f, 1f)
        backgroundOpacity = fallbackOpacity

        for (kind in BackgroundKind.entries) {
            val defaultOp = if (kind.target == SidebarTarget.GAME) {
                fallbackOpacity
            } else {
                ThemePrefs.DEFAULT_BACKGROUND_OPACITY
            }
            val op = p.getFloat(kind.opacityKey, defaultOp).coerceIn(0f, 1f)
            val mType = BackgroundMediaType.parse(p.getString(kind.typeKey, null))
            val fallbackCrop = VideoCropRect.parse(p.getString(kind.videoCropKey, null))
            val loadedVideos = loadVideoGalleryItems(kind, fallbackCrop)
            val activeVidId = galleryMetaPrefs.getString(metaActiveVideoKey(kind), null)
                ?.takeIf { id -> loadedVideos.any { it.id == id } }
                ?: loadedVideos.firstOrNull()?.id
            val activeVid = loadedVideos.firstOrNull { it.id == activeVidId }
            val hasVid = loadedVideos.isNotEmpty()
            val useDef = p.getBoolean(kind.useDefaultKey, false)
            val vidEnabled = !useDef && hasVid && p.getBoolean(
                kind.videoEnabledKey,
                mType == BackgroundMediaType.VIDEO
            )
            val loadedGallery = loadGalleryItems(
                kind = kind,
                savedIds = ThemePrefs.parseGalleryIds(p.getString(kind.galleryKey, null)),
                allowLegacyMigration = kind.target == SidebarTarget.GAME && mType == BackgroundMediaType.IMAGE
            )
            val activeImgId = p.getString(kind.activeImageKey, null)
                ?.takeIf { id -> loadedGallery.any { it.id == id } }
                ?: loadedGallery.firstOrNull()?.id
            val slideEnabled = !useDef && loadedGallery.isNotEmpty() && !vidEnabled &&
                p.getBoolean(kind.slideshowEnabledKey, false)
            val slideOrder = SlideshowOrder.parse(p.getString(kind.slideshowOrderKey, null))
            val imgPreview = loadedGallery.firstOrNull { it.id == activeImgId }?.preview
                ?: activeVid?.poster
                ?: decodePreview(File(context.filesDir, kind.localName))
            val hasBg = loadedGallery.isNotEmpty() || hasVid || p.getBoolean(kind.setKey, false)
            slots[kind] = BackgroundSlotState(
                opacity = op,
                hasBackground = hasBg,
                gallery = loadedGallery,
                activeImageId = activeImgId,
                slideshowEnabled = slideEnabled,
                slideshowOrder = slideOrder,
                videoGallery = loadedVideos,
                activeVideoId = activeVidId,
                videoEnabled = vidEnabled,
                hasVideo = hasVid,
                videoPoster = activeVid?.poster ?: loadVideoPoster(kind),
                mediaType = mType,
                videoFile = activeVid?.videoFile,
                videoCrop = activeVid?.cropRect ?: fallbackCrop,
                preview = imgPreview,
                useDefault = useDef
            )
        }
        val rev = p.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0)
        backgroundRevision = rev
        sidebarStyleMode = SidebarStyleMode.parse(p.getString(ThemePrefs.KEY_STYLE_MODE, null))
        styleVideoRealtime = p.getBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, true)
        styleContrastBoost = p.getBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, true)
        styleTextColor = p.getInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, ThemePrefs.DEFAULT_STYLE_TEXT_COLOR)
        styleSubtextColor = p.getInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR)
        styleIconColor = p.getInt(ThemePrefs.KEY_STYLE_ICON_COLOR, ThemePrefs.DEFAULT_STYLE_ICON_COLOR)
        styleAccentColor = p.getInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR)
        customFontEnabled = p.getBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, false) && localCustomFontFile().exists()
        customFontName = p.getString(ThemePrefs.KEY_CUSTOM_FONT_NAME, null).orEmpty()
        styleRevision = p.getInt(ThemePrefs.KEY_STYLE_REVISION, 0)
        loadLocalCustomTypeface()
        mirrorLiveConfig(rev)
    }

    private fun mirrorLiveConfig(backgroundRevision: Int? = null) {
        val local = context.getSharedPreferences(PreviewProvider.CONFIG_PREFS, Context.MODE_PRIVATE)
        val rev = backgroundRevision ?: local.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0)
        val editor = local.edit()
            .putBoolean(PreviewProvider.KEY_SYNCED, true)
            .putBoolean(ThemePrefs.KEY_ENABLED, enabled)
            .putString(ThemePrefs.KEY_VISIBLE_METRICS, SidebarMetric.encode(visibleMetrics))
            .putBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, detailedCoreUsage)
            .putString(ThemePrefs.KEY_CHART_METRIC, chartMetric.key)
            .putBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, hideGameHeader)
            .putString(ThemePrefs.KEY_SIDEBAR_MATERIAL, sidebarMaterial.key)
            .putBoolean(ThemePrefs.KEY_FULL_DOCK_CAPSULE, fullDockCapsule)
            .putBoolean(ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK, landscapeTwoColDock)
            .putString(ThemePrefs.KEY_LOG_LEVEL, logOutputLevel.key)
            .putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, backgroundEnabled)
            .putFloat(ThemePrefs.KEY_BACKGROUND_OPACITY, backgroundOpacity)
            .putString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE, backgroundSyncMode.key)
            .putBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, videoResumePosition)
            .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, rev)
            .putString(ThemePrefs.KEY_STYLE_MODE, sidebarStyleMode.key)
            .putBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, styleVideoRealtime)
            .putBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, styleContrastBoost)
            .putInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, styleTextColor)
            .putInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, styleSubtextColor)
            .putInt(ThemePrefs.KEY_STYLE_ICON_COLOR, styleIconColor)
            .putInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, styleAccentColor)
            .putBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, customFontEnabled)
            .putString(ThemePrefs.KEY_CUSTOM_FONT_NAME, customFontName)
            .putInt(ThemePrefs.KEY_STYLE_REVISION, styleRevision)
        for (kind in BackgroundKind.entries) {
            val s = slot(kind)
            editor.putFloat(kind.opacityKey, s.opacity)
                .putBoolean(kind.setKey, s.hasBackground)
                .putString(kind.typeKey, s.mediaType.key)
                .putString(kind.videoCropKey, s.videoCrop.encode())
                .putString(kind.galleryKey, ThemePrefs.encodeGalleryIds(s.gallery.map { it.id }))
                .putString(kind.activeImageKey, s.activeImageId.orEmpty())
                .putBoolean(kind.slideshowEnabledKey, s.slideshowEnabled)
                .putString(kind.slideshowOrderKey, s.slideshowOrder.key)
                .putBoolean(kind.videoEnabledKey, s.videoEnabled)
                .putBoolean(kind.videoSetKey, s.hasVideo)
                .putBoolean(kind.useDefaultKey, s.useDefault)
        }
        for (feature in ExclusiveFeature.entries) {
            editor.putBoolean(feature.prefKey, feature in unlockedFeatures)
        }
        editor.commit()
    }

    private fun loadLocalPreviews() {
        val local = context.getSharedPreferences(PreviewProvider.CONFIG_PREFS, Context.MODE_PRIVATE)
        hideGameHeader = local.getBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, false)
        sidebarMaterial = SidebarMaterialStyle.parse(
            local.getString(ThemePrefs.KEY_SIDEBAR_MATERIAL, null)
        )
        fullDockCapsule = local.getBoolean(ThemePrefs.KEY_FULL_DOCK_CAPSULE, false)
        landscapeTwoColDock = local.getBoolean(ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK, false)
        backgroundSyncMode = BackgroundSyncMode.parse(
            local.getString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE, null)
        )
        videoResumePosition = local.getBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, false)
        sidebarStyleMode = SidebarStyleMode.parse(local.getString(ThemePrefs.KEY_STYLE_MODE, null))
        styleVideoRealtime = local.getBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, true)
        styleContrastBoost = local.getBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, true)
        styleTextColor = local.getInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, ThemePrefs.DEFAULT_STYLE_TEXT_COLOR)
        styleSubtextColor = local.getInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR)
        styleIconColor = local.getInt(ThemePrefs.KEY_STYLE_ICON_COLOR, ThemePrefs.DEFAULT_STYLE_ICON_COLOR)
        styleAccentColor = local.getInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR)
        customFontEnabled = local.getBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, false) && localCustomFontFile().exists()
        customFontName = local.getString(ThemePrefs.KEY_CUSTOM_FONT_NAME, null).orEmpty()
        styleRevision = local.getInt(ThemePrefs.KEY_STYLE_REVISION, 0)
        loadLocalCustomTypeface()
        val fallbackOpacity = local.getFloat(
            ThemePrefs.KEY_BACKGROUND_OPACITY,
            ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        ).coerceIn(0f, 1f)
        for (kind in BackgroundKind.entries) {
            val defaultOp = if (kind.target == SidebarTarget.GAME) {
                fallbackOpacity
            } else {
                ThemePrefs.DEFAULT_BACKGROUND_OPACITY
            }
            val op = local.getFloat(kind.opacityKey, defaultOp).coerceIn(0f, 1f)
            val fallbackCrop = VideoCropRect.parse(local.getString(kind.videoCropKey, null))
            val loadedVideos = loadVideoGalleryItems(kind, fallbackCrop)
            val activeVidId = galleryMetaPrefs.getString(metaActiveVideoKey(kind), null)
                ?.takeIf { id -> loadedVideos.any { it.id == id } }
                ?: loadedVideos.firstOrNull()?.id
            val activeVid = loadedVideos.firstOrNull { it.id == activeVidId }
            val hasVid = loadedVideos.isNotEmpty()
            val useDef = local.getBoolean(kind.useDefaultKey, false)
            val vidEnabled = !useDef && hasVid && local.getBoolean(kind.videoEnabledKey, true)
            val loadedGallery = loadGalleryItems(
                kind = kind,
                savedIds = ThemePrefs.parseGalleryIds(local.getString(kind.galleryKey, null)),
                allowLegacyMigration = kind.target == SidebarTarget.GAME && !hasVid
            )
            val activeImgId = local.getString(kind.activeImageKey, null)
                ?.takeIf { id -> loadedGallery.any { it.id == id } }
                ?: loadedGallery.firstOrNull()?.id
            val slideEnabled = !useDef && loadedGallery.isNotEmpty() && !vidEnabled &&
                local.getBoolean(kind.slideshowEnabledKey, false)
            val slideOrder = SlideshowOrder.parse(local.getString(kind.slideshowOrderKey, null))
            val imgPreview = loadedGallery.firstOrNull { it.id == activeImgId }?.preview
                ?: activeVid?.poster
                ?: decodePreview(File(context.filesDir, kind.localName))
            slots[kind] = BackgroundSlotState(
                opacity = op,
                hasBackground = loadedGallery.isNotEmpty() || hasVid || imgPreview != null,
                gallery = loadedGallery,
                activeImageId = activeImgId,
                slideshowEnabled = slideEnabled,
                slideshowOrder = slideOrder,
                videoGallery = loadedVideos,
                activeVideoId = activeVidId,
                videoEnabled = vidEnabled,
                hasVideo = hasVid,
                videoPoster = activeVid?.poster ?: loadVideoPoster(kind),
                mediaType = if (vidEnabled) BackgroundMediaType.VIDEO else BackgroundMediaType.IMAGE,
                videoFile = activeVid?.videoFile,
                videoCrop = activeVid?.cropRect ?: fallbackCrop,
                preview = imgPreview,
                useDefault = useDef
            )
        }
    }

    private fun galleryDir(kind: BackgroundKind): File =
        File(context.filesDir, kind.galleryDirName).apply { mkdirs() }

    private fun galleryCropFile(kind: BackgroundKind, id: String): File =
        File(galleryDir(kind), "crop_$id.jpg")

    private fun gallerySourceFile(kind: BackgroundKind, id: String): File =
        File(galleryDir(kind), "src_$id.jpg")

    private fun videoGalleryDir(kind: BackgroundKind): File =
        File(context.filesDir, kind.videoGalleryDirName).apply { mkdirs() }

    private fun videoGalleryFile(kind: BackgroundKind, id: String): File =
        File(videoGalleryDir(kind), "vid_$id.mp4")

    private fun videoGalleryPosterFile(kind: BackgroundKind, id: String): File =
        File(videoGalleryDir(kind), "poster_$id.jpg")

    private fun metaVideoIdsKey(kind: BackgroundKind): String = "vids_${kind.name}"
    private fun metaActiveVideoKey(kind: BackgroundKind): String = "vactive_${kind.name}"
    private fun metaVideoCropKey(kind: BackgroundKind, id: String): String = "vcrop_${kind.name}_$id"

    private fun saveVideoGalleryMeta(
        kind: BackgroundKind,
        ids: List<String>,
        activeId: String?
    ) {
        galleryMetaPrefs.edit()
            .putString(metaVideoIdsKey(kind), ThemePrefs.encodeGalleryIds(ids))
            .putString(metaActiveVideoKey(kind), activeId.orEmpty())
            .apply()
    }

    private fun clearVideoGalleryMeta(kind: BackgroundKind) {
        val prefixCrop = "vcrop_${kind.name}_"
        val editor = galleryMetaPrefs.edit()
            .remove(metaVideoIdsKey(kind))
            .remove(metaActiveVideoKey(kind))
        for (key in galleryMetaPrefs.all.keys) {
            if (key.startsWith(prefixCrop)) editor.remove(key)
        }
        editor.apply()
    }

    private fun loadVideoGalleryItems(
        kind: BackgroundKind,
        fallbackCrop: VideoCropRect
    ): List<VideoGalleryItem> {
        val savedIds = ThemePrefs.parseGalleryIds(
            galleryMetaPrefs.getString(metaVideoIdsKey(kind), null)
        )
        val ids = LinkedHashSet<String>()
        for (id in savedIds) {
            if (videoGalleryFile(kind, id).isFile) {
                ids.add(id)
            }
        }
        if (ids.isEmpty()) {
            val legacyVideo = File(context.filesDir, kind.localVideoName)
            if (legacyVideo.isFile) {
                val legacyId = "vlegacy"
                val dstVid = videoGalleryFile(kind, legacyId)
                val dstPoster = videoGalleryPosterFile(kind, legacyId)
                runCatching {
                    if (!dstVid.isFile) legacyVideo.copyTo(dstVid, overwrite = true)
                    val legacyPoster = File(context.filesDir, kind.localVideoPosterName)
                        .takeIf { it.isFile }
                        ?: File(context.filesDir, kind.localName).takeIf { it.isFile }
                    if (legacyPoster != null && !dstPoster.isFile) {
                        legacyPoster.copyTo(dstPoster, overwrite = true)
                    }
                }
                if (dstVid.isFile) {
                    ids.add(legacyId)
                    galleryMetaPrefs.edit()
                        .putString(metaVideoIdsKey(kind), legacyId)
                        .putString(metaActiveVideoKey(kind), legacyId)
                        .putString(metaVideoCropKey(kind, legacyId), fallbackCrop.encode())
                        .apply()
                }
            }
        }
        return ids.take(ThemePrefs.MAX_GALLERY_VIDEOS).map { id ->
            val vidFile = videoGalleryFile(kind, id)
            val posterFile = videoGalleryPosterFile(kind, id)
            val crop = VideoCropRect.parse(
                galleryMetaPrefs.getString(metaVideoCropKey(kind, id), null)
            )
            VideoGalleryItem(
                id = id,
                videoFile = vidFile,
                posterFile = posterFile,
                cropRect = crop,
                poster = decodePreview(posterFile, maxDimension = 540)
            )
        }
    }

    private fun loadVideoPoster(kind: BackgroundKind): Bitmap? {
        val dedicated = File(context.filesDir, kind.localVideoPosterName)
        if (dedicated.isFile) return decodePreview(dedicated)
        val legacy = File(context.filesDir, kind.localName)
        if (legacy.isFile && File(context.filesDir, kind.localVideoName).isFile) {
            runCatching { legacy.copyTo(dedicated, overwrite = true) }
            return decodePreview(dedicated.takeIf { it.isFile } ?: legacy)
        }
        return null
    }

    private fun loadGalleryItems(
        kind: BackgroundKind,
        savedIds: List<String>,
        allowLegacyMigration: Boolean
    ): List<GalleryItem> {
        val dir = galleryDir(kind)
        val ids = LinkedHashSet<String>()
        for (id in savedIds) {
            if (galleryCropFile(kind, id).isFile) {
                ids.add(id)
            }
        }
        if (ids.isEmpty() && allowLegacyMigration) {
            val legacy = File(context.filesDir, kind.localName)
            if (legacy.isFile) {
                val legacyId = "legacy"
                val cropDst = File(dir, "crop_$legacyId.jpg")
                val srcDst = File(dir, "src_$legacyId.jpg")
                runCatching {
                    if (!cropDst.isFile) legacy.copyTo(cropDst, overwrite = true)
                    if (!srcDst.isFile) legacy.copyTo(srcDst, overwrite = true)
                }
                if (cropDst.isFile) {
                    ids.add(legacyId)
                    service?.let { svc ->
                        runCatching {
                            android.os.ParcelFileDescriptor.AutoCloseOutputStream(
                                svc.openRemoteFile(kind.remoteGalleryFile(legacyId))
                            ).use { it.write(cropDst.readBytes()) }
                        }
                    }
                }
            }
        }
        return ids.take(ThemePrefs.MAX_GALLERY_IMAGES).map { id ->
            val crop = galleryCropFile(kind, id)
            val src = gallerySourceFile(kind, id).let { if (it.isFile) it else crop }
            GalleryItem(
                id = id,
                cropFile = crop,
                sourceFile = src,
                preview = decodePreview(crop, maxDimension = 540)
            )
        }
    }

    fun galleryFor(kind: BackgroundKind): List<GalleryItem> = slot(kind).gallery
    fun activeImageIdFor(kind: BackgroundKind): String? = slot(kind).activeImageId
    fun activeGalleryItemFor(kind: BackgroundKind): GalleryItem? {
        val s = slot(kind)
        return s.gallery.firstOrNull { it.id == s.activeImageId } ?: s.gallery.firstOrNull()
    }
    fun slideshowEnabledFor(kind: BackgroundKind): Boolean = slot(kind).slideshowEnabled
    fun slideshowOrderFor(kind: BackgroundKind): SlideshowOrder = slot(kind).slideshowOrder
    fun videoGalleryFor(kind: BackgroundKind): List<VideoGalleryItem> = slot(kind).videoGallery
    fun activeVideoIdFor(kind: BackgroundKind): String? = slot(kind).activeVideoId
    fun activeVideoItemFor(kind: BackgroundKind): VideoGalleryItem? {
        val s = slot(kind)
        return s.videoGallery.firstOrNull { it.id == s.activeVideoId } ?: s.videoGallery.firstOrNull()
    }
    fun useDefaultFor(kind: BackgroundKind): Boolean = slot(kind).useDefault
    fun videoEnabledFor(kind: BackgroundKind): Boolean = slot(kind).videoEnabled
    fun hasVideoFor(kind: BackgroundKind): Boolean = slot(kind).hasVideo
    fun videoPosterFor(kind: BackgroundKind): Bitmap? = slot(kind).videoPoster
    fun videoFileFor(kind: BackgroundKind): File? = slot(kind).videoFile
    fun videoCropFor(kind: BackgroundKind): VideoCropRect = slot(kind).videoCrop
    fun opacityFor(kind: BackgroundKind): Float = slot(kind).opacity

    fun refreshCapturedPreviews() {
        for (kind in BackgroundKind.entries) {
            refreshCapturedPreview(kind)
            refreshCapturedDefaultPreview(kind)
        }
    }

    private fun refreshCapturedPreview(kind: BackgroundKind) {
        val key = kind.previewFileKind
        val file = PreviewProvider.previewFile(context, key)
        if (!file.isFile) {
            capturedSlots[kind] = capturedFor(kind).copy(captured = null)
            capturedStamps[key] = -1L
            return
        }
        val stamp = file.lastModified()
        if (stamp == capturedStamps[key]) return
        val bitmap = decodePreview(file, maxDimension = 1600)
        if (bitmap == null) {
            capturedStamps[key] = -1L
            return
        }
        val meta = context.getSharedPreferences(PreviewProvider.PREFS, Context.MODE_PRIVATE)
        val width = meta.getInt("width_$key", 0)
        val height = meta.getInt("height_$key", 0)
        val density = meta.getFloat("density_$key", 0f)
        val widthDp = if (width > 0 && density > 0f) width / density else null
        val heightDp = if (height > 0 && density > 0f) height / density else null
        capturedSlots[kind] = capturedFor(kind).copy(
            captured = bitmap,
            widthDp = widthDp,
            heightDp = heightDp
        )
        capturedStamps[key] = stamp
    }

    private fun refreshCapturedDefaultPreview(kind: BackgroundKind) {
        val key = kind.previewFileKind
        val file = PreviewProvider.previewFile(context, "${key}_default")
        if (!file.isFile) {
            capturedSlots[kind] = capturedFor(kind).copy(defaultCaptured = null)
            defaultStamps[key] = -1L
            return
        }
        val stamp = file.lastModified()
        if (stamp == defaultStamps[key]) return
        val bitmap = decodePreview(file, maxDimension = 1600)
        if (bitmap == null) {
            defaultStamps[key] = -1L
            return
        }
        val meta = context.getSharedPreferences(PreviewProvider.PREFS, Context.MODE_PRIVATE)
        val width = meta.getInt("width_$key", 0)
        val height = meta.getInt("height_$key", 0)
        val density = meta.getFloat("density_$key", 0f)
        val widthDp = if (width > 0 && density > 0f) width / density else null
        val heightDp = if (height > 0 && density > 0f) height / density else null
        val cur = capturedFor(kind)
        capturedSlots[kind] = cur.copy(
            defaultCaptured = bitmap,
            widthDp = cur.widthDp ?: widthDp,
            heightDp = cur.heightDp ?: heightDp
        )
        defaultStamps[key] = stamp
    }

    fun capturedAspectFor(kind: BackgroundKind): Float? {
        val cap = capturedFor(kind)
        val w = cap.widthDp
        val h = cap.heightDp
        if (w != null && h != null && w > 0f && h > 0f) return w / h
        return (cap.captured ?: cap.defaultCaptured)
            ?.takeIf { it.width > 0 && it.height > 0 }
            ?.let { it.width.toFloat() / it.height }
    }

    fun capturedSizeLabel(kind: BackgroundKind): String? {
        val cap = capturedFor(kind)
        val w = cap.widthDp ?: return null
        val h = cap.heightDp ?: return null
        if (w <= 0f || h <= 0f) return null
        return "${w.roundToInt()} × ${h.roundToInt()}dp"
    }

    private fun decodePreview(file: File, maxDimension: Int = 720): Bitmap? {
        if (!file.isFile) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
                sample *= 2
            }
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (t: Throwable) {
            Log.w("PerfThemeApp", "preview decode failed", t)
            null
        }
    }

    fun updateEnabled(value: Boolean) {
        enabled = value
        writePrefs { it.putBoolean(ThemePrefs.KEY_ENABLED, value) }
    }

    fun updateMetricEnabled(metric: SidebarMetric, checked: Boolean) {
        val next = LinkedHashSet(visibleMetrics)
        if (checked) next.add(metric) else next.remove(metric)
        visibleMetrics = next
        writePrefs { it.putString(ThemePrefs.KEY_VISIBLE_METRICS, SidebarMetric.encode(next)) }
    }

    fun updateDetailedCoreUsage(value: Boolean) {
        detailedCoreUsage = value
        writePrefs { it.putBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, value) }
    }

    fun updateChartMetric(value: ChartMetric) {
        chartMetric = value
        writePrefs { it.putString(ThemePrefs.KEY_CHART_METRIC, value.key) }
    }

    fun updateHideGameHeader(value: Boolean) {
        if (hideGameHeader == value) return
        hideGameHeader = value
        writePrefs { it.putBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, value) }
    }

    fun updateSidebarMaterial(value: SidebarMaterialStyle) {
        if (sidebarMaterial == value) return
        sidebarMaterial = value
        writePrefs { it.putString(ThemePrefs.KEY_SIDEBAR_MATERIAL, value.key) }
    }

    fun updateFullDockCapsule(value: Boolean) {
        if (fullDockCapsule == value) return
        fullDockCapsule = value
        writePrefs { it.putBoolean(ThemePrefs.KEY_FULL_DOCK_CAPSULE, value) }
    }

    fun updateLandscapeTwoColDock(value: Boolean) {
        if (landscapeTwoColDock == value) return
        landscapeTwoColDock = value
        writePrefs { it.putBoolean(ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK, value) }
    }

    fun updateFeatureUnlock(feature: ExclusiveFeature, value: Boolean) {
        if (featureState(feature) != FeatureSupportState.UNLOCKABLE) return
        val next = LinkedHashSet(unlockedFeatures)
        if (value) next.add(feature) else next.remove(feature)
        unlockedFeatures = next
        writePrefs { it.putBoolean(feature.prefKey, value) }
    }

    fun resetFeatureUnlockSettings() {
        unlockedFeatures = emptySet()
        writePrefs { editor ->
            for (feature in ExclusiveFeature.entries) {
                editor.putBoolean(feature.prefKey, false)
            }
            editor
        }
        message = localized(
            context,
            "已恢复默认限定功能解锁设置",
            "Exclusive feature unlock settings reset"
        )
    }

    fun resetAudioFeatureUnlockSettings() {
        val next = LinkedHashSet(unlockedFeatures)
        next.removeAll(ExclusiveFeature.AUDIO_FEATURES.toSet())
        unlockedFeatures = next
        writePrefs { editor ->
            for (feature in ExclusiveFeature.AUDIO_FEATURES) {
                editor.putBoolean(feature.prefKey, false)
            }
            editor
        }
        message = localized(
            context,
            "已恢复默认音效增强解锁设置",
            "Audio enhancement unlock settings reset"
        )
    }

    fun updateLogOutputLevel(value: LogOutputLevel) {
        logOutputLevel = value
        ModuleLogger.outputLevel = value
        val local = context.getSharedPreferences(PreviewProvider.CONFIG_PREFS, Context.MODE_PRIVATE)
        local.edit().putString(ThemePrefs.KEY_LOG_LEVEL, value.key).apply()
        if (prefs != null) {
            writePrefs { it.putString(ThemePrefs.KEY_LOG_LEVEL, value.key) }
        }
        ModuleLogger.app(LogEntryLevel.INFO, "LogConfig", "Log output level set to ${value.key}")
    }

    fun resetMetricSettings() {
        visibleMetrics = SidebarMetric.DEFAULT_ENABLED
        detailedCoreUsage = false
        writePrefs {
            it.putString(
                ThemePrefs.KEY_VISIBLE_METRICS,
                SidebarMetric.encode(SidebarMetric.DEFAULT_ENABLED)
            )
            it.putBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, false)
        }
    }

    fun updateBackgroundEnabled(value: Boolean) {
        backgroundEnabled = value
        writePrefs { it.putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, value) }
    }

    fun updateBackgroundOpacity(kind: BackgroundKind, value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        updateSlot(kind) { it.copy(opacity = clamped) }
        if (kind.target == SidebarTarget.GAME) {
            backgroundOpacity = clamped
        }
        writePrefs { editor ->
            editor.putFloat(kind.opacityKey, clamped)
            if (kind.target == SidebarTarget.GAME) {
                editor.putFloat(ThemePrefs.KEY_BACKGROUND_OPACITY, clamped)
            }
            editor
        }
    }

    suspend fun hasRoot(): Boolean = withContext(Dispatchers.IO) {
        val (ok, output) = runRoot("id", timeoutSeconds = 10L)
        ok && output.contains("uid=0")
    }

    suspend fun restartScopeWithRoot(
        packages: Collection<String> = listOf(ThemeEntry.TARGET_PACKAGE, ThemeEntry.JOYOSE_PACKAGE)
    ): Boolean = withContext(Dispatchers.IO) {
        val allowed = setOf(
            ThemeEntry.TARGET_PACKAGE,
            ThemeEntry.SECURITY_ADD_PACKAGE,
            ThemeEntry.JOYOSE_PACKAGE,
            ThemeEntry.PHONE_PACKAGE
        )
        val targets = packages.filter { it in allowed }.distinct()
        if (targets.isEmpty()) return@withContext true
        val cmd = targets.joinToString("; ") { pkg ->
            if (pkg == ThemeEntry.PHONE_PACKAGE) {
                "(killall com.android.phone || pkill -x com.android.phone)"
            } else {
                "am force-stop $pkg"
            }
        }
        val (ok, output) = runRoot(
            command = cmd,
            timeoutSeconds = 20L
        )
        val namesZh = targets.joinToString("、") {
            when (it) {
                ThemeEntry.SECURITY_ADD_PACKAGE -> "系统服务组件"
                ThemeEntry.JOYOSE_PACKAGE -> "Joyose"
                ThemeEntry.PHONE_PACKAGE -> "电话服务"
                else -> "手机管家"
            }
        }
        val namesEn = targets.joinToString(" & ") {
            when (it) {
                ThemeEntry.SECURITY_ADD_PACKAGE -> "System Service Plugin"
                ThemeEntry.JOYOSE_PACKAGE -> "Joyose"
                ThemeEntry.PHONE_PACKAGE -> "Phone Services"
                else -> "Security Center"
            }
        }
        val result = if (ok) {
            ModuleLogger.app(
                LogEntryLevel.INFO,
                "RootTool",
                "Restarted ${targets.joinToString(", ")}"
            )
            localized(context, "已重启$namesZh", "$namesEn restarted")
        } else {
            ModuleLogger.app(
                LogEntryLevel.ERROR,
                "RootTool",
                "Failed to restart ${targets.joinToString(", ")}: ${output.trim()}"
            )
            localized(
                context,
                "重启失败：${output.trim().ifBlank { "未知错误" }}",
                "Restart failed: ${output.trim().ifBlank { "Unknown error" }}"
            )
        }
        withContext(Dispatchers.Main) { message = result }
        ok
    }

    private fun runRoot(
        command: String,
        timeoutSeconds: Long
    ): Pair<Boolean, String> {
        return try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                false to localized(
                    context,
                    "root 授权或命令执行超时",
                    "Root authorization or command timed out"
                )
            } else {
                val output = process.inputStream.bufferedReader().use { it.readText() }
                (process.exitValue() == 0) to output
            }
        } catch (t: Throwable) {
            Log.w("PerfThemeApp", "root command failed: $command", t)
            false to (t.message ?: "")
        }
    }

    private fun writePrefs(block: (SharedPreferences.Editor) -> SharedPreferences.Editor): Boolean {
        val p = prefs
        if (p == null) {
            message = localized(
                context,
                "Xposed 服务未连接，无法保存设置",
                "Xposed service is not connected; settings cannot be saved"
            )
            return false
        }
        try {
            block(p.edit()).apply()
            mirrorLiveConfig()
            return true
        } catch (t: Throwable) {
            Log.w("PerfThemeApp", "write remote preferences failed", t)
            message = localized(
                context,
                "保存设置失败：${t.message ?: "未知错误"}",
                "Failed to save settings: ${t.message ?: "Unknown error"}"
            )
            return false
        }
    }

    fun selectActiveGalleryImage(kind: BackgroundKind, id: String) {
        val list = galleryFor(kind)
        val item = list.firstOrNull { it.id == id } ?: return
        val rev = backgroundRevision + 1
        updateSlot(kind) {
            it.copy(
                activeImageId = id,
                preview = item.preview,
                useDefault = false
            )
        }
        backgroundRevision = rev
        writePrefs {
            it.putString(kind.activeImageKey, id)
                .putBoolean(kind.useDefaultKey, false)
                .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, rev)
        }
    }

    fun setSlideshowEnabled(
        kind: BackgroundKind,
        enabled: Boolean,
        disableVideoIfNeeded: Boolean = false
    ) {
        val rev = backgroundRevision + 1
        val turnOffVideo = enabled && disableVideoIfNeeded
        updateSlot(kind) { cur ->
            cur.copy(
                slideshowEnabled = enabled,
                useDefault = if (enabled) false else cur.useDefault,
                videoEnabled = if (turnOffVideo) false else cur.videoEnabled,
                mediaType = if (turnOffVideo) BackgroundMediaType.IMAGE else cur.mediaType
            )
        }
        backgroundRevision = rev
        writePrefs { editor ->
            editor.putBoolean(kind.slideshowEnabledKey, enabled)
                .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, rev)
            if (enabled) editor.putBoolean(kind.useDefaultKey, false)
            if (turnOffVideo) {
                editor.putBoolean(kind.videoEnabledKey, false)
                    .putString(kind.typeKey, BackgroundMediaType.IMAGE.key)
            }
            editor
        }
    }

    fun setSlideshowOrder(kind: BackgroundKind, order: SlideshowOrder) {
        val rev = backgroundRevision + 1
        updateSlot(kind) { it.copy(slideshowOrder = order) }
        backgroundRevision = rev
        writePrefs {
            it.putString(kind.slideshowOrderKey, order.key)
                .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, rev)
        }
    }

    fun setVideoEnabled(
        kind: BackgroundKind,
        enabled: Boolean,
        disableSlideshowIfNeeded: Boolean = false
    ) {
        val rev = backgroundRevision + 1
        val turnOffSlideshow = enabled && disableSlideshowIfNeeded
        val nextVideoEnabled = enabled && hasVideoFor(kind)
        updateSlot(kind) { cur ->
            cur.copy(
                videoEnabled = nextVideoEnabled,
                useDefault = if (nextVideoEnabled) false else cur.useDefault,
                mediaType = if (nextVideoEnabled) BackgroundMediaType.VIDEO else BackgroundMediaType.IMAGE,
                slideshowEnabled = if (turnOffSlideshow) false else cur.slideshowEnabled
            )
        }
        backgroundRevision = rev
        writePrefs { editor ->
            editor.putBoolean(kind.videoEnabledKey, nextVideoEnabled)
                .putString(
                    kind.typeKey,
                    if (nextVideoEnabled) BackgroundMediaType.VIDEO.key else BackgroundMediaType.IMAGE.key
                )
                .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, rev)
            if (nextVideoEnabled) editor.putBoolean(kind.useDefaultKey, false)
            if (turnOffSlideshow) editor.putBoolean(kind.slideshowEnabledKey, false)
            editor
        }
    }

    fun importedMediaIdsFor(kind: BackgroundKind): Set<Long> {
        val result = HashSet<Long>()
        for (item in galleryFor(kind)) {
            val mid = galleryMetaPrefs.getLong(metaMediaIdKey(kind, item.id), -1L)
            if (mid > 0L) result.add(mid)
        }
        return result
    }

    fun importedHashesFor(kind: BackgroundKind): Set<String> {
        val result = HashSet<String>()
        for (item in galleryFor(kind)) {
            val hash = galleryMetaPrefs.getString(metaHashKey(kind, item.id), null)
            if (!hash.isNullOrBlank()) result.add(hash)
        }
        return result
    }

    fun importedSizesFor(kind: BackgroundKind): Set<Long> {
        val result = HashSet<Long>()
        for (item in galleryFor(kind)) {
            val size = galleryMetaPrefs.getLong(metaSizeKey(kind, item.id), -1L)
            if (size > 0L) result.add(size)
        }
        return result
    }

    fun computeUriFingerprint(uri: Uri): UriFingerprint? =
        computeUriFingerprint(context, uri)

    private fun metaMediaIdKey(kind: BackgroundKind, id: String): String =
        "mid_${kind.name}_$id"

    private fun metaHashKey(kind: BackgroundKind, id: String): String =
        "hash_${kind.name}_$id"

    private fun metaSizeKey(kind: BackgroundKind, id: String): String =
        "size_${kind.name}_$id"

    private fun saveGallerySourceMeta(
        kind: BackgroundKind,
        id: String,
        mediaId: Long,
        hash: String?,
        sizeBytes: Long = -1L
    ) {
        val editor = galleryMetaPrefs.edit()
        if (mediaId > 0L) editor.putLong(metaMediaIdKey(kind, id), mediaId)
        if (!hash.isNullOrBlank()) editor.putString(metaHashKey(kind, id), hash)
        if (sizeBytes > 0L) editor.putLong(metaSizeKey(kind, id), sizeBytes)
        editor.apply()
    }

    private fun removeGallerySourceMeta(kind: BackgroundKind, id: String) {
        galleryMetaPrefs.edit()
            .remove(metaMediaIdKey(kind, id))
            .remove(metaHashKey(kind, id))
            .remove(metaSizeKey(kind, id))
            .apply()
    }

    private fun clearGallerySourceMeta(kind: BackgroundKind) {
        val prefixMid = "mid_${kind.name}_"
        val prefixHash = "hash_${kind.name}_"
        val prefixSize = "size_${kind.name}_"
        val editor = galleryMetaPrefs.edit()
        for (key in galleryMetaPrefs.all.keys) {
            if (key.startsWith(prefixMid) ||
                key.startsWith(prefixHash) ||
                key.startsWith(prefixSize)
            ) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    suspend fun importCropped(
        kind: BackgroundKind,
        cachePath: String,
        sourcePath: String? = null,
        replaceId: String? = null,
        sourceMediaId: Long = -1L,
        sourceHash: String? = null,
        sourceSizeBytes: Long = -1L
    ): Result<Unit> {
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            val cropCache = File(cachePath)
            val srcCache = sourcePath?.let { File(it) }
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                if (!cropCache.isFile) error(
                    localized(context, "裁切结果文件不存在", "Cropped file does not exist")
                )
                val current = galleryFor(kind)
                if (replaceId == null) {
                    val existingMediaIds = importedMediaIdsFor(kind)
                    val existingHashes = importedHashesFor(kind)
                    val isDuplicate = (sourceMediaId > 0L && sourceMediaId in existingMediaIds) ||
                        (!sourceHash.isNullOrBlank() && sourceHash in existingHashes)
                    if (isDuplicate) {
                        runCatching { cropCache.delete() }
                        runCatching { srcCache?.delete() }
                        withContext(Dispatchers.Main) {
                            message = localized(
                                context,
                                "该图片已添加，无需重复选择",
                                "This image has already been added"
                            )
                        }
                        return@withContext Result.success(Unit)
                    }
                    if (current.size >= ThemePrefs.MAX_GALLERY_IMAGES) {
                        error(
                            localized(
                                context,
                                "最多上传 ${ThemePrefs.MAX_GALLERY_IMAGES} 张图片",
                                "Maximum ${ThemePrefs.MAX_GALLERY_IMAGES} images reached"
                            )
                        )
                    }
                }
                val id = replaceId ?: "i${System.currentTimeMillis()}_${current.size}"
                val dstCrop = galleryCropFile(kind, id)
                val dstSrc = gallerySourceFile(kind, id)
                cropCache.copyTo(dstCrop, overwrite = true)
                if (replaceId == null) {
                    if (srcCache != null && srcCache.isFile) {
                        srcCache.copyTo(dstSrc, overwrite = true)
                    } else {
                        cropCache.copyTo(dstSrc, overwrite = true)
                    }
                    saveGallerySourceMeta(kind, id, sourceMediaId, sourceHash, sourceSizeBytes)
                } else if (!dstSrc.isFile) {
                    cropCache.copyTo(dstSrc, overwrite = true)
                }
                runCatching { cropCache.delete() }
                runCatching { srcCache?.delete() }

                val bytes = dstCrop.readBytes()
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(
                    service.openRemoteFile(kind.remoteGalleryFile(id))
                ).use { it.write(bytes) }
                if (replaceId == null || replaceId == activeImageIdFor(kind) || current.isEmpty()) {
                    val legacyLocal = File(context.filesDir, kind.localName)
                    runCatching { dstCrop.copyTo(legacyLocal, overwrite = true) }
                    runCatching {
                        android.os.ParcelFileDescriptor.AutoCloseOutputStream(
                            service.openRemoteFile(kind.remoteName)
                        ).use { it.write(bytes) }
                    }
                }

                val preview = decodePreview(dstCrop, maxDimension = 540)
                val newItem = GalleryItem(
                    id = id,
                    cropFile = dstCrop,
                    sourceFile = dstSrc,
                    preview = preview
                )
                val updatedList = if (replaceId != null) {
                    current.map { if (it.id == replaceId) newItem else it }
                } else {
                    (current + newItem).take(ThemePrefs.MAX_GALLERY_IMAGES)
                }
                val nextActiveId = id
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, true)
                    .putBoolean(kind.setKey, true)
                    .putBoolean(kind.useDefaultKey, false)
                    .putString(kind.galleryKey, ThemePrefs.encodeGalleryIds(updatedList.map { it.id }))
                    .putString(kind.activeImageKey, nextActiveId)
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    updateSlot(kind) { cur ->
                        cur.copy(
                            gallery = updatedList,
                            activeImageId = nextActiveId,
                            preview = preview,
                            useDefault = false,
                            hasBackground = true
                        )
                    }
                    backgroundEnabled = true
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = if (replaceId != null) {
                        localized(
                            context,
                            "${kind.label(false)}图片已重新裁剪保存",
                            "${kind.label(true)} image re-cropped"
                        )
                    } else {
                        localized(
                            context,
                            "${kind.label(false)}图片已上传（${updatedList.size}/${ThemePrefs.MAX_GALLERY_IMAGES}）",
                            "${kind.label(true)} image uploaded (${updatedList.size}/${ThemePrefs.MAX_GALLERY_IMAGES})"
                        )
                    }
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                runCatching { cropCache.delete() }
                runCatching { srcCache?.delete() }
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Import image background failed", t)
                withContext(Dispatchers.Main) {
                    message = localized(
                        context,
                        "图片保存失败：${t.message ?: "未知错误"}",
                        "Failed to save image: ${t.message ?: "Unknown error"}"
                    )
                }
                Result.failure(t)
            }
        }
    }

    suspend fun importGalleryImages(
        kind: BackgroundKind,
        uris: List<Uri>,
        mediaIds: List<Long> = emptyList()
    ): Result<Int> {
        val svc = service
        val p = prefs
        val current = galleryFor(kind)
        val remaining = (ThemePrefs.MAX_GALLERY_IMAGES - current.size).coerceAtLeast(0)
        if (remaining <= 0) {
            withContext(Dispatchers.Main) {
                message = localized(
                    context,
                    "最多上传 ${ThemePrefs.MAX_GALLERY_IMAGES} 张图片",
                    "Maximum ${ThemePrefs.MAX_GALLERY_IMAGES} images reached"
                )
            }
            return Result.success(0)
        }
        withContext(Dispatchers.Main) {
            busy = true
            message = localized(
                context,
                "正在导入${kind.label(false)}图片…",
                "Importing ${kind.label(true).lowercase()} images..."
            )
        }
        return withContext(Dispatchers.IO) {
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                val aspect = capturedAspectFor(kind) ?: kind.fallbackAspectRatio
                val outSize = cropSizeFor(aspect)
                val knownMediaIds = HashSet(importedMediaIdsFor(kind))
                val knownHashes = HashSet(importedHashesFor(kind))
                val addedItems = ArrayList<GalleryItem>(minOf(uris.size, remaining))
                var skippedDuplicates = 0
                val baseTs = System.currentTimeMillis()
                uris.forEachIndexed { idx, uri ->
                    if (addedItems.size >= remaining) return@forEachIndexed
                    val rawMediaId = mediaIds.getOrNull(idx) ?: -1L
                    val mediaId = if (rawMediaId > 0L) rawMediaId else extractPickerMediaId(uri)
                    if (mediaId > 0L && mediaId in knownMediaIds) {
                        skippedDuplicates++
                        return@forEachIndexed
                    }
                    val fp = computeUriFingerprint(uri)
                    val hash = fp?.hash
                    val sizeBytes = fp?.sizeBytes ?: -1L
                    if (!hash.isNullOrBlank() && hash in knownHashes) {
                        skippedDuplicates++
                        return@forEachIndexed
                    }
                    runCatching {
                        val source = ImageDecoder.createSource(context.contentResolver, uri)
                        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            val longest = maxOf(info.size.width, info.size.height)
                            var sample = 1
                            while (longest / sample > 2048) sample *= 2
                            if (sample > 1) decoder.setTargetSampleSize(sample)
                        }
                        val id = "i${baseTs}_$idx"
                        val dstSrc = gallerySourceFile(kind, id)
                        val dstCrop = galleryCropFile(kind, id)
                        FileOutputStream(dstSrc).use { out ->
                            decoded.compress(Bitmap.CompressFormat.JPEG, 92, out)
                        }
                        val cropped = centerCropBitmap(decoded, outSize.width, outSize.height)
                        FileOutputStream(dstCrop).use { out ->
                            cropped.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        }
                        if (cropped !== decoded) cropped.recycle()
                        decoded.recycle()

                        val bytes = dstCrop.readBytes()
                        android.os.ParcelFileDescriptor.AutoCloseOutputStream(
                            service.openRemoteFile(kind.remoteGalleryFile(id))
                        ).use { it.write(bytes) }

                        saveGallerySourceMeta(kind, id, mediaId, hash, sizeBytes)
                        if (mediaId > 0L) knownMediaIds.add(mediaId)
                        if (!hash.isNullOrBlank()) knownHashes.add(hash)

                        addedItems.add(
                            GalleryItem(
                                id = id,
                                cropFile = dstCrop,
                                sourceFile = dstSrc,
                                preview = decodePreview(dstCrop, maxDimension = 540)
                            )
                        )
                    }.onFailure { t ->
                        Log.w("PerfThemeApp", "skipping failed gallery image $uri", t)
                    }
                }
                if (addedItems.isEmpty()) {
                    if (skippedDuplicates > 0) {
                        withContext(Dispatchers.Main) {
                            message = localized(
                                context,
                                "所选图片均已添加，未重复导入",
                                "All selected images were already added"
                            )
                        }
                        return@withContext Result.success(0)
                    }
                    error(localized(context, "未能读取所选图片", "Could not decode selected images"))
                }
                val updatedList = (current + addedItems).take(ThemePrefs.MAX_GALLERY_IMAGES)
                val nextActiveId = activeImageIdFor(kind)
                    ?.takeIf { id -> updatedList.any { it.id == id } }
                    ?: addedItems.first().id
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, true)
                    .putBoolean(kind.setKey, true)
                    .putBoolean(kind.useDefaultKey, false)
                    .putString(kind.galleryKey, ThemePrefs.encodeGalleryIds(updatedList.map { it.id }))
                    .putString(kind.activeImageKey, nextActiveId)
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    val activePreview = updatedList.firstOrNull { it.id == nextActiveId }?.preview
                    updateSlot(kind) { cur ->
                        cur.copy(
                            gallery = updatedList,
                            activeImageId = nextActiveId,
                            preview = activePreview,
                            useDefault = false,
                            hasBackground = true
                        )
                    }
                    backgroundEnabled = true
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = when {
                        skippedDuplicates > 0 -> localized(
                            context,
                            "已导入 ${addedItems.size} 张（跳过 $skippedDuplicates 张重复图片）",
                            "Imported ${addedItems.size} images (skipped $skippedDuplicates duplicates)"
                        )
                        uris.size > remaining -> localized(
                            context,
                            "已导入 ${addedItems.size} 张（已达 ${ThemePrefs.MAX_GALLERY_IMAGES} 张上限）",
                            "Imported ${addedItems.size} images (max ${ThemePrefs.MAX_GALLERY_IMAGES} reached)"
                        )
                        else -> localized(
                            context,
                            "已导入 ${addedItems.size} 张${kind.label(false)}图片（共 ${updatedList.size}/${ThemePrefs.MAX_GALLERY_IMAGES}）",
                            "Imported ${addedItems.size} ${kind.label(true).lowercase()} images (${updatedList.size}/${ThemePrefs.MAX_GALLERY_IMAGES})"
                        )
                    }
                }
                Result.success(addedItems.size)
            } catch (t: Throwable) {
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Batch import gallery failed", t)
                withContext(Dispatchers.Main) {
                    message = localized(
                        context,
                        "批量导入失败：${t.message ?: "未知错误"}",
                        "Failed to import images: ${t.message ?: "Unknown error"}"
                    )
                }
                Result.failure(t)
            } finally {
                withContext(Dispatchers.Main) { busy = false }
            }
        }
    }

    suspend fun deleteGalleryImage(kind: BackgroundKind, id: String): Result<Unit> =
        deleteGalleryImages(kind, setOf(id))

    suspend fun deleteGalleryImages(kind: BackgroundKind, ids: Set<String>): Result<Unit> {
        if (ids.isEmpty()) return Result.success(Unit)
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                for (id in ids) {
                    runCatching { service.deleteRemoteFile(kind.remoteGalleryFile(id)) }
                    runCatching { galleryCropFile(kind, id).delete() }
                    runCatching { gallerySourceFile(kind, id).delete() }
                    removeGallerySourceMeta(kind, id)
                }
                val updatedList = galleryFor(kind).filterNot { it.id in ids }
                val nextActiveId = activeImageIdFor(kind)
                    ?.takeIf { existing -> updatedList.any { it.id == existing } }
                    ?: updatedList.firstOrNull()?.id
                val stillHasVideo = hasVideoFor(kind)
                val stillSlideshow = slideshowEnabledFor(kind) && updatedList.isNotEmpty()
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putString(kind.galleryKey, ThemePrefs.encodeGalleryIds(updatedList.map { it.id }))
                    .putString(kind.activeImageKey, nextActiveId.orEmpty())
                    .putBoolean(kind.slideshowEnabledKey, stillSlideshow)
                    .putBoolean(kind.setKey, updatedList.isNotEmpty() || stillHasVideo)
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    val activePreview = updatedList.firstOrNull { it.id == nextActiveId }?.preview
                    updateSlot(kind) { cur ->
                        cur.copy(
                            gallery = updatedList,
                            activeImageId = nextActiveId,
                            slideshowEnabled = stillSlideshow,
                            preview = activePreview,
                            hasBackground = updatedList.isNotEmpty() || cur.hasVideo
                        )
                    }
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = if (ids.size == 1) {
                        localized(context, "已删除图片", "Image deleted")
                    } else {
                        localized(context, "已删除 ${ids.size} 张图片", "Deleted ${ids.size} images")
                    }
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Delete gallery images failed", t)
                Result.failure(t)
            }
        }
    }

    private fun centerCropBitmap(source: Bitmap, outW: Int, outH: Int): Bitmap {
        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val scale = max(outW.toFloat() / source.width, outH.toFloat() / source.height)
        val dx = (outW - source.width * scale) / 2f
        val dy = (outH - source.height * scale) / 2f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return result
    }

    private fun syncActiveVideoToRemote(
        service: XposedService,
        kind: BackgroundKind,
        item: VideoGalleryItem
    ) {
        val legacyVideo = File(context.filesDir, kind.localVideoName)
        val legacyPoster = File(context.filesDir, kind.localVideoPosterName)
        runCatching {
            if (item.videoFile.isFile && item.videoFile.canonicalFile != legacyVideo.canonicalFile) {
                item.videoFile.copyTo(legacyVideo, overwrite = true)
            }
            if (item.posterFile.isFile && item.posterFile.canonicalFile != legacyPoster.canonicalFile) {
                item.posterFile.copyTo(legacyPoster, overwrite = true)
            }
        }
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(
            service.openRemoteFile(kind.remoteVideoName)
        ).use { remoteOut ->
            FileInputStream(item.videoFile).use { videoIn ->
                videoIn.copyTo(remoteOut, bufferSize = 64 * 1024)
            }
        }
        if (item.posterFile.isFile) {
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(
                service.openRemoteFile(kind.remoteVideoPosterName)
            ).use { remoteOut ->
                FileInputStream(item.posterFile).use { posterIn ->
                    posterIn.copyTo(remoteOut, bufferSize = 32 * 1024)
                }
            }
        }
    }

    suspend fun selectActiveVideo(kind: BackgroundKind, id: String): Result<Unit> {
        val target = videoGalleryFor(kind).firstOrNull { it.id == id } ?: return Result.success(Unit)
        val svc = service
        val p = prefs
        withContext(Dispatchers.Main) {
            updateSlot(kind) { cur ->
                cur.copy(
                    activeVideoId = target.id,
                    videoFile = target.videoFile,
                    videoPoster = target.poster,
                    videoCrop = target.cropRect,
                    useDefault = if (cur.videoEnabled) false else cur.useDefault
                )
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                saveVideoGalleryMeta(kind, videoGalleryFor(kind).map { it.id }, target.id)
                syncActiveVideoToRemote(service, kind, target)
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                val clearDefault = videoEnabledFor(kind)
                preferences.edit()
                    .putString(kind.videoCropKey, target.cropRect.encode())
                    .apply { if (clearDefault) putBoolean(kind.useDefaultKey, false) }
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Switch video background failed", t)
                Result.failure(t)
            }
        }
    }

    suspend fun deleteVideoGalleryItem(kind: BackgroundKind, id: String): Result<Unit> =
        deleteVideoGalleryItems(kind, setOf(id))

    suspend fun deleteVideoGalleryItems(kind: BackgroundKind, ids: Set<String>): Result<Unit> {
        if (ids.isEmpty()) return Result.success(Unit)
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                val current = videoGalleryFor(kind)
                val updatedList = current.filterNot { it.id in ids }
                val metaEditor = galleryMetaPrefs.edit()
                for (id in ids) {
                    runCatching { videoGalleryFile(kind, id).delete() }
                    runCatching { videoGalleryPosterFile(kind, id).delete() }
                    metaEditor.remove(metaVideoCropKey(kind, id))
                }
                metaEditor.apply()
                val nextActive = updatedList.firstOrNull { it.id == activeVideoIdFor(kind) }
                    ?: updatedList.firstOrNull()
                saveVideoGalleryMeta(kind, updatedList.map { it.id }, nextActive?.id)
                if (nextActive != null) {
                    syncActiveVideoToRemote(service, kind, nextActive)
                } else {
                    runCatching { service.deleteRemoteFile(kind.remoteVideoName) }
                    runCatching { service.deleteRemoteFile(kind.remoteVideoPosterName) }
                    runCatching { File(context.filesDir, kind.localVideoName).delete() }
                    runCatching { File(context.filesDir, kind.localVideoPosterName).delete() }
                }
                val stillHasVideo = nextActive != null
                val stillVideoEnabled = stillHasVideo && videoEnabledFor(kind)
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(kind.videoSetKey, stillHasVideo)
                    .putBoolean(kind.videoEnabledKey, stillVideoEnabled)
                    .putString(
                        kind.typeKey,
                        if (stillVideoEnabled) BackgroundMediaType.VIDEO.key else BackgroundMediaType.IMAGE.key
                    )
                    .putString(
                        kind.videoCropKey,
                        (nextActive?.cropRect ?: VideoCropRect.DEFAULT).encode()
                    )
                    .putBoolean(kind.setKey, galleryFor(kind).isNotEmpty() || stillHasVideo)
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    updateSlot(kind) { cur ->
                        cur.copy(
                            videoGallery = updatedList,
                            activeVideoId = nextActive?.id,
                            videoFile = nextActive?.videoFile,
                            videoPoster = nextActive?.poster,
                            videoCrop = nextActive?.cropRect ?: VideoCropRect.DEFAULT,
                            hasVideo = stillHasVideo,
                            videoEnabled = stillVideoEnabled,
                            mediaType = if (stillVideoEnabled) {
                                BackgroundMediaType.VIDEO
                            } else {
                                BackgroundMediaType.IMAGE
                            },
                            hasBackground = cur.gallery.isNotEmpty() || stillHasVideo
                        )
                    }
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = if (ids.size == 1) {
                        localized(context, "已删除视频", "Video deleted")
                    } else {
                        localized(context, "已删除 ${ids.size} 个视频", "Deleted ${ids.size} videos")
                    }
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Delete video gallery items failed", t)
                Result.failure(t)
            }
        }
    }

    suspend fun clearUploadedImages(kind: BackgroundKind): Result<Unit> {
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                for (item in galleryFor(kind)) {
                    runCatching { service.deleteRemoteFile(kind.remoteGalleryFile(item.id)) }
                }
                runCatching { galleryDir(kind).deleteRecursively() }
                clearGallerySourceMeta(kind)
                runCatching { service.deleteRemoteFile(kind.remoteName) }
                runCatching { File(context.filesDir, kind.localName).delete() }
                val stillHasVideo = hasVideoFor(kind)
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putString(kind.galleryKey, "")
                    .putString(kind.activeImageKey, "")
                    .putBoolean(kind.slideshowEnabledKey, false)
                    .putBoolean(kind.setKey, stillHasVideo)
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    updateSlot(kind) { cur ->
                        cur.copy(
                            gallery = emptyList(),
                            activeImageId = null,
                            slideshowEnabled = false,
                            preview = null,
                            hasBackground = stillHasVideo
                        )
                    }
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = localized(
                        context,
                        "已清空${kind.label(false)}上传的图片",
                        "Cleared uploaded ${kind.label(true).lowercase()} images"
                    )
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Clear uploaded images failed", t)
                Result.failure(t)
            }
        }
    }

    suspend fun clearUploadedVideos(kind: BackgroundKind): Result<Unit> {
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                runCatching { videoGalleryDir(kind).deleteRecursively() }
                clearVideoGalleryMeta(kind)
                runCatching { service.deleteRemoteFile(kind.remoteVideoName) }
                runCatching { service.deleteRemoteFile(kind.remoteVideoPosterName) }
                runCatching { File(context.filesDir, kind.localVideoName).delete() }
                runCatching { File(context.filesDir, kind.localVideoPosterName).delete() }
                val stillHasImages = galleryFor(kind).isNotEmpty()
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(kind.videoSetKey, false)
                    .putBoolean(kind.videoEnabledKey, false)
                    .putString(kind.typeKey, BackgroundMediaType.IMAGE.key)
                    .putString(kind.videoCropKey, VideoCropRect.DEFAULT.encode())
                    .putBoolean(kind.setKey, stillHasImages)
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    updateSlot(kind) { cur ->
                        cur.copy(
                            videoGallery = emptyList(),
                            activeVideoId = null,
                            videoFile = null,
                            videoPoster = null,
                            videoCrop = VideoCropRect.DEFAULT,
                            hasVideo = false,
                            videoEnabled = false,
                            mediaType = BackgroundMediaType.IMAGE,
                            hasBackground = stillHasImages
                        )
                    }
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = localized(
                        context,
                        "已清空${kind.label(false)}上传的视频",
                        "Cleared uploaded ${kind.label(true).lowercase()} videos"
                    )
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Clear uploaded videos failed", t)
                Result.failure(t)
            }
        }
    }

    suspend fun importCroppedVideo(
        kind: BackgroundKind,
        posterCachePath: String,
        videoCachePath: String,
        cropRect: VideoCropRect,
        enableImmediately: Boolean = true,
        replaceId: String? = null
    ): Result<Unit> {
        val svc = service
        val p = prefs
        withContext(Dispatchers.Main) {
            busy = true
            message = localized(
                context,
                "正在保存${kind.label(false)}视频背景…",
                "Saving ${kind.label(true).lowercase()} video background..."
            )
        }
        return withContext(Dispatchers.IO) {
            val posterSource = File(posterCachePath)
            val videoSource = File(videoCachePath)
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                if (!posterSource.isFile || !videoSource.isFile) {
                    error(localized(context, "裁切结果文件不存在", "Cropped media file does not exist"))
                }
                val current = videoGalleryFor(kind)
                if (replaceId == null && current.size >= ThemePrefs.MAX_GALLERY_VIDEOS) {
                    error(
                        localized(
                            context,
                            "最多上传 ${ThemePrefs.MAX_GALLERY_VIDEOS} 个视频",
                            "Maximum ${ThemePrefs.MAX_GALLERY_VIDEOS} videos reached"
                        )
                    )
                }
                val id = replaceId ?: "v${System.currentTimeMillis()}_${current.size}"
                val dstVideo = videoGalleryFile(kind, id)
                val dstPoster = videoGalleryPosterFile(kind, id)
                posterSource.copyTo(dstPoster, overwrite = true)
                if (videoSource.canonicalFile != dstVideo.canonicalFile) {
                    if (dstVideo.exists()) dstVideo.delete()
                    if (!videoSource.renameTo(dstVideo)) {
                        videoSource.copyTo(dstVideo, overwrite = true)
                        runCatching { videoSource.delete() }
                    }
                }
                runCatching { posterSource.delete() }

                val posterPreview = decodePreview(dstPoster, maxDimension = 540)
                val newItem = VideoGalleryItem(
                    id = id,
                    videoFile = dstVideo,
                    posterFile = dstPoster,
                    cropRect = cropRect,
                    poster = posterPreview
                )
                val updatedList = if (replaceId != null) {
                    current.map { if (it.id == replaceId) newItem else it }
                } else {
                    (current + newItem).take(ThemePrefs.MAX_GALLERY_VIDEOS)
                }
                galleryMetaPrefs.edit()
                    .putString(metaVideoCropKey(kind, id), cropRect.encode())
                    .apply()
                saveVideoGalleryMeta(kind, updatedList.map { it.id }, id)
                syncActiveVideoToRemote(service, kind, newItem)

                val shouldEnableVideo = if (replaceId != null) {
                    videoEnabledFor(kind)
                } else {
                    enableImmediately || !slideshowEnabledFor(kind)
                }
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, true)
                    .putBoolean(kind.setKey, true)
                    .putBoolean(kind.videoSetKey, true)
                    .putBoolean(kind.videoEnabledKey, shouldEnableVideo)
                    .apply { if (shouldEnableVideo) putBoolean(kind.useDefaultKey, false) }
                    .putString(
                        kind.typeKey,
                        if (shouldEnableVideo) BackgroundMediaType.VIDEO.key else BackgroundMediaType.IMAGE.key
                    )
                    .putString(kind.videoCropKey, cropRect.encode())
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()

                withContext(Dispatchers.Main) {
                    updateSlot(kind) { cur ->
                        cur.copy(
                            videoGallery = updatedList,
                            activeVideoId = id,
                            videoPoster = posterPreview,
                            videoFile = dstVideo,
                            videoCrop = cropRect,
                            hasVideo = true,
                            videoEnabled = shouldEnableVideo,
                            useDefault = if (shouldEnableVideo) false else cur.useDefault,
                            mediaType = if (shouldEnableVideo) {
                                BackgroundMediaType.VIDEO
                            } else {
                                BackgroundMediaType.IMAGE
                            },
                            hasBackground = true
                        )
                    }
                    backgroundEnabled = true
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = if (replaceId != null) {
                        localized(
                            context,
                            "${kind.label(false)}视频已重新裁剪保存",
                            "${kind.label(true)} video re-cropped"
                        )
                    } else {
                        localized(
                            context,
                            "${kind.label(false)}视频背景已保存（${updatedList.size}/${ThemePrefs.MAX_GALLERY_VIDEOS}）",
                            "${kind.label(true)} video saved (${updatedList.size}/${ThemePrefs.MAX_GALLERY_VIDEOS})"
                        )
                    }
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                runCatching { posterSource.delete() }
                if (replaceId == null) runCatching { videoSource.delete() }
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Import video background failed", t)
                withContext(Dispatchers.Main) {
                    message = localized(
                        context,
                        "视频背景保存失败：${t.message ?: "未知错误"}",
                        "Failed to save video background: ${t.message ?: "Unknown error"}"
                    )
                }
                Result.failure(t)
            } finally {
                withContext(Dispatchers.Main) { busy = false }
            }
        }
    }

    suspend fun resetCustomizationSettings(): Result<Unit> {
        val svc = service
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val service = svc ?: error(
                    localized(context, "Xposed 服务未连接", "Xposed service is not connected")
                )
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                for (kind in BackgroundKind.entries) {
                    for (item in galleryFor(kind)) {
                        runCatching { service.deleteRemoteFile(kind.remoteGalleryFile(item.id)) }
                    }
                    runCatching { galleryDir(kind).deleteRecursively() }
                    clearGallerySourceMeta(kind)
                    runCatching { videoGalleryDir(kind).deleteRecursively() }
                    clearVideoGalleryMeta(kind)
                    runCatching { service.deleteRemoteFile(kind.remoteName) }
                    runCatching { service.deleteRemoteFile(kind.remoteVideoName) }
                    runCatching { service.deleteRemoteFile(kind.remoteVideoPosterName) }
                    File(context.filesDir, kind.localName).delete()
                    File(context.filesDir, kind.localVideoName).delete()
                    File(context.filesDir, kind.localVideoPosterName).delete()
                }
                runCatching { service.deleteRemoteFile(ThemePrefs.CUSTOM_FONT_REMOTE_FILE) }
                runCatching { localCustomFontFile().delete() }
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                val nextStyleRev = preferences.getInt(ThemePrefs.KEY_STYLE_REVISION, 0) + 1
                val editor = preferences.edit()
                    .putString(ThemePrefs.KEY_CHART_METRIC, ChartMetric.DEFAULT.key)
                    .putBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, false)
                    .putString(ThemePrefs.KEY_SIDEBAR_MATERIAL, SidebarMaterialStyle.DEFAULT.key)
                    .putBoolean(ThemePrefs.KEY_FULL_DOCK_CAPSULE, false)
                    .putBoolean(ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK, false)
                    .putString(
                        ThemePrefs.KEY_VISIBLE_METRICS,
                        SidebarMetric.encode(SidebarMetric.DEFAULT_ENABLED)
                    )
                    .putBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, false)
                    .putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false)
                    .putFloat(
                        ThemePrefs.KEY_BACKGROUND_OPACITY,
                        ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                    )
                    .putString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE, BackgroundSyncMode.DEFAULT.key)
                    .putBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, false)
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .putString(ThemePrefs.KEY_STYLE_MODE, SidebarStyleMode.DEFAULT_MODE.key)
                    .putBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, true)
                    .putBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, true)
                    .putInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, ThemePrefs.DEFAULT_STYLE_TEXT_COLOR)
                    .putInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR)
                    .putInt(ThemePrefs.KEY_STYLE_ICON_COLOR, ThemePrefs.DEFAULT_STYLE_ICON_COLOR)
                    .putInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR)
                    .putBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, false)
                    .putString(ThemePrefs.KEY_CUSTOM_FONT_NAME, "")
                    .putInt(ThemePrefs.KEY_STYLE_REVISION, nextStyleRev)
                for (kind in BackgroundKind.entries) {
                    editor.putFloat(kind.opacityKey, ThemePrefs.DEFAULT_BACKGROUND_OPACITY)
                        .putBoolean(kind.setKey, false)
                        .putString(kind.typeKey, BackgroundMediaType.IMAGE.key)
                        .putString(kind.videoCropKey, VideoCropRect.DEFAULT.encode())
                        .putString(kind.galleryKey, "")
                        .putString(kind.activeImageKey, "")
                        .putBoolean(kind.slideshowEnabledKey, false)
                        .putString(kind.slideshowOrderKey, SlideshowOrder.DEFAULT.key)
                        .putBoolean(kind.videoEnabledKey, false)
                        .putBoolean(kind.videoSetKey, false)
                        .putBoolean(kind.useDefaultKey, false)
                }
                editor.apply()
                withContext(Dispatchers.Main) {
                    chartMetric = ChartMetric.DEFAULT
                    hideGameHeader = false
                    sidebarMaterial = SidebarMaterialStyle.DEFAULT
                    fullDockCapsule = false
                    landscapeTwoColDock = false
                    visibleMetrics = SidebarMetric.DEFAULT_ENABLED
                    detailedCoreUsage = false
                    backgroundEnabled = false
                    backgroundOpacity = ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                    backgroundSyncMode = BackgroundSyncMode.DEFAULT
                    videoResumePosition = false
                    for (kind in BackgroundKind.entries) {
                        slots[kind] = BackgroundSlotState()
                    }
                    backgroundRevision = revision
                    sidebarStyleMode = SidebarStyleMode.DEFAULT_MODE
                    styleVideoRealtime = true
                    styleContrastBoost = true
                    styleTextColor = ThemePrefs.DEFAULT_STYLE_TEXT_COLOR
                    styleSubtextColor = ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR
                    styleIconColor = ThemePrefs.DEFAULT_STYLE_ICON_COLOR
                    styleAccentColor = ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR
                    customFontEnabled = false
                    customFontName = ""
                    customFontTypeface = null
                    styleRevision = nextStyleRev
                    mirrorLiveConfig(revision)
                    message = localized(
                        context,
                        "已恢复默认自定义设置",
                        "Default customization settings restored"
                    )
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                Log.w("PerfThemeApp", "reset customization settings failed", t)
                withContext(Dispatchers.Main) {
                    message = localized(
                        context,
                        "恢复默认设置失败：${t.message ?: "未知错误"}",
                        "Failed to reset settings: ${t.message ?: "Unknown error"}"
                    )
                }
                Result.failure(t)
            }
        }
    }

    suspend fun resetBackground(kind: BackgroundKind): Result<Unit> {
        val p = prefs
        return withContext(Dispatchers.IO) {
            try {
                val preferences = p ?: error(
                    localized(context, "模块设置未就绪", "Module settings are not ready")
                )
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putFloat(kind.opacityKey, ThemePrefs.DEFAULT_BACKGROUND_OPACITY)
                    .putBoolean(kind.useDefaultKey, true)
                    .putBoolean(kind.slideshowEnabledKey, false)
                    .putBoolean(kind.videoEnabledKey, false)
                    .putString(kind.typeKey, BackgroundMediaType.IMAGE.key)
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    updateSlot(kind) { cur ->
                        cur.copy(
                            opacity = ThemePrefs.DEFAULT_BACKGROUND_OPACITY,
                            useDefault = true,
                            slideshowEnabled = false,
                            videoEnabled = false,
                            mediaType = BackgroundMediaType.IMAGE
                        )
                    }
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = localized(
                        context,
                        "已恢复${kind.label(false)}默认背景（已上传媒体已保留）",
                        "Default ${kind.label(true).lowercase()} background restored (uploaded media kept)"
                    )
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                Log.w("PerfThemeApp", "reset background failed", t)
                withContext(Dispatchers.Main) {
                    message = localized(
                        context,
                        "恢复默认失败：${t.message ?: "未知错误"}",
                        "Failed to restore default: ${t.message ?: "Unknown error"}"
                    )
                }
                Result.failure(t)
            }
        }
    }

    suspend fun inspectRuntime(): RuntimeStatus {
        val svc = service ?: return RuntimeStatus(serviceConnected = false)
        return withContext(Dispatchers.IO) {
            try {
                val framework = "${svc.frameworkName ?: "Xposed"} ${svc.frameworkVersion ?: ""}".trim()
                val scopeList = try {
                    svc.scope ?: emptyList()
                } catch (_: Throwable) {
                    emptyList()
                }
                val scope = TARGET_PACKAGE in scopeList
                val sysScope = SYSTEM_SCOPE in scopeList || LEGACY_SYSTEM_SCOPE in scopeList
                val joyoseScope = JOYOSE_PACKAGE in scopeList
                val phoneScope = PHONE_PACKAGE in scopeList
                val secAddScope = SECURITY_ADD_PACKAGE in scopeList
                val targets = try {
                    if (svc.apiVersion >= XposedService.API_102) svc.runningTargets else emptyList()
                } catch (_: Throwable) {
                    emptyList()
                }
                val security = targets.filter { it.processName.startsWith(TARGET_PACKAGE) }
                val loaded = security.firstOrNull {
                    it.state == HookedTarget.State.UP_TO_DATE
                } != null
                val sysLoaded = targets.any {
                    (it.processName == SYSTEM_SCOPE ||
                        it.processName == "system_server" ||
                        it.processName == LEGACY_SYSTEM_SCOPE) &&
                        it.state == HookedTarget.State.UP_TO_DATE
                }
                val joyLoaded = targets.any {
                    it.processName.startsWith(JOYOSE_PACKAGE) &&
                        it.state == HookedTarget.State.UP_TO_DATE
                }
                val phLoaded = targets.any {
                    it.processName.startsWith(PHONE_PACKAGE) &&
                        it.state == HookedTarget.State.UP_TO_DATE
                }
                val secAddTargets = targets.filter {
                    it.processName.startsWith(SECURITY_ADD_PACKAGE)
                }
                // com.miui.securityadd is an on-demand process (not persistent in background):
                // once enabled in LSPosed scope, it is ready unless a stale/outdated process
                // is currently still running in memory.
                val secAddLoaded = secAddScope && secAddTargets.none {
                    it.state != HookedTarget.State.UP_TO_DATE
                }
                val fpsBlocked = PreviewProvider.readJoyoseFpsBlockCount(context)
                withContext(Dispatchers.Main) {
                    systemScopeEnabled = sysScope
                    systemLoaded = sysLoaded
                    joyoseScopeEnabled = joyoseScope
                    joyoseLoaded = joyLoaded
                    joyoseFpsBlockedCount = fpsBlocked
                    phoneScopeEnabled = phoneScope
                    phoneLoaded = phLoaded
                    securityAddScopeEnabled = secAddScope
                    securityAddLoaded = secAddLoaded
                }
                RuntimeStatus(
                    serviceConnected = true,
                    frameworkName = svc.frameworkName,
                    frameworkVersion = svc.frameworkVersion,
                    scopeEnabled = scope,
                    targetLoaded = loaded,
                    targetProcessCount = security.size,
                    systemScopeEnabled = sysScope,
                    systemLoaded = sysLoaded,
                    joyoseScopeEnabled = joyoseScope,
                    joyoseLoaded = joyLoaded,
                    phoneScopeEnabled = phoneScope,
                    phoneLoaded = phLoaded,
                    securityAddScopeEnabled = secAddScope,
                    securityAddLoaded = secAddLoaded
                )
            } catch (t: Throwable) {
                RuntimeStatus(
                    serviceConnected = true,
                    error = t.message ?: localized(
                        context,
                        "Xposed 服务查询失败",
                        "Xposed service query failed"
                    )
                )
            }
        }
    }

    companion object {
        private const val TARGET_PACKAGE = "com.miui.securitycenter"
        private const val SECURITY_ADD_PACKAGE = "com.miui.securityadd"
        private const val JOYOSE_PACKAGE = "com.xiaomi.joyose"
        private const val PHONE_PACKAGE = "com.android.phone"
        private const val SYSTEM_SCOPE = "system"
        private const val LEGACY_SYSTEM_SCOPE = "android"

        @Volatile
        private var sharedInstance: AppController? = null

        fun getInstance(context: Context): AppController =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: AppController(context.applicationContext).also {
                    sharedInstance = it
                }
            }
    }
}
