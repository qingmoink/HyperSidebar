package com.qingmoink.hypersidebar

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingmoink.hypersidebar.ui.AppController
import com.qingmoink.hypersidebar.ui.AppDropdownPreference
import com.qingmoink.hypersidebar.ui.BackgroundKind
import com.qingmoink.hypersidebar.ui.BarBlurTarget
import com.qingmoink.hypersidebar.ui.LocalBarBlurEnabled
import com.qingmoink.hypersidebar.ui.LocalPopupBackdrop
import com.qingmoink.hypersidebar.ui.barBackdropSource
import com.qingmoink.hypersidebar.ui.barBlurModifier
import com.qingmoink.hypersidebar.ui.rememberBarBackdrop
import com.qingmoink.hypersidebar.ui.tr
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.window.WindowDialog
import kotlin.math.roundToInt

private enum class ColorEditTarget {
    PRIMARY_TEXT,
    SECONDARY_TEXT,
    ICON_NORMAL,
    ICON_ACTIVE
}

private data class ColorStylePreset(
    val zh: String,
    val en: String,
    val primaryText: Int,
    val secondaryText: Int,
    val iconNormal: Int,
    val iconActive: Int,
    val swatchColor: Int
)

private val COLOR_STYLE_PRESETS = listOf(
    ColorStylePreset(
        zh = "亮图深字",
        en = "Dark ink",
        primaryText = 0xED12151C.toInt(),
        secondaryText = 0xB82A303D.toInt(),
        iconNormal = 0xE6181C26.toInt(),
        iconActive = 0xFF1A6BFF.toInt(),
        swatchColor = 0xFF181C26.toInt()
    ),
    ColorStylePreset(
        zh = "暗图白字",
        en = "Crisp white",
        primaryText = 0xF7FFFFFF.toInt(),
        secondaryText = 0xBFE2E6EC.toInt(),
        iconNormal = 0xF2FFFFFF.toInt(),
        iconActive = 0xFF3A8BFF.toInt(),
        swatchColor = 0xFFF5F7FA.toInt()
    ),
    ColorStylePreset(
        zh = "冰川蓝",
        en = "Glacier",
        primaryText = 0xFFEAF6FF.toInt(),
        secondaryText = 0xB8A6D4FF.toInt(),
        iconNormal = 0xFFD9EEFF.toInt(),
        iconActive = 0xFF3CC7FF.toInt(),
        swatchColor = 0xFF3CC7FF.toInt()
    ),
    ColorStylePreset(
        zh = "樱花粉",
        en = "Sakura",
        primaryText = 0xFFFFF0F5.toInt(),
        secondaryText = 0xC4FFD1E1.toInt(),
        iconNormal = 0xFFFFE4EE.toInt(),
        iconActive = 0xFFFF6B9E.toInt(),
        swatchColor = 0xFFFF6B9E.toInt()
    ),
    ColorStylePreset(
        zh = "暗金",
        en = "Amber gold",
        primaryText = 0xFFFFF7E6.toInt(),
        secondaryText = 0xC0F5D89A.toInt(),
        iconNormal = 0xFFFFECC4.toInt(),
        iconActive = 0xFFFFB733.toInt(),
        swatchColor = 0xFFFFB733.toInt()
    )
)

private val DIALOG_COLOR_SWATCHES = listOf(
    0xFFFFFFFF.toInt(),
    0xFFD8DEE8.toInt(),
    0xFF8C96A8.toInt(),
    0xFF232834.toInt(),
    0xFF12151C.toInt(),
    0xFF3A8BFF.toInt(),
    0xFF00C2FF.toInt(),
    0xFF2CD4A4.toInt(),
    0xFFFFB733.toInt(),
    0xFFFF6B35.toInt(),
    0xFFFF4D6A.toInt(),
    0xFFFF6B9E.toInt(),
    0xFFA46BFF.toInt(),
    0xFF6878FF.toInt()
)

@Composable
internal fun SidebarStylePage(
    controller: AppController,
    cardColors: CardColors,
    darkUi: Boolean,
    onBack: () -> Unit,
    onRestartClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val canEdit = controller.service != null
    val scrollBehavior = MiuixScrollBehavior()
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)

    var colorDialogTarget by remember { mutableStateOf<ColorEditTarget?>(null) }
    var showClearFontDialog by remember { mutableStateOf(false) }
    var showResetStyleDialog by remember { mutableStateOf(false) }

    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                controller.importCustomFont(uri)
            }
        }
    }

    val modeItems = listOf(
        tr("原厂默认", "Stock default"),
        tr("自动动态取色", "Auto dynamic colors"),
        tr("手动自定义", "Custom colors")
    )
    val selectedModeIndex = when (controller.sidebarStyleMode) {
        SidebarStyleMode.DEFAULT -> 0
        SidebarStyleMode.DYNAMIC -> 1
        SidebarStyleMode.CUSTOM -> 2
    }

    val destructiveBg = if (darkUi) Color(0xFF472426) else Color(0xFFFCE4E4)
    val destructiveFg = if (darkUi) Color(0xFFFF6B6B) else Color(0xFFD93025)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = tr("侧边栏文字与图标样式", "Sidebar text & icon style"),
                modifier = barBlurModifier(
                    backdrop = topBackdrop,
                    dark = darkUi,
                    target = BarBlurTarget.TopBar
                ),
                color = if (topBackdrop != null) {
                    Color.Transparent
                } else {
                    MiuixTheme.colorScheme.surface
                },
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = tr("返回", "Back"),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRestartClick) {
                        Icon(
                            imageVector = MiuixIcons.Refresh,
                            contentDescription = tr("重启作用域", "Restart scope"),
                            tint = MiuixTheme.colorScheme.onSurface
                        )
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .barBackdropSource(topBackdrop)
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .navigationBarsPadding(),
            contentPadding = innerPadding,
            overscrollEffect = null
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    SidebarStyleLivePreviewCard(
                        controller = controller,
                        cardColors = cardColors,
                        darkUi = darkUi
                    )

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("配色模式", "Color mode"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalPopupBackdrop provides topBackdrop
                        ) {
                            AppDropdownPreference(
                                title = tr("文字与图标颜色", "Text & icon colors"),
                                items = modeItems,
                                selectedIndex = selectedModeIndex,
                                onSelectedIndexChange = { idx ->
                                    val next = when (idx) {
                                        1 -> SidebarStyleMode.DYNAMIC
                                        2 -> SidebarStyleMode.CUSTOM
                                        else -> SidebarStyleMode.DEFAULT
                                    }
                                    controller.updateSidebarStyleMode(next)
                                },
                                enabled = canEdit
                            )
                        }
                        if (controller.sidebarStyleMode == SidebarStyleMode.DYNAMIC) {
                            SwitchPreference(
                                checked = controller.styleVideoRealtime,
                                onCheckedChange = { controller.updateStyleVideoRealtime(it) },
                                title = tr("视频背景实时跟随取色", "Real-time video color tracking"),
                                summary = tr(
                                    "侧边栏打开时随视频画面明暗自动平滑变色",
                                    "Smoothly adapt colors while a video background plays"
                                ),
                                enabled = canEdit
                            )
                            SwitchPreference(
                                checked = controller.styleContrastBoost,
                                onCheckedChange = { controller.updateStyleContrastBoost(it) },
                                title = tr("复杂背景清晰度增强", "Busy-background contrast boost"),
                                summary = tr(
                                    "背景明暗反差较大时自动添加柔和对比阴影",
                                    "Add subtle contrast shadows on high-contrast backgrounds"
                                ),
                                enabled = canEdit
                            )
                        } else if (controller.sidebarStyleMode == SidebarStyleMode.CUSTOM) {
                            SwitchPreference(
                                checked = controller.styleContrastBoost,
                                onCheckedChange = { controller.updateStyleContrastBoost(it) },
                                title = tr("文字对比度阴影", "Text contrast shadow"),
                                summary = tr(
                                    "为文字添加柔和投影，提高复杂背景可读性",
                                    "Add soft text shadow for better legibility"
                                ),
                                enabled = canEdit
                            )
                        }
                    }

                    if (controller.sidebarStyleMode == SidebarStyleMode.CUSTOM) {
                        Spacer(Modifier.height(12.dp))
                        SmallTitle(
                            text = tr("自定义配色", "Custom colors"),
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                        )
                        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    text = tr("快捷预设", "Quick presets"),
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                                Spacer(Modifier.height(8.dp))
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(COLOR_STYLE_PRESETS) { preset ->
                                        val pillBg = if (darkUi) Color(0xFF2B2E36) else Color(0xFFF0F2F6)
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(pillBg)
                                                .clickable(enabled = canEdit) {
                                                    controller.updateCustomColors(
                                                        textColor = preset.primaryText,
                                                        subtextColor = preset.secondaryText,
                                                        iconColor = preset.iconNormal,
                                                        accentColor = preset.iconActive
                                                    )
                                                }
                                                .padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(preset.swatchColor))
                                                    .border(
                                                        1.dp,
                                                        Color.Gray.copy(alpha = 0.45f),
                                                        CircleShape
                                                    )
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = tr(preset.zh, preset.en),
                                                fontSize = 12.5.sp,
                                                color = MiuixTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                            ColorPickerRow(
                                title = tr("主文字颜色", "Primary text color"),
                                colorInt = controller.styleTextColor,
                                enabled = canEdit,
                                onClick = { colorDialogTarget = ColorEditTarget.PRIMARY_TEXT }
                            )
                            ColorPickerRow(
                                title = tr("次要文字颜色", "Secondary text color"),
                                colorInt = controller.styleSubtextColor,
                                enabled = canEdit,
                                onClick = { colorDialogTarget = ColorEditTarget.SECONDARY_TEXT }
                            )
                            ColorPickerRow(
                                title = tr("默认图标颜色", "Default icon color"),
                                colorInt = controller.styleIconColor,
                                enabled = canEdit,
                                onClick = { colorDialogTarget = ColorEditTarget.ICON_NORMAL }
                            )
                            ColorPickerRow(
                                title = tr("激活高亮颜色", "Active accent color"),
                                colorInt = controller.styleAccentColor,
                                enabled = canEdit,
                                onClick = { colorDialogTarget = ColorEditTarget.ICON_ACTIVE }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("自定义字体", "Custom font"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        val hasFont = controller.customFontName.isNotEmpty() &&
                            controller.customFontTypeface != null
                        SwitchPreference(
                            checked = controller.customFontEnabled && hasFont,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable && !hasFont) {
                                    fontPickerLauncher.launch(arrayOf("*/*"))
                                } else {
                                    controller.updateCustomFontEnabled(wantEnable)
                                }
                            },
                            title = tr("启用自定义字体", "Enable custom font"),
                            summary = if (hasFont) {
                                controller.customFontName
                            } else {
                                tr("尚未导入字体文件", "No font imported yet")
                            },
                            enabled = canEdit
                        )
                        ArrowPreference(
                            title = tr("导入字体文件", "Import font file"),
                            summary = tr("支持 .ttf / .otf 格式（≤ 32 MB）", "Supports .ttf / .otf (≤ 32 MB)"),
                            startAction = {
                                Icon(
                                    imageVector = MiuixIcons.Folder,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .size(22.dp)
                                )
                            },
                            onClick = { fontPickerLauncher.launch(arrayOf("*/*")) },
                            enabled = canEdit
                        )
                        if (hasFont) {
                            ArrowPreference(
                                title = tr("清除已导入字体", "Clear imported font"),
                                summary = controller.customFontName,
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Delete,
                                        contentDescription = null,
                                        tint = destructiveFg,
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .size(22.dp)
                                    )
                                },
                                onClick = { showClearFontDialog = true },
                                enabled = canEdit
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    val canResetStyle = canEdit && controller.hasAnyCustomStyleChanges()
                    Button(
                        onClick = { showResetStyleDialog = true },
                        enabled = canResetStyle,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            color = if (canResetStyle) destructiveBg else MiuixTheme.colorScheme.secondaryContainer,
                            contentColor = if (canResetStyle) destructiveFg else MiuixTheme.colorScheme.disabledOnSecondaryVariant
                        )
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Reset,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(tr("恢复默认样式", "Restore default style"))
                    }

                    Text(
                        text = tr(
                            "文字、图标颜色与自定义字体同时作用于游戏侧边栏与视频侧边栏；自动动态取色会结合背景不透明度实时计算可读亮度。",
                            "Colors and custom fonts apply to both Game and Video Sidebars. Auto dynamic colors account for background opacity."
                        ),
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp)
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    val editingTarget = colorDialogTarget
    if (editingTarget != null) {
        val currentVal = when (editingTarget) {
            ColorEditTarget.PRIMARY_TEXT -> controller.styleTextColor
            ColorEditTarget.SECONDARY_TEXT -> controller.styleSubtextColor
            ColorEditTarget.ICON_NORMAL -> controller.styleIconColor
            ColorEditTarget.ICON_ACTIVE -> controller.styleAccentColor
        }
        val title = when (editingTarget) {
            ColorEditTarget.PRIMARY_TEXT -> tr("主文字颜色", "Primary text color")
            ColorEditTarget.SECONDARY_TEXT -> tr("次要文字颜色", "Secondary text color")
            ColorEditTarget.ICON_NORMAL -> tr("默认图标颜色", "Default icon color")
            ColorEditTarget.ICON_ACTIVE -> tr("激活高亮颜色", "Active accent color")
        }
        ColorPickerDialog(
            title = title,
            initialColor = currentVal,
            onDismiss = { colorDialogTarget = null },
            onConfirm = { picked ->
                when (editingTarget) {
                    ColorEditTarget.PRIMARY_TEXT -> controller.updateCustomColors(textColor = picked)
                    ColorEditTarget.SECONDARY_TEXT -> controller.updateCustomColors(subtextColor = picked)
                    ColorEditTarget.ICON_NORMAL -> controller.updateCustomColors(iconColor = picked)
                    ColorEditTarget.ICON_ACTIVE -> controller.updateCustomColors(accentColor = picked)
                }
                colorDialogTarget = null
            }
        )
    }

    WindowDialog(
        show = showClearFontDialog,
        title = tr("清除已导入字体", "Clear imported font"),
        summary = tr(
            "清除后将恢复侧边栏默认字体。确定清除吗？",
            "Restore default sidebar font. Continue?"
        ),
        onDismissRequest = { showClearFontDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showClearFontDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    showClearFontDialog = false
                    scope.launch { controller.clearCustomFont() }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    color = destructiveBg,
                    contentColor = destructiveFg
                )
            ) {
                Text(tr("确定清除", "Clear"))
            }
        }
    }

    WindowDialog(
        show = showResetStyleDialog,
        title = tr("恢复默认样式", "Restore default style"),
        summary = tr(
            "将配色模式恢复为原厂默认并清除已导入的自定义字体。确定恢复吗？",
            "Reset color mode to stock default and clear any imported font. Continue?"
        ),
        onDismissRequest = { showResetStyleDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showResetStyleDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    showResetStyleDialog = false
                    scope.launch { controller.resetSidebarStyle() }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    color = destructiveBg,
                    contentColor = destructiveFg
                )
            ) {
                Text(tr("确定恢复", "Restore"))
            }
        }
    }
}

@Composable
private fun SidebarStyleLivePreviewCard(
    controller: AppController,
    cardColors: CardColors,
    darkUi: Boolean
) {
    // 0 = Game custom background, 3 = Video custom background, 1 = bright sample, 2 = dark sample
    fun resolveTargetBg(target: SidebarTarget): Pair<Bitmap, Float>? {
        if (!controller.backgroundEnabled) return null
        val kinds = BackgroundKind.entries.filter { it.target == target }
        for (kind in kinds) {
            val slot = controller.slot(kind)
            if (slot.useDefault) continue
            val bmp: Bitmap? = if (slot.videoEnabled && slot.hasVideo) {
                slot.videoPoster
                    ?: slot.videoGallery.firstOrNull { it.id == slot.activeVideoId }?.poster
                    ?: slot.videoGallery.firstOrNull { it.poster != null }?.poster
            } else {
                slot.preview
                    ?: slot.gallery.firstOrNull { it.id == slot.activeImageId }?.preview
                    ?: slot.gallery.firstOrNull { it.preview != null }?.preview
            }
            if (bmp != null) return bmp to slot.opacity
        }
        return null
    }

    val rawGameBg = resolveTargetBg(SidebarTarget.GAME)
    val rawVideoBg = resolveTargetBg(SidebarTarget.VIDEO)
    val isSynced = controller.backgroundSyncMode != BackgroundSyncMode.NONE
    val gameBg: Pair<Bitmap, Float>? = when (controller.backgroundSyncMode) {
        BackgroundSyncMode.GAME_FOLLOWS_VIDEO -> rawVideoBg
        else -> rawGameBg
    }
    val videoBg: Pair<Bitmap, Float>? = when (controller.backgroundSyncMode) {
        BackgroundSyncMode.VIDEO_FOLLOWS_GAME,
        BackgroundSyncMode.GAME_FOLLOWS_VIDEO -> null
        BackgroundSyncMode.NONE -> rawVideoBg
    }

    val hasGameChip = gameBg != null
    val hasVideoChip = videoBg != null
    var previewBgMode by remember(hasGameChip, hasVideoChip) {
        mutableIntStateOf(
            when {
                hasGameChip -> 0
                hasVideoChip -> 3
                else -> 1
            }
        )
    }

    val activeCustomBg: Pair<Bitmap, Float>? = when (previewBgMode) {
        0 -> gameBg
        3 -> videoBg
        else -> null
    }
    val previewOpacity = activeCustomBg?.second ?: 1f
    val sampleLightBitmap = remember {
        Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(240, 232, 236))
        }
    }
    val sampleDarkBitmap = remember {
        Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(26, 30, 42))
        }
    }
    val effectiveBitmap: Bitmap? = when (previewBgMode) {
        0 -> gameBg?.first ?: sampleDarkBitmap
        3 -> videoBg?.first ?: sampleDarkBitmap
        1 -> sampleLightBitmap
        else -> sampleDarkBitmap
    }

    val palette: SidebarPalette = remember(
        controller.sidebarStyleMode,
        controller.styleContrastBoost,
        controller.styleTextColor,
        controller.styleSubtextColor,
        controller.styleIconColor,
        controller.styleAccentColor,
        effectiveBitmap,
        previewOpacity
    ) {
        when (controller.sidebarStyleMode) {
            SidebarStyleMode.DEFAULT -> SidebarPalette(
                primaryText = AndroidColor.WHITE,
                secondaryText = AndroidColor.argb(180, 235, 240, 248),
                iconNormal = AndroidColor.WHITE,
                iconActive = AndroidColor.parseColor("#3A8BFF"),
                isLightBackground = false,
                needsContrastShadow = false,
                shadowColor = AndroidColor.TRANSPARENT,
                cardOverlayBg = AndroidColor.argb(38, 255, 255, 255),
                cardBorder = AndroidColor.argb(44, 255, 255, 255)
            )
            SidebarStyleMode.CUSTOM -> SidebarAppearance.buildCustomPalette(
                SidebarStyleConfig(
                    mode = SidebarStyleMode.CUSTOM,
                    contrastBoost = controller.styleContrastBoost,
                    customTextColor = controller.styleTextColor,
                    customSubtextColor = controller.styleSubtextColor,
                    customIconColor = controller.styleIconColor,
                    customAccentColor = controller.styleAccentColor
                )
            )
            SidebarStyleMode.DYNAMIC -> {
                if (effectiveBitmap != null) {
                    SidebarAppearance.extractDynamicPalette(
                        bitmap = effectiveBitmap,
                        opacity = previewOpacity,
                        contrastBoost = controller.styleContrastBoost
                    )
                } else {
                    SidebarPalette(
                        primaryText = AndroidColor.WHITE,
                        secondaryText = AndroidColor.argb(192, 238, 242, 248),
                        iconNormal = AndroidColor.WHITE,
                        iconActive = AndroidColor.parseColor("#3A8BFF"),
                        isLightBackground = false,
                        needsContrastShadow = controller.styleContrastBoost,
                        shadowColor = AndroidColor.argb(140, 0, 0, 0),
                        cardOverlayBg = AndroidColor.argb(64, 0, 0, 0),
                        cardBorder = AndroidColor.argb(48, 255, 255, 255)
                    )
                }
            }
        }
    }

    val previewFontFamily = remember(controller.customFontEnabled, controller.customFontTypeface) {
        val tf = if (controller.customFontEnabled) controller.customFontTypeface else null
        if (tf != null) FontFamily(tf) else FontFamily.Default
    }
    val shadow = if (palette.needsContrastShadow) {
        Shadow(color = Color(palette.shadowColor), offset = Offset(0f, 1.5f), blurRadius = 5f)
    } else {
        null
    }

    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tr("实时效果预览", "Live style preview"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val chipOptions = buildList {
                        if (hasGameChip) {
                            add(0 to if (isSynced) tr("当前图", "Current") else tr("游戏", "Game"))
                        }
                        if (hasVideoChip) {
                            add(3 to tr("视频", "Video"))
                        }
                        add(1 to tr("亮底", "Light"))
                        add(2 to tr("暗底", "Dark"))
                    }
                    for ((modeId, label) in chipOptions) {
                        val selected = previewBgMode == modeId
                        val bg = if (selected) {
                            MiuixTheme.colorScheme.primary
                        } else if (darkUi) {
                            Color(0xFF2B2E36)
                        } else {
                            Color(0xFFECEFF4)
                        }
                        val fg = if (selected) Color.White else MiuixTheme.colorScheme.onSurfaceVariantSummary
                        Text(
                            text = label,
                            fontSize = 11.5.sp,
                            color = fg,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg)
                                .clickable { previewBgMode = modeId }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF252525))
            ) {
                when (previewBgMode) {
                    0, 3 -> {
                        val bmp = activeCustomBg?.first
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                alpha = previewOpacity,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    1 -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFFF9E5EC), Color(0xFFE7F0FD), Color(0xFFF6F1DE))
                                )
                            )
                    )
                    else -> Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF1A1F2E), Color(0xFF2B2238), Color(0xFF172630))
                                )
                            )
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tr("游戏工具", "Game Tools"),
                            style = TextStyle(
                                color = Color(palette.primaryText),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = previewFontFamily,
                                shadow = shadow
                            )
                        )
                        Text(
                            text = tr("游戏中心", "Game Center"),
                            style = TextStyle(
                                color = Color(palette.secondaryText),
                                fontSize = 13.sp,
                                fontFamily = previewFontFamily,
                                shadow = shadow
                            )
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(palette.cardOverlayBg))
                            .border(1.dp, Color(palette.cardBorder), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = tr("帧率 ", "FPS "),
                                style = TextStyle(
                                    color = Color(palette.secondaryText),
                                    fontSize = 11.sp,
                                    fontFamily = previewFontFamily,
                                    shadow = shadow
                                )
                            )
                            Text(
                                text = "120",
                                style = TextStyle(
                                    color = Color(palette.primaryText),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = previewFontFamily,
                                    shadow = shadow
                                )
                            )
                        }
                        Text(
                            text = "CPU 24% · GPU 48%",
                            style = TextStyle(
                                color = Color(palette.secondaryText),
                                fontSize = 11.5.sp,
                                fontFamily = previewFontFamily,
                                shadow = shadow
                            )
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PreviewIconSample(
                            icon = MiuixIcons.ScreenCapture,
                            label = tr("截屏", "Capture"),
                            iconColor = Color(palette.iconNormal),
                            textColor = Color(palette.primaryText),
                            fontFamily = previewFontFamily,
                            shadow = shadow
                        )
                        PreviewIconSample(
                            icon = MiuixIcons.Mic,
                            label = tr("变声", "Voice"),
                            iconColor = Color(palette.iconNormal),
                            textColor = Color(palette.primaryText),
                            fontFamily = previewFontFamily,
                            shadow = shadow
                        )
                        PreviewIconSample(
                            icon = MiuixIcons.Settings,
                            label = tr("已开启项", "Active"),
                            iconColor = Color(palette.iconActive),
                            textColor = Color(palette.iconActive),
                            fontFamily = previewFontFamily,
                            shadow = shadow
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            val statusText = when (controller.sidebarStyleMode) {
                SidebarStyleMode.DEFAULT -> tr("原厂默认配色", "Stock default colors")
                SidebarStyleMode.CUSTOM -> tr("手动自定义配色", "Custom colors")
                SidebarStyleMode.DYNAMIC -> if (palette.isLightBackground) {
                    tr("动态取色 · 识别为亮背景（自动深字）", "Dynamic · Light background (dark ink)")
                } else {
                    tr("动态取色 · 识别为暗背景（自动浅字）", "Dynamic · Dark background (light ink)")
                }
            }
            val fontTag = if (controller.customFontEnabled && controller.customFontName.isNotEmpty()) {
                " · ${controller.customFontName}"
            } else {
                ""
            }
            Text(
                text = statusText + fontTag,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PreviewIconSample(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    iconColor: Color,
    textColor: Color,
    fontFamily: FontFamily,
    shadow: Shadow?
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = TextStyle(
                color = textColor,
                fontSize = 11.sp,
                fontFamily = fontFamily,
                shadow = shadow
            )
        )
    }
}

@Composable
private fun ColorPickerRow(
    title: String,
    colorInt: Int,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val hex = String.format("#%08X", colorInt)
    ArrowPreference(
        title = title,
        summary = hex,
        startAction = {
            Box(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color(colorInt))
                    .border(1.dp, Color.Gray.copy(alpha = 0.45f), CircleShape)
            )
        },
        onClick = onClick,
        enabled = enabled
    )
}

@Composable
private fun ColorPickerDialog(
    title: String,
    initialColor: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var alpha by remember(initialColor) { mutableStateOf(AndroidColor.alpha(initialColor) / 255f) }
    var red by remember(initialColor) { mutableStateOf(AndroidColor.red(initialColor) / 255f) }
    var green by remember(initialColor) { mutableStateOf(AndroidColor.green(initialColor) / 255f) }
    var blue by remember(initialColor) { mutableStateOf(AndroidColor.blue(initialColor) / 255f) }

    val currentInt = AndroidColor.argb(
        (alpha * 255f).roundToInt().coerceIn(0, 255),
        (red * 255f).roundToInt().coerceIn(0, 255),
        (green * 255f).roundToInt().coerceIn(0, 255),
        (blue * 255f).roundToInt().coerceIn(0, 255)
    )

    WindowDialog(
        show = true,
        title = title,
        summary = String.format("#%08X", currentInt),
        onDismissRequest = onDismiss
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(currentInt))
                    .border(1.dp, Color.Gray.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            )
            Spacer(Modifier.height(10.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(DIALOG_COLOR_SWATCHES) { swatch ->
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(swatch))
                            .border(
                                width = if (swatch == currentInt) 2.dp else 1.dp,
                                color = if (swatch == currentInt) {
                                    MiuixTheme.colorScheme.primary
                                } else {
                                    Color.Gray.copy(alpha = 0.45f)
                                },
                                shape = CircleShape
                            )
                            .clickable {
                                alpha = AndroidColor.alpha(swatch) / 255f
                                red = AndroidColor.red(swatch) / 255f
                                green = AndroidColor.green(swatch) / 255f
                                blue = AndroidColor.blue(swatch) / 255f
                            }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            SliderPreference(
                value = red,
                onValueChange = { red = it },
                title = "R",
                summary = "${(red * 255f).roundToInt()}",
                valueRange = 0f..1f
            )
            SliderPreference(
                value = green,
                onValueChange = { green = it },
                title = "G",
                summary = "${(green * 255f).roundToInt()}",
                valueRange = 0f..1f
            )
            SliderPreference(
                value = blue,
                onValueChange = { blue = it },
                title = "B",
                summary = "${(blue * 255f).roundToInt()}",
                valueRange = 0f..1f
            )
            SliderPreference(
                value = alpha,
                onValueChange = { alpha = it },
                title = tr("不透明度", "Alpha"),
                summary = "${(alpha * 100f).roundToInt()}%",
                valueRange = 0.25f..1f
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors()
                ) {
                    Text(tr("取消", "Cancel"))
                }
                Button(
                    onClick = { onConfirm(currentInt) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text(tr("确定", "Apply"))
                }
            }
        }
    }
}
