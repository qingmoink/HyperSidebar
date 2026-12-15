package com.qingmoink.hypersidebar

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
    const val DEFAULT_BACKGROUND_OPACITY = 0.78f
    const val PORTRAIT_FILE = "sidebar_portrait.jpg"
    const val LANDSCAPE_FILE = "sidebar_landscape.jpg"

    const val PORTRAIT_LOCAL = "crop_portrait.jpg"
    const val LANDSCAPE_LOCAL = "crop_landscape.jpg"
}
