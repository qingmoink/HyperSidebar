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

internal enum class NavBarStyle(
    val labelZh: String,
    val labelEn: String
) {
    Standard("标准底栏", "Standard"),
    Floating("悬浮底栏", "Floating");

    fun label(english: Boolean): String = if (english) labelEn else labelZh
}

internal enum class NavBarLabelMode(
    val labelZh: String,
    val labelEn: String
) {
    IconAndText("图标和文本", "Icon and text"),
    IconOnly("仅图标", "Icon only"),
    TextOnly("仅文字", "Text only");

    fun label(english: Boolean): String = if (english) labelEn else labelZh
}

internal enum class BarMaterialStyle(
    val labelZh: String,
    val labelEn: String
) {
    LightFrosted("轻透磨砂", "Light frosted"),
    SoftGlass("柔光玻璃", "Soft glass"),
    LiquidGlass("液态玻璃", "Liquid glass");

    fun label(english: Boolean): String = if (english) labelEn else labelZh
}

internal object AppThemePrefs {
    private const val NAME = "perf_theme_ui"
    private const val KEY = "theme_mode"
    private const val KEY_PREDICTIVE_BACK = "predictive_back_enabled"
    private const val KEY_NAV_BAR_STYLE = "nav_bar_style"
    private const val KEY_NAV_BAR_LABEL_MODE = "nav_bar_label_mode"
    private const val KEY_BLUR_ENABLED = "bar_blur_enabled"
    private const val KEY_BAR_MATERIAL = "bar_material_style"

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

    fun loadPredictiveBack(context: Context): Boolean {
        return runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_PREDICTIVE_BACK, true)
        }.getOrDefault(true)
    }

    fun savePredictiveBack(context: Context, enabled: Boolean) {
        runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PREDICTIVE_BACK, enabled)
                .apply()
        }
    }

    fun loadNavBarStyle(context: Context): NavBarStyle {
        val value = runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .getString(KEY_NAV_BAR_STYLE, null)
        }.getOrNull()
        return NavBarStyle.entries.firstOrNull { it.name == value } ?: NavBarStyle.Standard
    }

    fun saveNavBarStyle(context: Context, style: NavBarStyle) {
        runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_NAV_BAR_STYLE, style.name)
                .apply()
        }
    }

    fun loadNavBarLabelMode(context: Context): NavBarLabelMode {
        val value = runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .getString(KEY_NAV_BAR_LABEL_MODE, null)
        }.getOrNull()
        return NavBarLabelMode.entries.firstOrNull { it.name == value } ?: NavBarLabelMode.IconAndText
    }

    fun saveNavBarLabelMode(context: Context, mode: NavBarLabelMode) {
        runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_NAV_BAR_LABEL_MODE, mode.name)
                .apply()
        }
    }

    fun loadBlurEnabled(context: Context): Boolean {
        return runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_BLUR_ENABLED, false)
        }.getOrDefault(false)
    }

    fun saveBlurEnabled(context: Context, enabled: Boolean) {
        runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_BLUR_ENABLED, enabled)
                .apply()
        }
    }

    fun loadBarMaterial(context: Context): BarMaterialStyle {
        val value = runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .getString(KEY_BAR_MATERIAL, null)
        }.getOrNull()
        return BarMaterialStyle.entries.firstOrNull { it.name == value } ?: BarMaterialStyle.LightFrosted
    }

    fun saveBarMaterial(context: Context, style: BarMaterialStyle) {
        runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_BAR_MATERIAL, style.name)
                .apply()
        }
    }
}
