package com.qingmoink.hypersidebar.ui

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qingmoink.hypersidebar.BackgroundMediaType
import com.qingmoink.hypersidebar.ChartMetric
import com.qingmoink.hypersidebar.LogEntryLevel
import com.qingmoink.hypersidebar.LogOutputLevel
import com.qingmoink.hypersidebar.ModuleLogger
import com.qingmoink.hypersidebar.SidebarMetric
import com.qingmoink.hypersidebar.ThemePrefs
import com.qingmoink.hypersidebar.ThemeEntry
import com.qingmoink.hypersidebar.PreviewProvider
import com.qingmoink.hypersidebar.VideoCropRect
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt
import java.util.concurrent.TimeUnit

internal data class RuntimeStatus(
    val serviceConnected: Boolean,
    val frameworkName: String? = null,
    val frameworkVersion: String? = null,
    val scopeEnabled: Boolean = false,
    val targetLoaded: Boolean = false,
    val targetProcessCount: Int = 0,
    val error: String? = null
)

internal class AppController(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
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
    var logOutputLevel by mutableStateOf(LogOutputLevel.DEFAULT)
        private set
    var backgroundEnabled by mutableStateOf(false)
        private set
    var backgroundOpacity by mutableStateOf(ThemePrefs.DEFAULT_BACKGROUND_OPACITY)
        private set
    var hasPortrait by mutableStateOf(false)
        private set
    var hasLandscape by mutableStateOf(false)
        private set
    var portraitMediaType by mutableStateOf(BackgroundMediaType.IMAGE)
        private set
    var landscapeMediaType by mutableStateOf(BackgroundMediaType.IMAGE)
        private set
    var portraitVideoFile by mutableStateOf<File?>(null)
        private set
    var landscapeVideoFile by mutableStateOf<File?>(null)
        private set
    var portraitVideoCrop by mutableStateOf(VideoCropRect.DEFAULT)
        private set
    var landscapeVideoCrop by mutableStateOf(VideoCropRect.DEFAULT)
        private set
    var backgroundRevision by mutableStateOf(0)
        private set
    var portraitPreview by mutableStateOf<Bitmap?>(null)
        private set
    var landscapePreview by mutableStateOf<Bitmap?>(null)
        private set
    var capturedPortrait by mutableStateOf<Bitmap?>(null)
        private set
    var capturedLandscape by mutableStateOf<Bitmap?>(null)
        private set
    var defaultPortrait by mutableStateOf<Bitmap?>(null)
        private set
    var defaultLandscape by mutableStateOf<Bitmap?>(null)
        private set
    var capturedPortraitWidthDp by mutableStateOf<Float?>(null)
        private set
    var capturedPortraitHeightDp by mutableStateOf<Float?>(null)
        private set
    var capturedLandscapeWidthDp by mutableStateOf<Float?>(null)
        private set
    var capturedLandscapeHeightDp by mutableStateOf<Float?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    init {
        ModuleLogger.initApp(context)
        logOutputLevel = ModuleLogger.outputLevel
        connect()
        loadLocalPreviews()
        refreshCapturedPreviews()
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
        logOutputLevel = LogOutputLevel.parse(p.getString(ThemePrefs.KEY_LOG_LEVEL, null))
        ModuleLogger.outputLevel = logOutputLevel
        backgroundEnabled = p.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false)
        backgroundOpacity = p.getFloat(
            ThemePrefs.KEY_BACKGROUND_OPACITY,
            ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        )
            .coerceIn(0f, 1f)
        val localPortraitVideo = File(context.filesDir, ThemePrefs.PORTRAIT_VIDEO_LOCAL)
        val localLandscapeVideo = File(context.filesDir, ThemePrefs.LANDSCAPE_VIDEO_LOCAL)
        portraitMediaType = BackgroundMediaType.parse(p.getString(ThemePrefs.KEY_PORTRAIT_TYPE, null))
        landscapeMediaType = BackgroundMediaType.parse(p.getString(ThemePrefs.KEY_LANDSCAPE_TYPE, null))
        portraitVideoCrop = VideoCropRect.parse(p.getString(ThemePrefs.KEY_PORTRAIT_VIDEO_CROP, null))
        landscapeVideoCrop = VideoCropRect.parse(p.getString(ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP, null))
        portraitVideoFile = localPortraitVideo.takeIf {
            portraitMediaType == BackgroundMediaType.VIDEO && it.isFile
        }
        landscapeVideoFile = localLandscapeVideo.takeIf {
            landscapeMediaType == BackgroundMediaType.VIDEO && it.isFile
        }
        hasPortrait = p.getBoolean(ThemePrefs.KEY_PORTRAIT_SET, false) ||
            File(context.filesDir, ThemePrefs.PORTRAIT_LOCAL).isFile ||
            portraitVideoFile != null
        hasLandscape = p.getBoolean(ThemePrefs.KEY_LANDSCAPE_SET, false) ||
            File(context.filesDir, ThemePrefs.LANDSCAPE_LOCAL).isFile ||
            landscapeVideoFile != null
        val rev = p.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0)
        backgroundRevision = rev
        mirrorLiveConfig(rev)
    }

    private fun mirrorLiveConfig(backgroundRevision: Int? = null) {
        val local = context.getSharedPreferences(PreviewProvider.CONFIG_PREFS, Context.MODE_PRIVATE)
        val rev = backgroundRevision ?: local.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0)
        local.edit()
            .putBoolean(PreviewProvider.KEY_SYNCED, true)
            .putBoolean(ThemePrefs.KEY_ENABLED, enabled)
            .putString(ThemePrefs.KEY_VISIBLE_METRICS, SidebarMetric.encode(visibleMetrics))
            .putBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, detailedCoreUsage)
            .putString(ThemePrefs.KEY_CHART_METRIC, chartMetric.key)
            .putString(ThemePrefs.KEY_LOG_LEVEL, logOutputLevel.key)
            .putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, backgroundEnabled)
            .putFloat(ThemePrefs.KEY_BACKGROUND_OPACITY, backgroundOpacity)
            .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, rev)
            .putBoolean(ThemePrefs.KEY_PORTRAIT_SET, hasPortrait)
            .putBoolean(ThemePrefs.KEY_LANDSCAPE_SET, hasLandscape)
            .putString(ThemePrefs.KEY_PORTRAIT_TYPE, portraitMediaType.key)
            .putString(ThemePrefs.KEY_LANDSCAPE_TYPE, landscapeMediaType.key)
            .putString(ThemePrefs.KEY_PORTRAIT_VIDEO_CROP, portraitVideoCrop.encode())
            .putString(ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP, landscapeVideoCrop.encode())
            .commit()
    }

    private fun loadLocalPreviews() {
        val local = context.getSharedPreferences(PreviewProvider.CONFIG_PREFS, Context.MODE_PRIVATE)
        portraitVideoCrop = VideoCropRect.parse(local.getString(ThemePrefs.KEY_PORTRAIT_VIDEO_CROP, null))
        landscapeVideoCrop = VideoCropRect.parse(local.getString(ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP, null))
        portraitPreview = decodePreview(File(context.filesDir, ThemePrefs.PORTRAIT_LOCAL))
        landscapePreview = decodePreview(File(context.filesDir, ThemePrefs.LANDSCAPE_LOCAL))
        val localPortraitVideo = File(context.filesDir, ThemePrefs.PORTRAIT_VIDEO_LOCAL)
        val localLandscapeVideo = File(context.filesDir, ThemePrefs.LANDSCAPE_VIDEO_LOCAL)
        if (localPortraitVideo.isFile) {
            portraitMediaType = BackgroundMediaType.VIDEO
            portraitVideoFile = localPortraitVideo
            hasPortrait = true
        }
        if (localLandscapeVideo.isFile) {
            landscapeMediaType = BackgroundMediaType.VIDEO
            landscapeVideoFile = localLandscapeVideo
            hasLandscape = true
        }
        if (portraitPreview != null) hasPortrait = true
        if (landscapePreview != null) hasLandscape = true
    }

    private var capturedPortraitStamp = -1L
    private var capturedLandscapeStamp = -1L
    private var defaultPortraitStamp = -1L
    private var defaultLandscapeStamp = -1L

    fun refreshCapturedPreviews() {
        refreshCapturedPreview(
            kind = "portrait",
            isPortrait = true
        )
        refreshCapturedPreview(
            kind = "landscape",
            isPortrait = false
        )
        refreshCapturedDefaultPreview(
            kind = "portrait",
            isPortrait = true
        )
        refreshCapturedDefaultPreview(
            kind = "landscape",
            isPortrait = false
        )
    }

    private fun refreshCapturedPreview(kind: String, isPortrait: Boolean) {
        val file = PreviewProvider.previewFile(context, kind)
        if (!file.isFile) {
            if (isPortrait) {
                capturedPortrait = null
                capturedPortraitWidthDp = null
                capturedPortraitHeightDp = null
                capturedPortraitStamp = -1L
            } else {
                capturedLandscape = null
                capturedLandscapeWidthDp = null
                capturedLandscapeHeightDp = null
                capturedLandscapeStamp = -1L
            }
            return
        }
        val stamp = file.lastModified()
        val oldStamp = if (isPortrait) capturedPortraitStamp else capturedLandscapeStamp
        if (stamp == oldStamp) return
        val bitmap = decodePreview(file, maxDimension = 1600)
        if (bitmap == null) {
            // The host may still be writing the PNG; retry on the next refresh.
            if (isPortrait) capturedPortraitStamp = -1L else capturedLandscapeStamp = -1L
            return
        }
        val meta = context.getSharedPreferences(PreviewProvider.PREFS, Context.MODE_PRIVATE)
        val width = meta.getInt("width_$kind", 0)
        val height = meta.getInt("height_$kind", 0)
        val density = meta.getFloat("density_$kind", 0f)
        val widthDp = if (width > 0 && density > 0f) width / density else null
        val heightDp = if (height > 0 && density > 0f) height / density else null
        if (isPortrait) {
            capturedPortrait = bitmap
            capturedPortraitWidthDp = widthDp
            capturedPortraitHeightDp = heightDp
            capturedPortraitStamp = stamp
        } else {
            capturedLandscape = bitmap
            capturedLandscapeWidthDp = widthDp
            capturedLandscapeHeightDp = heightDp
            capturedLandscapeStamp = stamp
        }
    }

    private fun refreshCapturedDefaultPreview(kind: String, isPortrait: Boolean) {
        val file = PreviewProvider.previewFile(context, "${kind}_default")
        if (!file.isFile) {
            if (isPortrait) {
                defaultPortrait = null
                defaultPortraitStamp = -1L
            } else {
                defaultLandscape = null
                defaultLandscapeStamp = -1L
            }
            return
        }
        val stamp = file.lastModified()
        val oldStamp = if (isPortrait) defaultPortraitStamp else defaultLandscapeStamp
        if (stamp == oldStamp) return
        val bitmap = decodePreview(file, maxDimension = 1600)
        if (bitmap == null) {
            if (isPortrait) defaultPortraitStamp = -1L else defaultLandscapeStamp = -1L
            return
        }
        val meta = context.getSharedPreferences(PreviewProvider.PREFS, Context.MODE_PRIVATE)
        val width = meta.getInt("width_$kind", 0)
        val height = meta.getInt("height_$kind", 0)
        val density = meta.getFloat("density_$kind", 0f)
        val widthDp = if (width > 0 && density > 0f) width / density else null
        val heightDp = if (height > 0 && density > 0f) height / density else null
        if (isPortrait) {
            defaultPortrait = bitmap
            if (capturedPortraitWidthDp == null) {
                capturedPortraitWidthDp = widthDp
                capturedPortraitHeightDp = heightDp
            }
            defaultPortraitStamp = stamp
        } else {
            defaultLandscape = bitmap
            if (capturedLandscapeWidthDp == null) {
                capturedLandscapeWidthDp = widthDp
                capturedLandscapeHeightDp = heightDp
            }
            defaultLandscapeStamp = stamp
        }
    }

    fun capturedAspectFor(kind: BackgroundKind): Float? {
        val width = if (kind == BackgroundKind.PORTRAIT) {
            capturedPortraitWidthDp
        } else {
            capturedLandscapeWidthDp
        }
        val height = if (kind == BackgroundKind.PORTRAIT) {
            capturedPortraitHeightDp
        } else {
            capturedLandscapeHeightDp
        }
        if (width != null && height != null && width > 0f && height > 0f) {
            return width / height
        }
        val bitmap = if (kind == BackgroundKind.PORTRAIT) {
            capturedPortrait
        } else {
            capturedLandscape
        }
        return bitmap?.takeIf { it.width > 0 && it.height > 0 }
            ?.let { it.width.toFloat() / it.height }
    }

    fun capturedSizeLabel(kind: BackgroundKind): String? {
        val width = if (kind == BackgroundKind.PORTRAIT) {
            capturedPortraitWidthDp
        } else {
            capturedLandscapeWidthDp
        } ?: return null
        val height = if (kind == BackgroundKind.PORTRAIT) {
            capturedPortraitHeightDp
        } else {
            capturedLandscapeHeightDp
        } ?: return null
        if (width <= 0f || height <= 0f) return null
        return "${width.roundToInt()} × ${height.roundToInt()}dp"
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

    fun updateBackgroundOpacity(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        backgroundOpacity = clamped
        writePrefs { it.putFloat(ThemePrefs.KEY_BACKGROUND_OPACITY, clamped) }
    }

    suspend fun hasRoot(): Boolean = withContext(Dispatchers.IO) {
        val (ok, output) = runRoot("id", timeoutSeconds = 10L)
        ok && output.contains("uid=0")
    }

    suspend fun restartScopeWithRoot(): Boolean = withContext(Dispatchers.IO) {
        val (ok, output) = runRoot(
            command = "am force-stop ${ThemeEntry.TARGET_PACKAGE}",
            timeoutSeconds = 20L
        )
        val result = if (ok) {
            ModuleLogger.app(LogEntryLevel.INFO, "RootTool", "Restarted ${ThemeEntry.TARGET_PACKAGE}")
            localized(context, "已重启手机管家", "Security Center restarted")
        } else {
            ModuleLogger.app(
                LogEntryLevel.ERROR,
                "RootTool",
                "Failed to restart ${ThemeEntry.TARGET_PACKAGE}: ${output.trim()}"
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

    suspend fun importCropped(kind: BackgroundKind, cachePath: String): Result<Unit> {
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
                val source = File(cachePath)
                if (!source.isFile) error(
                    localized(context, "裁切结果文件不存在", "Cropped file does not exist")
                )
                val localFile = File(context.filesDir, kind.localName)
                source.copyTo(localFile, overwrite = true)
                File(context.filesDir, kind.localVideoName).delete()
                runCatching { service.deleteRemoteFile(kind.remoteVideoName) }
                val bytes = localFile.readBytes()
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(
                    service.openRemoteFile(kind.remoteName)
                ).use { it.write(bytes) }
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, true)
                    .putBoolean(kind.setKey, true)
                    .putString(kind.typeKey, BackgroundMediaType.IMAGE.key)
                    .putString(kind.videoCropKey, VideoCropRect.DEFAULT.encode())
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                val preview = decodePreview(localFile)
                withContext(Dispatchers.Main) {
                    if (kind == BackgroundKind.PORTRAIT) {
                        portraitPreview = preview
                        portraitMediaType = BackgroundMediaType.IMAGE
                        portraitVideoFile = null
                        portraitVideoCrop = VideoCropRect.DEFAULT
                        hasPortrait = true
                    } else {
                        landscapePreview = preview
                        landscapeMediaType = BackgroundMediaType.IMAGE
                        landscapeVideoFile = null
                        landscapeVideoCrop = VideoCropRect.DEFAULT
                        hasLandscape = true
                    }
                    backgroundEnabled = true
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = localized(
                        context,
                        "${kind.label(false)}图片背景已保存",
                        "${kind.label(true)} image background saved"
                    )
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                ModuleLogger.app(LogEntryLevel.ERROR, "Background", "Import image background failed", t)
                withContext(Dispatchers.Main) {
                    message = localized(
                        context,
                        "背景保存失败：${t.message ?: "未知错误"}",
                        "Failed to save background: ${t.message ?: "Unknown error"}"
                    )
                }
                Result.failure(t)
            }
        }
    }

    suspend fun importCroppedVideo(
        kind: BackgroundKind,
        posterCachePath: String,
        videoCachePath: String,
        cropRect: VideoCropRect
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

                val localPoster = File(context.filesDir, kind.localName)
                posterSource.copyTo(localPoster, overwrite = true)

                val localVideo = File(context.filesDir, kind.localVideoName)
                if (localVideo.exists()) localVideo.delete()
                if (!videoSource.renameTo(localVideo)) {
                    videoSource.copyTo(localVideo, overwrite = true)
                    runCatching { videoSource.delete() }
                }
                runCatching { posterSource.delete() }

                android.os.ParcelFileDescriptor.AutoCloseOutputStream(
                    service.openRemoteFile(kind.remoteVideoName)
                ).use { remoteOut ->
                    FileInputStream(localVideo).use { videoIn ->
                        videoIn.copyTo(remoteOut, bufferSize = 64 * 1024)
                    }
                }
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(
                    service.openRemoteFile(kind.remoteName)
                ).use { remoteOut ->
                    FileInputStream(localPoster).use { posterIn ->
                        posterIn.copyTo(remoteOut, bufferSize = 32 * 1024)
                    }
                }

                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, true)
                    .putBoolean(kind.setKey, true)
                    .putString(kind.typeKey, BackgroundMediaType.VIDEO.key)
                    .putString(kind.videoCropKey, cropRect.encode())
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()

                val preview = decodePreview(localPoster)
                withContext(Dispatchers.Main) {
                    if (kind == BackgroundKind.PORTRAIT) {
                        portraitPreview = preview
                        portraitMediaType = BackgroundMediaType.VIDEO
                        portraitVideoFile = localVideo
                        portraitVideoCrop = cropRect
                        hasPortrait = true
                    } else {
                        landscapePreview = preview
                        landscapeMediaType = BackgroundMediaType.VIDEO
                        landscapeVideoFile = localVideo
                        landscapeVideoCrop = cropRect
                        hasLandscape = true
                    }
                    backgroundEnabled = true
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = localized(
                        context,
                        "${kind.label(false)}视频背景已保存",
                        "${kind.label(true)} video background saved"
                    )
                }
                Result.success(Unit)
            } catch (t: Throwable) {
                runCatching { posterSource.delete() }
                runCatching { videoSource.delete() }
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
                withContext(Dispatchers.Main) {
                    busy = false
                }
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
                runCatching { service.deleteRemoteFile(ThemePrefs.PORTRAIT_FILE) }
                runCatching { service.deleteRemoteFile(ThemePrefs.LANDSCAPE_FILE) }
                runCatching { service.deleteRemoteFile(ThemePrefs.PORTRAIT_VIDEO_FILE) }
                runCatching { service.deleteRemoteFile(ThemePrefs.LANDSCAPE_VIDEO_FILE) }
                File(context.filesDir, ThemePrefs.PORTRAIT_LOCAL).delete()
                File(context.filesDir, ThemePrefs.LANDSCAPE_LOCAL).delete()
                File(context.filesDir, ThemePrefs.PORTRAIT_VIDEO_LOCAL).delete()
                File(context.filesDir, ThemePrefs.LANDSCAPE_VIDEO_LOCAL).delete()
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putString(ThemePrefs.KEY_CHART_METRIC, ChartMetric.DEFAULT.key)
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
                    .putBoolean(ThemePrefs.KEY_PORTRAIT_SET, false)
                    .putBoolean(ThemePrefs.KEY_LANDSCAPE_SET, false)
                    .putString(ThemePrefs.KEY_PORTRAIT_TYPE, BackgroundMediaType.IMAGE.key)
                    .putString(ThemePrefs.KEY_LANDSCAPE_TYPE, BackgroundMediaType.IMAGE.key)
                    .putString(ThemePrefs.KEY_PORTRAIT_VIDEO_CROP, VideoCropRect.DEFAULT.encode())
                    .putString(ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP, VideoCropRect.DEFAULT.encode())
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    chartMetric = ChartMetric.DEFAULT
                    visibleMetrics = SidebarMetric.DEFAULT_ENABLED
                    detailedCoreUsage = false
                    backgroundEnabled = false
                    backgroundOpacity = ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                    hasPortrait = false
                    hasLandscape = false
                    portraitMediaType = BackgroundMediaType.IMAGE
                    landscapeMediaType = BackgroundMediaType.IMAGE
                    portraitVideoFile = null
                    landscapeVideoFile = null
                    portraitVideoCrop = VideoCropRect.DEFAULT
                    landscapeVideoCrop = VideoCropRect.DEFAULT
                    portraitPreview = null
                    landscapePreview = null
                    backgroundRevision = revision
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

    suspend fun resetBackground(): Result<Unit> {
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
                runCatching { service.deleteRemoteFile(ThemePrefs.PORTRAIT_FILE) }
                runCatching { service.deleteRemoteFile(ThemePrefs.LANDSCAPE_FILE) }
                runCatching { service.deleteRemoteFile(ThemePrefs.PORTRAIT_VIDEO_FILE) }
                runCatching { service.deleteRemoteFile(ThemePrefs.LANDSCAPE_VIDEO_FILE) }
                File(context.filesDir, ThemePrefs.PORTRAIT_LOCAL).delete()
                File(context.filesDir, ThemePrefs.LANDSCAPE_LOCAL).delete()
                File(context.filesDir, ThemePrefs.PORTRAIT_VIDEO_LOCAL).delete()
                File(context.filesDir, ThemePrefs.LANDSCAPE_VIDEO_LOCAL).delete()
                val revision = preferences.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0) + 1
                preferences.edit()
                    .putFloat(
                        ThemePrefs.KEY_BACKGROUND_OPACITY,
                        ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                    )
                    .putBoolean(ThemePrefs.KEY_PORTRAIT_SET, false)
                    .putBoolean(ThemePrefs.KEY_LANDSCAPE_SET, false)
                    .putString(ThemePrefs.KEY_PORTRAIT_TYPE, BackgroundMediaType.IMAGE.key)
                    .putString(ThemePrefs.KEY_LANDSCAPE_TYPE, BackgroundMediaType.IMAGE.key)
                    .putString(ThemePrefs.KEY_PORTRAIT_VIDEO_CROP, VideoCropRect.DEFAULT.encode())
                    .putString(ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP, VideoCropRect.DEFAULT.encode())
                    .putInt(ThemePrefs.KEY_BACKGROUND_REVISION, revision)
                    .apply()
                withContext(Dispatchers.Main) {
                    backgroundOpacity = ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                    hasPortrait = false
                    hasLandscape = false
                    portraitMediaType = BackgroundMediaType.IMAGE
                    landscapeMediaType = BackgroundMediaType.IMAGE
                    portraitVideoFile = null
                    landscapeVideoFile = null
                    portraitVideoCrop = VideoCropRect.DEFAULT
                    landscapeVideoCrop = VideoCropRect.DEFAULT
                    portraitPreview = null
                    landscapePreview = null
                    backgroundRevision = revision
                    mirrorLiveConfig(revision)
                    message = localized(context, "已恢复默认背景", "Default background restored")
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
                val scope = try {
                    svc.scope?.contains(TARGET_PACKAGE) == true
                } catch (_: Throwable) {
                    false
                }
                val targets = try {
                    if (svc.apiVersion >= XposedService.API_102) svc.runningTargets else emptyList()
                } catch (_: Throwable) {
                    emptyList()
                }
                val security = targets.filter { it.processName.startsWith(TARGET_PACKAGE) }
                val loaded = security.firstOrNull {
                    it.state == HookedTarget.State.UP_TO_DATE
                } != null
                RuntimeStatus(
                    serviceConnected = true,
                    frameworkName = svc.frameworkName,
                    frameworkVersion = svc.frameworkVersion,
                    scopeEnabled = scope,
                    targetLoaded = loaded,
                    targetProcessCount = security.size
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
    }
}
