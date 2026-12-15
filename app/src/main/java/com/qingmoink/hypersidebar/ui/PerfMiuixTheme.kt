package com.qingmoink.hypersidebar.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
internal fun PerfMiuixTheme(
    mode: AppThemeMode = AppThemeMode.System,
    content: @Composable () -> Unit
) {
    val controller = remember(mode) {
        ThemeController(
            colorSchemeMode = when (mode) {
                AppThemeMode.System -> ColorSchemeMode.System
                AppThemeMode.Light -> ColorSchemeMode.Light
                AppThemeMode.Dark -> ColorSchemeMode.Dark
            }
        )
    }
    MiuixTheme(controller = controller, content = content)
}
