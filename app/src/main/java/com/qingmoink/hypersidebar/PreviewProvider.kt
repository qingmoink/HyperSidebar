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
            putString(
                ThemePrefs.KEY_LOG_LEVEL,
                prefs.getString(ThemePrefs.KEY_LOG_LEVEL, LogOutputLevel.DEFAULT.key)
            )
            putBoolean(
                ThemePrefs.KEY_BACKGROUND_ENABLED,
                prefs.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false)
            )
            putFloat(
                ThemePrefs.KEY_BACKGROUND_OPACITY,
                prefs.getFloat(
                    ThemePrefs.KEY_BACKGROUND_OPACITY,
                    ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                )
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
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (!isTrustedCaller()) {
            throw SecurityException("untrusted caller")
        }
        val rawKind = uri.lastPathSegment ?: throw FileNotFoundException("missing preview kind")
        val kind = rawKind.removeSuffix("_default")
        if (kind != "portrait" && kind != "landscape") {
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
        if (caller == ctx.applicationInfo.uid) return true
        val securityUid = runCatching {
            ctx.packageManager.getPackageUid("com.miui.securitycenter", 0)
        }.getOrNull()
        return securityUid != null && caller == securityUid
    }

    companion object {
        const val AUTHORITY = "com.qingmoink.hypersidebar.previews"
        const val PREFS = "captured_sidebar_meta"
        const val CONFIG_PREFS = "live_module_config"
        const val METHOD_GET_CONFIG = "get_config"
        const val METHOD_APPEND_XPOSED_LOGS = "append_xposed_logs"
        const val EXTRA_LOG_LINES = "log_lines"
        const val KEY_SYNCED = "_synced"
        const val CAPTURE_DIR = "captured"
        val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY")

        fun previewFile(context: Context, kind: String): File =
            File(File(context.filesDir, CAPTURE_DIR), "sidebar_$kind.png")
    }
}
