package com.qingmoink.hypersidebar

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Receives real sidebar captures from the module running inside securitycenter.
 * Only the securitycenter process (or this app itself) may write.
 */
class PreviewProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String = "image/png"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!isTrustedCaller()) {
            throw SecurityException("untrusted caller")
        }
        val ctx = context ?: return null
        if (method == METHOD_APPEND_XPOSED_LOGS) {
            val lines = extras?.getStringArrayList(EXTRA_LOG_LINES)
            if (!lines.isNullOrEmpty()) {
                ModuleLogger.appendLinesDirect(ctx, LogChannel.XPOSED, lines)
            }
            return Bundle.EMPTY
        }
        if (method == METHOD_READ_GPU_ROOT) {
            return RootGpuReader.readGpuBundle()
        }
        if (method == METHOD_SET_GPU_FRC_ROOT) {
            val enable = extras?.getBoolean(EXTRA_FRC_ENABLE, false) ?: false
            val platform = extras?.getString(EXTRA_FRC_PLATFORM).orEmpty()
            return RootGpuReader.applyGpuFrcProperties(enable, platform)
        }
        if (method == METHOD_RECORD_FPS_BLOCK) {
            val nextCount = incrementJoyoseFpsBlockCount(ctx)
            return Bundle().apply { putInt(EXTRA_FPS_BLOCK_COUNT, nextCount) }
        }
        if (method == METHOD_REPORT_NATIVE_FEATURES) {
            if (extras != null) {
                val editor = ctx.getSharedPreferences(NATIVE_FEATURES_PREFS, Context.MODE_PRIVATE).edit()
                editor.putString(KEY_NATIVE_FINGERPRINT, android.os.Build.FINGERPRINT)
                for (feature in ExclusiveFeature.entries) {
                    val stateKey = stateKey(feature)
                    if (extras.containsKey(stateKey)) {
                        editor.putInt(stateKey, extras.getInt(stateKey, FeatureSupportState.UNLOCKABLE.code))
                    }
                }
                editor.apply()
            }
            return Bundle.EMPTY
        }
        if (method != METHOD_GET_CONFIG) return null
        val prefs = ctx.getSharedPreferences(CONFIG_PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_SYNCED, false)) return null
        return Bundle().apply {
            putBoolean(ThemePrefs.KEY_ENABLED, prefs.getBoolean(ThemePrefs.KEY_ENABLED, true))
            putString(
                ThemePrefs.KEY_VISIBLE_METRICS,
                prefs.getString(
                    ThemePrefs.KEY_VISIBLE_METRICS,
                    SidebarMetric.encode(SidebarMetric.DEFAULT_ENABLED)
                )
            )
            putBoolean(
                ThemePrefs.KEY_DETAILED_CORE_USAGE,
                prefs.getBoolean(ThemePrefs.KEY_DETAILED_CORE_USAGE, false)
            )
            putString(
                ThemePrefs.KEY_CHART_METRIC,
                prefs.getString(ThemePrefs.KEY_CHART_METRIC, ChartMetric.DEFAULT.key)
            )
            putBoolean(
                ThemePrefs.KEY_HIDE_GAME_HEADER,
                prefs.getBoolean(ThemePrefs.KEY_HIDE_GAME_HEADER, false)
            )
            putString(
                ThemePrefs.KEY_SIDEBAR_MATERIAL,
                prefs.getString(ThemePrefs.KEY_SIDEBAR_MATERIAL, SidebarMaterialStyle.DEFAULT.key)
            )
            putBoolean(
                ThemePrefs.KEY_FULL_DOCK_CAPSULE,
                prefs.getBoolean(ThemePrefs.KEY_FULL_DOCK_CAPSULE, false)
            )
            putBoolean(
                ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK,
                prefs.getBoolean(ThemePrefs.KEY_LANDSCAPE_TWO_COL_DOCK, false)
            )
            putString(
                ThemePrefs.KEY_LOG_LEVEL,
                prefs.getString(ThemePrefs.KEY_LOG_LEVEL, LogOutputLevel.DEFAULT.key)
            )
            for (feature in ExclusiveFeature.entries) {
                putBoolean(
                    feature.prefKey,
                    prefs.getBoolean(feature.prefKey, false)
                )
            }
            putBoolean(
                ThemePrefs.KEY_BACKGROUND_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false)
            )
            val fallbackOpacity = prefs.getFloat(
                ThemePrefs.KEY_BACKGROUND_OPACITY,
                ThemePrefs.DEFAULT_BACKGROUND_OPACITY
            )
            putFloat(ThemePrefs.KEY_BACKGROUND_OPACITY, fallbackOpacity)
            putFloat(
                ThemePrefs.KEY_PORTRAIT_OPACITY,
                prefs.getFloat(ThemePrefs.KEY_PORTRAIT_OPACITY, fallbackOpacity)
            )
            putFloat(
                ThemePrefs.KEY_LANDSCAPE_OPACITY,
                prefs.getFloat(ThemePrefs.KEY_LANDSCAPE_OPACITY, fallbackOpacity)
            )
            putInt(
                ThemePrefs.KEY_BACKGROUND_REVISION,
                prefs.getInt(ThemePrefs.KEY_BACKGROUND_REVISION, 0)
            )
            if (prefs.contains(ThemePrefs.KEY_PORTRAIT_SET)) {
                putBoolean(
                    ThemePrefs.KEY_PORTRAIT_SET,
                    prefs.getBoolean(ThemePrefs.KEY_PORTRAIT_SET, false)
                )
            }
            if (prefs.contains(ThemePrefs.KEY_LANDSCAPE_SET)) {
                putBoolean(
                    ThemePrefs.KEY_LANDSCAPE_SET,
                    prefs.getBoolean(ThemePrefs.KEY_LANDSCAPE_SET, false)
                )
            }
            putString(
                ThemePrefs.KEY_PORTRAIT_TYPE,
                prefs.getString(ThemePrefs.KEY_PORTRAIT_TYPE, BackgroundMediaType.IMAGE.key)
            )
            putString(
                ThemePrefs.KEY_LANDSCAPE_TYPE,
                prefs.getString(ThemePrefs.KEY_LANDSCAPE_TYPE, BackgroundMediaType.IMAGE.key)
            )
            putString(
                ThemePrefs.KEY_PORTRAIT_VIDEO_CROP,
                prefs.getString(ThemePrefs.KEY_PORTRAIT_VIDEO_CROP, VideoCropRect.DEFAULT.encode())
            )
            putString(
                ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP,
                prefs.getString(ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP, VideoCropRect.DEFAULT.encode())
            )
            putString(
                ThemePrefs.KEY_PORTRAIT_GALLERY,
                prefs.getString(ThemePrefs.KEY_PORTRAIT_GALLERY, "")
            )
            putString(
                ThemePrefs.KEY_LANDSCAPE_GALLERY,
                prefs.getString(ThemePrefs.KEY_LANDSCAPE_GALLERY, "")
            )
            putString(
                ThemePrefs.KEY_PORTRAIT_ACTIVE_IMAGE,
                prefs.getString(ThemePrefs.KEY_PORTRAIT_ACTIVE_IMAGE, "")
            )
            putString(
                ThemePrefs.KEY_LANDSCAPE_ACTIVE_IMAGE,
                prefs.getString(ThemePrefs.KEY_LANDSCAPE_ACTIVE_IMAGE, "")
            )
            putBoolean(
                ThemePrefs.KEY_PORTRAIT_SLIDESHOW_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_PORTRAIT_SLIDESHOW_ENABLED, false)
            )
            putBoolean(
                ThemePrefs.KEY_LANDSCAPE_SLIDESHOW_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_LANDSCAPE_SLIDESHOW_ENABLED, false)
            )
            putString(
                ThemePrefs.KEY_PORTRAIT_SLIDESHOW_ORDER,
                prefs.getString(ThemePrefs.KEY_PORTRAIT_SLIDESHOW_ORDER, SlideshowOrder.DEFAULT.key)
            )
            putString(
                ThemePrefs.KEY_LANDSCAPE_SLIDESHOW_ORDER,
                prefs.getString(ThemePrefs.KEY_LANDSCAPE_SLIDESHOW_ORDER, SlideshowOrder.DEFAULT.key)
            )
            putBoolean(
                ThemePrefs.KEY_PORTRAIT_VIDEO_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_PORTRAIT_VIDEO_ENABLED, false)
            )
            putBoolean(
                ThemePrefs.KEY_LANDSCAPE_VIDEO_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_LANDSCAPE_VIDEO_ENABLED, false)
            )
            putBoolean(
                ThemePrefs.KEY_PORTRAIT_VIDEO_SET,
                prefs.getBoolean(ThemePrefs.KEY_PORTRAIT_VIDEO_SET, false)
            )
            putBoolean(
                ThemePrefs.KEY_LANDSCAPE_VIDEO_SET,
                prefs.getBoolean(ThemePrefs.KEY_LANDSCAPE_VIDEO_SET, false)
            )
            putBoolean(
                ThemePrefs.KEY_PORTRAIT_USE_DEFAULT,
                prefs.getBoolean(ThemePrefs.KEY_PORTRAIT_USE_DEFAULT, false)
            )
            putBoolean(
                ThemePrefs.KEY_LANDSCAPE_USE_DEFAULT,
                prefs.getBoolean(ThemePrefs.KEY_LANDSCAPE_USE_DEFAULT, false)
            )
            putString(
                ThemePrefs.KEY_BACKGROUND_SYNC_MODE,
                prefs.getString(ThemePrefs.KEY_BACKGROUND_SYNC_MODE, BackgroundSyncMode.DEFAULT.key)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_RESUME_POSITION,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_RESUME_POSITION, false)
            )
            putFloat(
                ThemePrefs.KEY_VIDEO_PORTRAIT_OPACITY,
                prefs.getFloat(ThemePrefs.KEY_VIDEO_PORTRAIT_OPACITY, ThemePrefs.DEFAULT_BACKGROUND_OPACITY)
            )
            putFloat(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_OPACITY,
                prefs.getFloat(ThemePrefs.KEY_VIDEO_LANDSCAPE_OPACITY, ThemePrefs.DEFAULT_BACKGROUND_OPACITY)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_PORTRAIT_SET,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_PORTRAIT_SET, false)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_SET,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_LANDSCAPE_SET, false)
            )
            putString(
                ThemePrefs.KEY_VIDEO_PORTRAIT_TYPE,
                prefs.getString(ThemePrefs.KEY_VIDEO_PORTRAIT_TYPE, BackgroundMediaType.IMAGE.key)
            )
            putString(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_TYPE,
                prefs.getString(ThemePrefs.KEY_VIDEO_LANDSCAPE_TYPE, BackgroundMediaType.IMAGE.key)
            )
            putString(
                ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_CROP,
                prefs.getString(ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_CROP, VideoCropRect.DEFAULT.encode())
            )
            putString(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_CROP,
                prefs.getString(ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_CROP, VideoCropRect.DEFAULT.encode())
            )
            putString(
                ThemePrefs.KEY_VIDEO_PORTRAIT_GALLERY,
                prefs.getString(ThemePrefs.KEY_VIDEO_PORTRAIT_GALLERY, "")
            )
            putString(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_GALLERY,
                prefs.getString(ThemePrefs.KEY_VIDEO_LANDSCAPE_GALLERY, "")
            )
            putString(
                ThemePrefs.KEY_VIDEO_PORTRAIT_ACTIVE_IMAGE,
                prefs.getString(ThemePrefs.KEY_VIDEO_PORTRAIT_ACTIVE_IMAGE, "")
            )
            putString(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_ACTIVE_IMAGE,
                prefs.getString(ThemePrefs.KEY_VIDEO_LANDSCAPE_ACTIVE_IMAGE, "")
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_PORTRAIT_SLIDESHOW_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_PORTRAIT_SLIDESHOW_ENABLED, false)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_SLIDESHOW_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_LANDSCAPE_SLIDESHOW_ENABLED, false)
            )
            putString(
                ThemePrefs.KEY_VIDEO_PORTRAIT_SLIDESHOW_ORDER,
                prefs.getString(ThemePrefs.KEY_VIDEO_PORTRAIT_SLIDESHOW_ORDER, SlideshowOrder.DEFAULT.key)
            )
            putString(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_SLIDESHOW_ORDER,
                prefs.getString(ThemePrefs.KEY_VIDEO_LANDSCAPE_SLIDESHOW_ORDER, SlideshowOrder.DEFAULT.key)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_ENABLED, false)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_ENABLED, false)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_SET,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_SET, false)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_SET,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_SET, false)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_PORTRAIT_USE_DEFAULT,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_PORTRAIT_USE_DEFAULT, false)
            )
            putBoolean(
                ThemePrefs.KEY_VIDEO_LANDSCAPE_USE_DEFAULT,
                prefs.getBoolean(ThemePrefs.KEY_VIDEO_LANDSCAPE_USE_DEFAULT, false)
            )
            putString(
                ThemePrefs.KEY_STYLE_MODE,
                prefs.getString(ThemePrefs.KEY_STYLE_MODE, SidebarStyleMode.DEFAULT_MODE.key)
            )
            putBoolean(
                ThemePrefs.KEY_STYLE_VIDEO_REALTIME,
                prefs.getBoolean(ThemePrefs.KEY_STYLE_VIDEO_REALTIME, true)
            )
            putBoolean(
                ThemePrefs.KEY_STYLE_CONTRAST_BOOST,
                prefs.getBoolean(ThemePrefs.KEY_STYLE_CONTRAST_BOOST, true)
            )
            putInt(
                ThemePrefs.KEY_STYLE_TEXT_COLOR,
                prefs.getInt(ThemePrefs.KEY_STYLE_TEXT_COLOR, ThemePrefs.DEFAULT_STYLE_TEXT_COLOR)
            )
            putInt(
                ThemePrefs.KEY_STYLE_SUBTEXT_COLOR,
                prefs.getInt(ThemePrefs.KEY_STYLE_SUBTEXT_COLOR, ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR)
            )
            putInt(
                ThemePrefs.KEY_STYLE_ICON_COLOR,
                prefs.getInt(ThemePrefs.KEY_STYLE_ICON_COLOR, ThemePrefs.DEFAULT_STYLE_ICON_COLOR)
            )
            putInt(
                ThemePrefs.KEY_STYLE_ACCENT_COLOR,
                prefs.getInt(ThemePrefs.KEY_STYLE_ACCENT_COLOR, ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR)
            )
            putBoolean(
                ThemePrefs.KEY_CUSTOM_FONT_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_CUSTOM_FONT_ENABLED, false)
            )
            putString(
                ThemePrefs.KEY_CUSTOM_FONT_NAME,
                prefs.getString(ThemePrefs.KEY_CUSTOM_FONT_NAME, "")
            )
            putInt(
                ThemePrefs.KEY_STYLE_REVISION,
                prefs.getInt(ThemePrefs.KEY_STYLE_REVISION, 0)
            )
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (!isTrustedCaller()) {
            throw SecurityException("untrusted caller")
        }
        val rawKind = uri.lastPathSegment ?: throw FileNotFoundException("missing preview kind")
        val kind = rawKind.removeSuffix("_default")
        if (kind !in setOf("portrait", "landscape", "video_portrait", "video_landscape")) {
            throw FileNotFoundException("unsupported sidebar preview")
        }
        val ctx = context ?: throw FileNotFoundException("no context")
        val width = uri.getQueryParameter("w")?.toIntOrNull() ?: 0
        val height = uri.getQueryParameter("h")?.toIntOrNull() ?: 0
        val density = uri.getQueryParameter("density")?.toFloatOrNull() ?: 0f
        if (width <= 0 || height <= 0 || density <= 0f) {
            throw FileNotFoundException("invalid sidebar preview size")
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("width_$kind", width)
            .putInt("height_$kind", height)
            .putFloat("density_$kind", density)
            .apply()

        val file = previewFile(ctx, rawKind)
        file.parentFile?.mkdirs()
        return ParcelFileDescriptor.open(
            file,
            ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_WRITE_ONLY or
                ParcelFileDescriptor.MODE_TRUNCATE
        )
    }

    private fun isTrustedCaller(): Boolean {
        val ctx = context ?: return false
        val caller = Binder.getCallingUid()
        if (caller == ctx.applicationInfo.uid || caller == android.os.Process.SYSTEM_UID) {
            return true
        }
        val pm = ctx.packageManager
        for (pkg in arrayOf(
            "com.miui.securitycenter",
            "com.miui.securityadd",
            "com.xiaomi.joyose",
            "com.android.phone"
        )) {
            val uid = runCatching { pm.getPackageUid(pkg, 0) }.getOrNull()
            if (uid != null && caller == uid) return true
        }
        return false
    }

    companion object {
        const val AUTHORITY = "com.qingmoink.hypersidebar.previews"
        const val PREFS = "captured_sidebar_meta"
        const val CONFIG_PREFS = "live_module_config"
        const val NATIVE_FEATURES_PREFS = "host_native_features"
        const val JOYOSE_FPS_STATS_PREFS = "joyose_fps_stats"
        const val KEY_FPS_BLOCKED_COUNT = "blocked_count"
        const val KEY_NATIVE_FINGERPRINT = "_fingerprint"
        const val METHOD_GET_CONFIG = "get_config"
        const val METHOD_APPEND_XPOSED_LOGS = "append_xposed_logs"
        const val METHOD_REPORT_NATIVE_FEATURES = "report_native_features"
        const val METHOD_READ_GPU_ROOT = "read_gpu_root"
        const val METHOD_SET_GPU_FRC_ROOT = "set_gpu_frc_root"
        const val METHOD_RECORD_FPS_BLOCK = "record_fps_block"
        const val EXTRA_FPS_BLOCK_COUNT = "fps_block_count"
        const val EXTRA_LOG_LINES = "log_lines"
        const val EXTRA_GPU_OK = "gpu_ok"
        const val EXTRA_GPU_PERCENT = "gpu_percent"
        const val EXTRA_GPU_SOURCE = "gpu_source"
        const val EXTRA_GPU_DIAG = "gpu_diag"
        const val EXTRA_GPU_PERMANENT_FAIL = "gpu_perm_fail"
        const val EXTRA_FRC_ENABLE = "frc_enable"
        const val EXTRA_FRC_PLATFORM = "frc_platform"
        const val EXTRA_FRC_OK = "frc_ok"
        const val EXTRA_FRC_DIAG = "frc_diag"
        const val KEY_SYNCED = "_synced"
        const val CAPTURE_DIR = "captured"
        val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY")

        fun previewFile(context: Context, kind: String): File =
            File(File(context.filesDir, CAPTURE_DIR), "sidebar_$kind.png")

        internal fun stateKey(feature: ExclusiveFeature): String = "state_${feature.prefKey}"

        private val fpsBlockLock = Any()

        internal fun readJoyoseFpsBlockCount(context: Context): Int = synchronized(fpsBlockLock) {
            context.getSharedPreferences(JOYOSE_FPS_STATS_PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_FPS_BLOCKED_COUNT, 0)
                .coerceAtLeast(0)
        }

        internal fun incrementJoyoseFpsBlockCount(context: Context): Int = synchronized(fpsBlockLock) {
            val prefs = context.getSharedPreferences(JOYOSE_FPS_STATS_PREFS, Context.MODE_PRIVATE)
            val next = prefs.getInt(KEY_FPS_BLOCKED_COUNT, 0).coerceAtLeast(0) + 1
            prefs.edit().putInt(KEY_FPS_BLOCKED_COUNT, next).apply()
            next
        }

        internal fun readHostFeatureStates(context: Context): Map<ExclusiveFeature, FeatureSupportState>? {
            val prefs = context.getSharedPreferences(NATIVE_FEATURES_PREFS, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_NATIVE_FINGERPRINT, null) != android.os.Build.FINGERPRINT) {
                return null
            }
            val result = LinkedHashMap<ExclusiveFeature, FeatureSupportState>()
            for (feature in ExclusiveFeature.entries) {
                val key = stateKey(feature)
                if (prefs.contains(key)) {
                    result[feature] = FeatureSupportState.fromCode(
                        prefs.getInt(key, FeatureSupportState.UNLOCKABLE.code)
                    )
                }
            }
            return result.takeIf { it.isNotEmpty() }
        }
    }
}
