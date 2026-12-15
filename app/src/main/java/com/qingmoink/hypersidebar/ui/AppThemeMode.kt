package com.qingmoink.hypersidebar.ui

import android.content.Context

internal enum class AppThemeMode(
    val labelZh: String,
    val labelEn: String
) {
    System("跟随系统", "Follow system"),
    Light("浅色模式", "Light mode"),
    Dark("深色模式", "Dark mode");

    fun label(english: Boolean): String = if (english) labelEn else labelZh
}

internal object AppThemePrefs {
    private const val NAME = "perf_theme_ui"
    private const val KEY = "theme_mode"

    fun load(context: Context): AppThemeMode {
        val value = runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull()
        return AppThemeMode.entries.firstOrNull { it.name == value } ?: AppThemeMode.System
    }

    fun save(context: Context, mode: AppThemeMode) {
        runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY, mode.name)
                .apply()
        }
    }
}
