package com.qingmoink.hypersidebar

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
    const val KEY_VISIBLE_METRICS = "visible_metrics"
    const val KEY_DETAILED_CORE_USAGE = "detailed_core_usage"
    const val KEY_CHART_METRIC = "chart_metric"
    const val DEFAULT_BACKGROUND_OPACITY = 0.78f
    const val PORTRAIT_FILE = "sidebar_portrait.jpg"
    const val LANDSCAPE_FILE = "sidebar_landscape.jpg"

    const val PORTRAIT_LOCAL = "crop_portrait.jpg"
    const val LANDSCAPE_LOCAL = "crop_landscape.jpg"
}
