package com.qingmoink.hypersidebar.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

internal enum class AppLanguage(
    val labelZh: String,
    val labelEn: String
) {
    System("跟随系统", "Follow system"),
    Chinese("简体中文", "简体中文"),
    English("English", "English");

    fun label(english: Boolean): String = if (english) labelEn else labelZh
}

internal object AppLanguagePrefs {
    private const val NAME = "perf_language"
    private const val KEY = "language"

    fun load(context: Context): AppLanguage {
        val value = runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull()
        return AppLanguage.entries.firstOrNull { it.name == value } ?: AppLanguage.System
    }

    fun save(context: Context, language: AppLanguage) {
        runCatching {
            context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY, language.name)
                .apply()
        }
    }
}

internal val LocalAppEnglish = compositionLocalOf { false }

@Composable
internal fun tr(zh: String, en: String): String =
    if (LocalAppEnglish.current) en else zh

internal fun resolveEnglish(context: Context, language: AppLanguage): Boolean =
    when (language) {
        AppLanguage.English -> true
        AppLanguage.Chinese -> false
        AppLanguage.System ->
            !context.resources.configuration.locales[0].language.startsWith("zh")
    }

internal fun localized(context: Context, zh: String, en: String): String =
    if (resolveEnglish(context, AppLanguagePrefs.load(context))) en else zh
