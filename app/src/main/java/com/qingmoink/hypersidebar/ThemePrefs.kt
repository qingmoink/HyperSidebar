package com.qingmoink.hypersidebar

import android.graphics.Matrix

internal enum class SidebarMetric(val key: String) {
    CPU("cpu"),
    MEMORY("memory"),
    GPU("gpu"),
    FAN("fan"),
    SOC_TEMP("soc_temp"),
    BATTERY_TEMP("battery_temp"),
    CHARGE_POWER("charge_power");

    companion object {
        val DEFAULT_ENABLED: Set<SidebarMetric> = linkedSetOf(CPU, MEMORY, GPU, FAN)

        fun parse(raw: String?): Set<SidebarMetric> {
            if (raw == null) return DEFAULT_ENABLED
            if (raw.isBlank()) return emptySet()
            val byKey = entries.associateBy { it.key }
            val result = LinkedHashSet<SidebarMetric>()
            for (token in raw.split(',')) {
                byKey[token.trim()]?.let { result.add(it) }
            }
            return result
        }

        fun encode(selected: Set<SidebarMetric>): String {
            return entries.filter { it in selected }.joinToString(",") { it.key }
        }
    }
}

internal enum class ChartMetric(val key: String) {
    FPS("fps"),
    SOC_TEMP("soc_temp"),
    BATTERY_TEMP("battery_temp"),
    CHARGE_POWER("charge_power"),
    FAN_RPM("fan_rpm"),
    PING("ping");

    companion object {
        val DEFAULT: ChartMetric = FPS

        fun parse(raw: String?): ChartMetric {
            return entries.firstOrNull { it.key == raw?.trim() } ?: DEFAULT
        }
    }
}

internal enum class LogOutputLevel(
    val key: String,
    val priority: Int
) {
    NORMAL("normal", 1),
    OFF("off", 5);

    companion object {
        val DEFAULT: LogOutputLevel = NORMAL

        fun parse(raw: String?): LogOutputLevel {
            return when (raw?.trim()?.lowercase()) {
                "off", "disabled", "none" -> OFF
                else -> NORMAL
            }
        }
    }
}

internal enum class BackgroundMediaType(val key: String) {
    IMAGE("image"),
    VIDEO("video");

    companion object {
        fun parse(raw: String?): BackgroundMediaType {
            return entries.firstOrNull { it.key == raw?.trim() } ?: IMAGE
        }
    }
}

internal data class VideoCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun encode(): String = "$left,$top,$right,$bottom"

    /**
     * Builds a TextureView transform matrix that frames the normalized crop
     * rectangle `[left..right] × [top..bottom]` to cover `viewWidth × viewHeight`
     * without distorting the video's aspect ratio or leaving black edges.
     */
    fun buildTextureMatrix(
        viewWidth: Int,
        viewHeight: Int,
        videoWidth: Int,
        videoHeight: Int
    ): Matrix {
        val matrix = Matrix()
        if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) {
            return matrix
        }
        val cropW = (right - left).coerceIn(0.01f, 1f)
        val cropH = (bottom - top).coerceIn(0.01f, 1f)
        val cx = ((left + right) * 0.5f).coerceIn(0f, 1f)
        val cy = ((top + bottom) * 0.5f).coerceIn(0f, 1f)

        val subW = cropW * videoWidth
        val subH = cropH * videoHeight
        val coverScale = maxOf(viewWidth / subW, viewHeight / subH)
        val dispW = videoWidth * coverScale
        val dispH = videoHeight * coverScale

        val sx = dispW / viewWidth
        val sy = dispH / viewHeight
        val minTx = (viewWidth - dispW).coerceAtMost(0f)
        val minTy = (viewHeight - dispH).coerceAtMost(0f)
        val tx = (viewWidth * 0.5f - cx * dispW).coerceIn(minTx, 0f)
        val ty = (viewHeight * 0.5f - cy * dispH).coerceIn(minTy, 0f)

        matrix.setScale(sx, sy)
        matrix.postTranslate(tx, ty)
        return matrix
    }

    companion object {
        val DEFAULT = VideoCropRect(0f, 0f, 1f, 1f)

        fun parse(raw: String?): VideoCropRect {
            if (raw.isNullOrBlank()) return DEFAULT
            val parts = raw.split(',')
            if (parts.size != 4) return DEFAULT
            val l = parts[0].trim().toFloatOrNull() ?: return DEFAULT
            val t = parts[1].trim().toFloatOrNull() ?: return DEFAULT
            val r = parts[2].trim().toFloatOrNull() ?: return DEFAULT
            val b = parts[3].trim().toFloatOrNull() ?: return DEFAULT
            if (!l.isFinite() || !t.isFinite() || !r.isFinite() || !b.isFinite()) return DEFAULT
            val cl = l.coerceIn(0f, 0.99f)
            val ct = t.coerceIn(0f, 0.99f)
            val cr = r.coerceIn(cl + 0.01f, 1f)
            val cb = b.coerceIn(ct + 0.01f, 1f)
            return VideoCropRect(cl, ct, cr, cb)
        }
    }
}

/**
 * Remote preferences shared by the module app and the securitycenter host
 * process through libxposed's remote preferences API.
 */
internal object ThemePrefs {
    const val GROUP = "perf-theme"

    const val KEY_ENABLED = "enabled"
    const val KEY_BACKGROUND_ENABLED = "background_enabled"
    const val KEY_BACKGROUND_OPACITY = "background_opacity"
    const val KEY_BACKGROUND_REVISION = "background_revision"
    const val KEY_PORTRAIT_SET = "portrait_set"
    const val KEY_LANDSCAPE_SET = "landscape_set"
    const val KEY_PORTRAIT_TYPE = "portrait_type"
    const val KEY_LANDSCAPE_TYPE = "landscape_type"
    const val KEY_PORTRAIT_VIDEO_CROP = "portrait_video_crop"
    const val KEY_LANDSCAPE_VIDEO_CROP = "landscape_video_crop"
    const val KEY_VISIBLE_METRICS = "visible_metrics"
    const val KEY_DETAILED_CORE_USAGE = "detailed_core_usage"
    const val KEY_CHART_METRIC = "chart_metric"
    const val KEY_LOG_LEVEL = "log_level"
    const val DEFAULT_BACKGROUND_OPACITY = 0.78f
    const val PORTRAIT_FILE = "sidebar_portrait.jpg"
    const val LANDSCAPE_FILE = "sidebar_landscape.jpg"
    const val PORTRAIT_VIDEO_FILE = "sidebar_portrait.mp4"
    const val LANDSCAPE_VIDEO_FILE = "sidebar_landscape.mp4"

    const val PORTRAIT_LOCAL = "crop_portrait.jpg"
    const val LANDSCAPE_LOCAL = "crop_landscape.jpg"
    const val PORTRAIT_VIDEO_LOCAL = "bg_portrait.mp4"
    const val LANDSCAPE_VIDEO_LOCAL = "bg_landscape.mp4"

    const val MAX_VIDEO_BYTES = 50L * 1024L * 1024L
}
