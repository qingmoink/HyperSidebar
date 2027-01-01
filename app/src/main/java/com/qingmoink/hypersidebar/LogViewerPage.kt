package com.qingmoink.hypersidebar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.qingmoink.hypersidebar.ui.BarBlurTarget
import com.qingmoink.hypersidebar.ui.LocalAppEnglish
import com.qingmoink.hypersidebar.ui.LocalBarBlurEnabled
import com.qingmoink.hypersidebar.ui.barBackdropSource
import com.qingmoink.hypersidebar.ui.barBlurModifier
import com.qingmoink.hypersidebar.ui.localized
import com.qingmoink.hypersidebar.ui.popupSurfaceModifier
import com.qingmoink.hypersidebar.ui.rememberBarBackdrop
import com.qingmoink.hypersidebar.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.overlay.OverlayCascadingListPopup
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowCascadingListPopup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun LogViewerPage(
    cardColors: CardColors,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val english = LocalAppEnglish.current
    val darkUi = LocalPerfDark.current
    val scrollBehavior = MiuixScrollBehavior()
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val pagerSpring = remember {
        spring<Float>(
            dampingRatio = 0.9f,
            stiffness = 322.2f,
            visibilityThreshold = 0.5f
        )
    }
    val pagerFlingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        snapAnimationSpec = pagerSpring
    )
    val activeChannel = if (pagerState.currentPage == 0) LogChannel.APP else LogChannel.XPOSED

    var appEntries by remember { mutableStateOf<List<LogEntry>>(emptyList()) }
    var xposedEntries by remember { mutableStateOf<List<LogEntry>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    var selectedLevel by remember { mutableStateOf<LogEntryLevel?>(null) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var detailEntry by remember { mutableStateOf<LogEntry?>(null) }
    var renderedDetailEntry by remember { mutableStateOf<LogEntry?>(null) }

    fun reloadChannel(channel: LogChannel) {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                ModuleLogger.readEntries(context, channel)
            }
            if (channel == LogChannel.APP) {
                appEntries = loaded
            } else {
                xposedEntries = loaded
            }
        }
    }

    LaunchedEffect(Unit) {
        val (appLoaded, xposedLoaded) = withContext(Dispatchers.IO) {
            ModuleLogger.readEntries(context, LogChannel.APP) to
                ModuleLogger.readEntries(context, LogChannel.XPOSED)
        }
        appEntries = appLoaded
        xposedEntries = xposedLoaded
    }

    LaunchedEffect(pagerState.currentPage) {
        selectedTag = null
        searchExpanded = false
        reloadChannel(if (pagerState.currentPage == 0) LogChannel.APP else LogChannel.XPOSED)
    }

    fun filterEntries(entries: List<LogEntry>, tagFilter: String?): List<LogEntry> {
        val query = searchQuery.trim()
        return entries.filter { entry ->
            val levelOk = selectedLevel == null || entry.level == selectedLevel
            val tagOk = tagFilter == null || entry.tag == tagFilter
            val queryOk = query.isEmpty() ||
                entry.tag.contains(query, ignoreCase = true) ||
                entry.message.contains(query, ignoreCase = true) ||
                entry.level.label.contains(query, ignoreCase = true) ||
                entry.formatTimestamp().contains(query, ignoreCase = true)
            levelOk && tagOk && queryOk
        }
    }

    val activeAllEntries = if (activeChannel == LogChannel.APP) appEntries else xposedEntries
    val availableTags = remember(activeAllEntries) {
        activeAllEntries.map { it.tag }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
    }
    val filteredAppEntries = remember(appEntries, searchQuery, selectedLevel, selectedTag, activeChannel) {
        filterEntries(appEntries, if (activeChannel == LogChannel.APP) selectedTag else null)
    }
    val filteredXposedEntries = remember(xposedEntries, searchQuery, selectedLevel, selectedTag, activeChannel) {
        filterEntries(xposedEntries, if (activeChannel == LogChannel.XPOSED) selectedTag else null)
    }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        ModuleLogger.writeLogsZipToStream(context, out)
                    } ?: error("Cannot open output stream for $uri")
                }
            }
            result.onFailure { err ->
                ModuleLogger.app(LogEntryLevel.ERROR, "LogViewer", "Failed to export logs", err)
            }
            Toast.makeText(
                context,
                if (result.isSuccess) {
                    localized(context, "日志导出成功", "Logs exported")
                } else {
                    localized(context, "日志导出失败", "Failed to export logs")
                },
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun startExport() {
        searchExpanded = false
        Toast.makeText(
            context,
            localized(context, "正在准备导出...", "Preparing export..."),
            Toast.LENGTH_SHORT
        ).show()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        runCatching {
            exportDocumentLauncher.launch("HyperSidebar_logs_$stamp.zip")
        }.onFailure { err ->
            ModuleLogger.app(LogEntryLevel.ERROR, "LogViewer", "Failed to launch document picker", err)
            Toast.makeText(
                context,
                localized(context, "无法打开文件保存界面", "Unable to open file picker"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun startShare() {
        searchExpanded = false
        Toast.makeText(
            context,
            localized(context, "正在准备分享...", "Preparing share..."),
            Toast.LENGTH_SHORT
        ).show()
        scope.launch {
            val fileResult = withContext(Dispatchers.IO) {
                runCatching {
                    ModuleLogger.writeShareableLogZip(context)
                }
            }
            val file = fileResult.getOrNull()
            if (file == null) {
                fileResult.exceptionOrNull()?.let { err ->
                    ModuleLogger.app(LogEntryLevel.ERROR, "LogViewer", "Failed to pack logs for share", err)
                }
                Toast.makeText(
                    context,
                    localized(context, "准备分享文件失败", "Failed to prepare share file"),
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }
            runCatching {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, file.name)
                    clipData = ClipData.newRawUri(file.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val activity = context.findActivity()
                val chooser = Intent.createChooser(
                    shareIntent,
                    localized(context, "分享日志", "Share logs")
                ).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                (activity ?: context).startActivity(chooser)
            }.onFailure { err ->
                ModuleLogger.app(LogEntryLevel.ERROR, "LogViewer", "Failed to open share sheet", err)
                Toast.makeText(
                    context,
                    localized(context, "无法打开分享面板", "Unable to open share sheet"),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun clearActiveLogs() {
        val channel = activeChannel
        showFilterMenu = false
        scope.launch {
            withContext(Dispatchers.IO) {
                ModuleLogger.clearChannel(context, channel)
            }
            if (channel == LogChannel.APP) {
                appEntries = emptyList()
            } else {
                xposedEntries = emptyList()
            }
            if (channel == activeChannel) {
                selectedTag = null
            }
            Toast.makeText(
                context,
                localized(context, "已清空日志", "Logs cleared"),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val filterMenuEntries = remember(english, selectedLevel, selectedTag, availableTags, activeChannel) {
        val allLabel = if (english) "All" else "全部"
        listOf(
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = if (english) "Clear logs" else "清空日志",
                        onClick = ::clearActiveLogs
                    ),
                    DropdownItem(
                        text = if (english) "Level" else "级别",
                        children = listOf(
                            DropdownItem(
                                text = allLabel,
                                selected = selectedLevel == null,
                                onClick = {
                                    selectedLevel = null
                                    showFilterMenu = false
                                }
                            ),
                            DropdownItem(
                                text = "Crash",
                                selected = selectedLevel == LogEntryLevel.CRASH,
                                onClick = {
                                    selectedLevel = LogEntryLevel.CRASH
                                    showFilterMenu = false
                                }
                            ),
                            DropdownItem(
                                text = "Debug",
                                selected = selectedLevel == LogEntryLevel.DEBUG,
                                onClick = {
                                    selectedLevel = LogEntryLevel.DEBUG
                                    showFilterMenu = false
                                }
                            ),
                            DropdownItem(
                                text = "Info",
                                selected = selectedLevel == LogEntryLevel.INFO,
                                onClick = {
                                    selectedLevel = LogEntryLevel.INFO
                                    showFilterMenu = false
                                }
                            ),
                            DropdownItem(
                                text = "Warn",
                                selected = selectedLevel == LogEntryLevel.WARN,
                                onClick = {
                                    selectedLevel = LogEntryLevel.WARN
                                    showFilterMenu = false
                                }
                            ),
                            DropdownItem(
                                text = "Error",
                                selected = selectedLevel == LogEntryLevel.ERROR,
                                onClick = {
                                    selectedLevel = LogEntryLevel.ERROR
                                    showFilterMenu = false
                                }
                            )
                        )
                    ),
                    DropdownItem(
                        text = if (english) "Tag" else "标签",
                        children = buildList {
                            add(
                                DropdownItem(
                                    text = allLabel,
                                    selected = selectedTag == null,
                                    onClick = {
                                        selectedTag = null
                                        showFilterMenu = false
                                    }
                                )
                            )
                            for (tag in availableTags) {
                                add(
                                    DropdownItem(
                                        text = tag,
                                        selected = selectedTag == tag,
                                        onClick = {
                                            selectedTag = tag
                                            showFilterMenu = false
                                        }
                                    )
                                )
                            }
                        }
                    )
                )
            )
        )
    }

    val iconTint = MiuixTheme.colorScheme.onSurface
    val accentColor = MiuixTheme.colorScheme.primary

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = "LogViewer",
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
                            tint = iconTint
                        )
                    }
                },
                actions = {
                    IconButton(onClick = ::startExport) {
                        Icon(
                            imageVector = MiuixIcons.Update,
                            contentDescription = tr("导出日志", "Export logs"),
                            tint = iconTint
                        )
                    }
                    IconButton(onClick = ::startShare) {
                        Icon(
                            imageVector = MiuixIcons.Share,
                            contentDescription = tr("分享日志", "Share logs"),
                            tint = iconTint
                        )
                    }
                    Box {
                        IconButton(
                            onClick = {
                                searchExpanded = false
                                showFilterMenu = !showFilterMenu
                            }
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Tune,
                                contentDescription = tr("筛选日志", "Filter logs"),
                                tint = if (selectedLevel != null || selectedTag != null) {
                                    accentColor
                                } else {
                                    iconTint
                                }
                            )
                        }
                        if (topBackdrop != null) {
                            OverlayCascadingListPopup(
                                show = showFilterMenu,
                                entries = filterMenuEntries,
                                onDismissRequest = { showFilterMenu = false },
                                surface = { shape ->
                                    popupSurfaceModifier(topBackdrop, darkUi, shape)
                                },
                                alignment = PopupPositionProvider.Align.TopEnd
                            )
                        } else {
                            WindowCascadingListPopup(
                                show = showFilterMenu,
                                entries = filterMenuEntries,
                                onDismissRequest = { showFilterMenu = false },
                                alignment = PopupPositionProvider.Align.TopEnd
                            )
                        }
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .barBackdropSource(topBackdrop)
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(top = 6.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                InputField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSearch = { searchExpanded = false },
                    expanded = searchExpanded,
                    onExpandedChange = { searchExpanded = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = tr("搜索日志", "Search logs")
                )

                TabRow(
                    tabs = listOf(
                        tr("应用日志", "App logs"),
                        tr("Xposed 日志", "Xposed logs")
                    ),
                    selectedTabIndex = pagerState.currentPage,
                    onTabSelected = { index ->
                        searchExpanded = false
                        if (pagerState.currentPage != index) {
                            scope.launch {
                                pagerState.animateScrollToPage(index, animationSpec = pagerSpring)
                            }
                        } else {
                            reloadChannel(if (index == 0) LogChannel.APP else LogChannel.XPOSED)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    itemSpacing = 10.dp
                )

                if (selectedLevel != null || selectedTag != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        selectedLevel?.let { level ->
                            ActiveFilterChip(
                                text = "${tr("级别", "Level")}: ${level.label}",
                                darkUi = darkUi,
                                onClear = { selectedLevel = null }
                            )
                        }
                        selectedTag?.let { tag ->
                            ActiveFilterChip(
                                text = "${tr("标签", "Tag")}: $tag",
                                darkUi = darkUi,
                                onClear = { selectedTag = null }
                            )
                        }
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                flingBehavior = pagerFlingBehavior,
                overscrollEffect = null
            ) { page ->
                val pageChannel = if (page == 0) LogChannel.APP else LogChannel.XPOSED
                val pageAll = if (page == 0) appEntries else xposedEntries
                val pageFiltered = if (page == 0) filteredAppEntries else filteredXposedEntries

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .overScrollVertical()
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(
                        top = 2.dp,
                        bottom = innerPadding.calculateBottomPadding() + 24.dp,
                        start = 12.dp,
                        end = 12.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    overscrollEffect = null
                ) {
                    if (pageFiltered.isEmpty()) {
                        item(key = "empty_$page") {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                colors = cardColors,
                                insideMargin = PaddingValues(horizontal = 20.dp, vertical = 32.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = if (pageAll.isEmpty()) {
                                            tr("暂无日志记录", "No logs yet")
                                        } else {
                                            tr("没有匹配的日志", "No matching logs")
                                        },
                                        fontSize = MiuixTheme.textStyles.headline1.fontSize,
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurface
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = if (pageAll.isEmpty() && pageChannel == LogChannel.XPOSED) {
                                            tr(
                                                "在游戏中呼出侧边栏后，模块日志会自动同步到此处",
                                                "Open the Game Turbo sidebar in a game to sync Xposed logs here"
                                            )
                                        } else if (pageAll.isEmpty()) {
                                            tr(
                                                "可在设置 → 故障排查中控制是否输出日志",
                                                "You can toggle log output in Settings → Troubleshooting"
                                            )
                                        } else {
                                            tr(
                                                "可尝试清空搜索关键词或重置筛选条件",
                                                "Try clearing your search query or filter criteria"
                                            )
                                        },
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    )
                                }
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = pageFiltered,
                            key = { index, entry ->
                                "${page}_${index}_${entry.timestampMs}_${entry.level.code}_${entry.tag}"
                            }
                        ) { _, entry ->
                            LogEntryCard(
                                entry = entry,
                                cardColors = cardColors,
                                darkUi = darkUi,
                                onClick = {
                                    searchExpanded = false
                                    renderedDetailEntry = entry
                                    detailEntry = entry
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val shownDetail = renderedDetailEntry
    WindowBottomSheet(
        show = detailEntry != null,
        title = tr("日志详情", "Log details"),
        startAction = {
            IconButton(onClick = { detailEntry = null }) {
                Icon(
                    imageVector = MiuixIcons.Close,
                    contentDescription = tr("关闭", "Close"),
                    tint = MiuixTheme.colorScheme.onSurface
                )
            }
        },
        onDismissRequest = { detailEntry = null }
    ) {
        if (shownDetail != null) {
            val (badgeBg, badgeFg) = levelBadgeColors(shownDetail.level, darkUi)
            val tagPillBg = if (darkUi) Color(0xFF333336) else Color(0xFFE8E8ED)
            val tagPillFg = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.88f)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = shownDetail.formatTimestamp(),
                        fontSize = 13.5.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(tagPillBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = shownDetail.tag,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = tagPillFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = shownDetail.level.label.uppercase(Locale.US),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeFg
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp, max = 380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    SelectionContainer {
                        Text(
                            text = shownDetail.message,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            color = if (shownDetail.level == LogEntryLevel.CRASH) {
                                Color(0xFFD9534F)
                            } else {
                                MiuixTheme.colorScheme.onSurface
                            }
                        )
                    }
                }

                Spacer(Modifier.height(22.dp))

                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(
                            ClipData.newPlainText("HyperSidebarLog", shownDetail.formatExportLine())
                        )
                        Toast.makeText(
                            context,
                            localized(context, "已复制日志", "Log copied"),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text(
                        text = tr("复制", "Copy"),
                        color = Color.White,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveFilterChip(
    text: String,
    darkUi: Boolean,
    onClear: () -> Unit
) {
    val accent = MiuixTheme.colorScheme.primary
    val bg = if (darkUi) accent.copy(alpha = 0.18f) else accent.copy(alpha = 0.12f)
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClear)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            color = accent,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "×",
            fontSize = 12.sp,
            color = accent,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun LogEntryCard(
    entry: LogEntry,
    cardColors: CardColors,
    darkUi: Boolean,
    onClick: () -> Unit
) {
    val (badgeBg, badgeFg) = levelBadgeColors(entry.level, darkUi)
    val messageColor = when (entry.level) {
        LogEntryLevel.CRASH -> if (darkUi) Color(0xFFCC4E4E) else Color(0xFFC62828)
        else -> MiuixTheme.colorScheme.onSurface.copy(alpha = if (darkUi) 0.86f else 0.82f)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = cardColors,
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = true,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = entry.level.code,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.tag,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.formatTimestamp(),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = entry.message,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            color = messageColor
        )
    }
}

private fun levelBadgeColors(level: LogEntryLevel, darkUi: Boolean): Pair<Color, Color> {
    return if (darkUi) {
        when (level) {
            LogEntryLevel.CRASH -> Color(0xFFC65353) to Color.White
            LogEntryLevel.ERROR -> Color(0xFF472526) to Color(0xFFD97272)
            LogEntryLevel.WARN -> Color(0xFF46371F) to Color(0xFFE5AE47)
            LogEntryLevel.INFO -> Color(0xFF1F354A) to Color(0xFF63ADF7)
            LogEntryLevel.DEBUG -> Color(0xFF2B2B2F) to Color(0xFFA0A0A8)
        }
    } else {
        when (level) {
            LogEntryLevel.CRASH -> Color(0xFFD32F2F) to Color.White
            LogEntryLevel.ERROR -> Color(0xFFFDE2E2) to Color(0xFFC62828)
            LogEntryLevel.WARN -> Color(0xFFFFF2D6) to Color(0xFFB86E00)
            LogEntryLevel.INFO -> Color(0xFFDCEEFF) to Color(0xFF1565C0)
            LogEntryLevel.DEBUG -> Color(0xFFE8E8ED) to Color(0xFF55555E)
        }
    }
}

private const val GITHUB_NEW_ISSUE_URL = "https://github.com/qingmoink/HyperSidebar/issues/new"

@Composable
internal fun GitHubIssueFeedbackSheet(
    show: Boolean,
    cardColors: CardColors,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var description by remember { mutableStateOf("") }
    var includeLogs by remember { mutableStateOf(true) }

    WindowBottomSheet(
        show = show,
        title = tr("反馈问题", "Report an issue"),
        startAction = {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = MiuixIcons.Close,
                    contentDescription = tr("关闭", "Close"),
                    tint = MiuixTheme.colorScheme.onSurface
                )
            }
        },
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = tr(
                    "提交时会自动预填机型、SoC 与最近诊断日志，跳转到 GitHub Issue 页面后即可直接发布（如需附带完整日志，可先在查看日志页导出 .zip）。",
                    "Device info, SoC, and recent diagnostic logs will be prefilled on GitHub Issues. You can also export the full .zip log archive from LogViewer to attach."
                ),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )

            TextField(
                value = description,
                onValueChange = { description = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 88.dp),
                label = tr(
                    "问题描述（可选，例如：天玑9400 GPU无数据）",
                    "Issue summary (optional, e.g. No GPU data on Dimensity 9400)"
                ),
                useLabelAsPlaceholder = true,
                singleLine = false,
                maxLines = 4
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = cardColors
            ) {
                SwitchPreference(
                    checked = includeLogs,
                    onCheckedChange = { includeLogs = it },
                    title = tr("附带设备信息与诊断日志", "Include device info & logs"),
                    summary = tr(
                        "自动摘录告警/错误及硬件探测快照",
                        "Attach warnings, errors, and telemetry probe snapshots"
                    )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val desc = description
                        val withLogs = includeLogs
                        scope.launch {
                            val body = withContext(Dispatchers.IO) {
                                ModuleLogger.buildGitHubIssueBody(context, desc, withLogs, maxLogChars = 8000)
                            }
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("HyperSidebarIssue", body))
                            Toast.makeText(
                                context,
                                localized(context, "已复制诊断报告", "Diagnostic report copied"),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors()
                ) {
                    Text(tr("复制诊断", "Copy report"))
                }

                Button(
                    onClick = {
                        val desc = description
                        val withLogs = includeLogs
                        scope.launch {
                            val body = withContext(Dispatchers.IO) {
                                ModuleLogger.buildGitHubIssueBody(context, desc, withLogs, maxLogChars = 2600)
                            }
                            val firstLine = desc.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                            val issueTitle = if (firstLine.isNotEmpty()) {
                                "[Bug] ${firstLine.take(60)}"
                            } else {
                                "[Bug] ${Build.MODEL} (${Build.SOC_MODEL.ifBlank { Build.HARDWARE }})"
                            }
                            val uri = Uri.parse(GITHUB_NEW_ISSUE_URL)
                                .buildUpon()
                                .appendQueryParameter("title", issueTitle)
                                .appendQueryParameter("body", body)
                                .build()
                            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                val act = context.findActivity()
                                if (act == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching {
                                (context.findActivity() ?: context).startActivity(intent)
                                onDismiss()
                            }.onFailure { err ->
                                ModuleLogger.app(LogEntryLevel.ERROR, "Feedback", "Failed to open GitHub issue URL", err)
                                Toast.makeText(
                                    context,
                                    localized(context, "无法打开浏览器", "Unable to open browser"),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    modifier = Modifier.weight(1.35f),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text(
                        text = tr("前往 GitHub 提交", "Open GitHub Issue"),
                        color = Color.White,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
