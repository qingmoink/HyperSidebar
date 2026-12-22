package com.qingmoink.hypersidebar

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import com.qingmoink.hypersidebar.ui.AppController
import com.qingmoink.hypersidebar.ui.BackgroundKind
import com.qingmoink.hypersidebar.ui.CropActivity
import com.qingmoink.hypersidebar.ui.MiuixPageTransition
import com.qingmoink.hypersidebar.ui.PerfMiuixTheme
import com.qingmoink.hypersidebar.ui.RuntimeStatus
import com.qingmoink.hypersidebar.ui.AppThemeMode
import com.qingmoink.hypersidebar.ui.AppThemePrefs
import com.qingmoink.hypersidebar.ui.AppLanguage
import com.qingmoink.hypersidebar.ui.AppLanguagePrefs
import com.qingmoink.hypersidebar.ui.BarBlurTarget
import com.qingmoink.hypersidebar.ui.BarMaterialStyle
import com.qingmoink.hypersidebar.ui.LocalAppEnglish
import com.qingmoink.hypersidebar.ui.LocalBarBlurEnabled
import com.qingmoink.hypersidebar.ui.LocalBarMaterialStyle
import com.qingmoink.hypersidebar.ui.NavBarLabelMode
import com.qingmoink.hypersidebar.ui.NavBarStyle
import com.qingmoink.hypersidebar.ui.barBackdropSource
import com.qingmoink.hypersidebar.ui.barBlurModifier
import com.qingmoink.hypersidebar.ui.isBarBlurSupported
import com.qingmoink.hypersidebar.ui.rememberBarBackdrop
import com.qingmoink.hypersidebar.ui.UpdateCheckResult
import com.qingmoink.hypersidebar.ui.checkForUpdate
import com.qingmoink.hypersidebar.ui.localized
import com.qingmoink.hypersidebar.ui.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarDefaults
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Cut
import top.yukonga.miuix.kmp.icon.extended.Folder
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Link
import top.yukonga.miuix.kmp.icon.extended.Lock
import top.yukonga.miuix.kmp.icon.extended.Messages
import top.yukonga.miuix.kmp.icon.extended.Mic
import top.yukonga.miuix.kmp.icon.extended.Phone
import top.yukonga.miuix.kmp.icon.extended.Photos
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Reset
import top.yukonga.miuix.kmp.icon.extended.ScreenCapture
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.VolumeOff
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlin.math.roundToInt

private fun readSystemProperty(key: String): String? {
    val reflected = runCatching {
        val method = Class.forName("android.os.SystemProperties")
            .getMethod("get", String::class.java)
        (method.invoke(null, key) as? String)?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()
    if (reflected != null) return reflected
    return runCatching {
        val process = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        process.waitFor()
        output.takeIf { it.isNotEmpty() }
    }.getOrNull()
}

internal fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

internal val LocalPerfDark = staticCompositionLocalOf { true }

private fun detailedDeviceModel(context: Context): String {
    val marketing = listOf(
        "ro.product.marketname",
        "ro.product.odm.marketname",
        "ro.product.vendor.marketname",
        "ro.product.system.marketname",
        "ro.product.product.marketname"
    ).firstNotNullOfOrNull(::readSystemProperty)
        ?: runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    val model = Build.MODEL.orEmpty().trim()
    val device = Build.DEVICE.orEmpty().trim()
    val title = when {
        marketing != null && model.isNotEmpty() && !marketing.equals(model, true) ->
            "$marketing / $model"
        marketing != null -> marketing
        model.isNotEmpty() -> "${Build.MANUFACTURER} $model".trim()
        else -> localized(context, "未知", "Unknown")
    }
    return if (
        device.isNotEmpty() &&
        !device.equals(model, true) &&
        !device.equals(marketing, true)
    ) {
        "$title ($device)"
    } else {
        title
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        setContent {
            PerfThemeRoot()
        }
    }
}

@Composable
private fun PerfThemeRoot() {
    val context = LocalContext.current
    val view = LocalView.current
    var themeMode by remember { mutableStateOf(AppThemePrefs.load(context)) }
    var navBarStyle by remember { mutableStateOf(AppThemePrefs.loadNavBarStyle(context)) }
    var navBarLabelMode by remember { mutableStateOf(AppThemePrefs.loadNavBarLabelMode(context)) }
    var barBlurEnabled by remember { mutableStateOf(AppThemePrefs.loadBlurEnabled(context)) }
    var barMaterialStyle by remember { mutableStateOf(AppThemePrefs.loadBarMaterial(context)) }
    var predictiveBackEnabled by remember {
        mutableStateOf(AppThemePrefs.loadPredictiveBack(context))
    }
    var language by remember { mutableStateOf(AppLanguagePrefs.load(context)) }
    val systemEnglish = !LocalConfiguration.current.locales[0].language.startsWith("zh")
    val english = when (language) {
        AppLanguage.System -> systemEnglish
        AppLanguage.Chinese -> false
        AppLanguage.English -> true
    }
    val dark = when (themeMode) {
        AppThemeMode.System -> isSystemInDarkTheme()
        AppThemeMode.Light -> false
        AppThemeMode.Dark -> true
    }
    SideEffect {
        val activity = context.findActivity() ?: view.context.findActivity() ?: return@SideEffect
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(
        LocalPerfDark provides dark,
        LocalAppEnglish provides english,
        LocalBarBlurEnabled provides barBlurEnabled,
        LocalBarMaterialStyle provides barMaterialStyle
    ) {
        PerfMiuixTheme(themeMode) {
            PerfThemeApp(
                themeMode = themeMode,
                onThemeModeChange = { mode ->
                    themeMode = mode
                    AppThemePrefs.save(context, mode)
                },
                navBarStyle = navBarStyle,
                onNavBarStyleChange = { style ->
                    navBarStyle = style
                    AppThemePrefs.saveNavBarStyle(context, style)
                },
                navBarLabelMode = navBarLabelMode,
                onNavBarLabelModeChange = { mode ->
                    navBarLabelMode = mode
                    AppThemePrefs.saveNavBarLabelMode(context, mode)
                },
                barBlurEnabled = barBlurEnabled,
                onBarBlurChange = { enabled ->
                    barBlurEnabled = enabled
                    AppThemePrefs.saveBlurEnabled(context, enabled)
                },
                barMaterialStyle = barMaterialStyle,
                onBarMaterialStyleChange = { style ->
                    barMaterialStyle = style
                    AppThemePrefs.saveBarMaterial(context, style)
                },
                predictiveBackEnabled = predictiveBackEnabled,
                onPredictiveBackChange = { enabled ->
                    predictiveBackEnabled = enabled
                    AppThemePrefs.savePredictiveBack(context, enabled)
                },
                language = language,
                onLanguageChange = { newLanguage ->
                    language = newLanguage
                    AppLanguagePrefs.save(context, newLanguage)
                }
            )
        }
    }
}

@Composable
private fun PerfThemeApp(
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
    navBarStyle: NavBarStyle,
    onNavBarStyleChange: (NavBarStyle) -> Unit,
    navBarLabelMode: NavBarLabelMode,
    onNavBarLabelModeChange: (NavBarLabelMode) -> Unit,
    barBlurEnabled: Boolean,
    onBarBlurChange: (Boolean) -> Unit,
    barMaterialStyle: BarMaterialStyle,
    onBarMaterialStyleChange: (BarMaterialStyle) -> Unit,
    predictiveBackEnabled: Boolean,
    onPredictiveBackChange: (Boolean) -> Unit,
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit
) {
    val context = LocalContext.current
    val controller = remember { AppController(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var runtimeRefresh by remember { mutableStateOf(0) }
    var pendingKind by remember { mutableStateOf<BackgroundKind?>(null) }

    val cropLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val path = data?.getStringExtra(CropActivity.EXTRA_PATH)
        val kind = pendingKind
        if (result.resultCode == Activity.RESULT_OK && path != null && kind != null) {
            val isVideo = data.getBooleanExtra(CropActivity.EXTRA_IS_VIDEO, false)
            if (isVideo) {
                val videoPath = data.getStringExtra(CropActivity.EXTRA_VIDEO_PATH)
                val cropRect = VideoCropRect.parse(data.getStringExtra(CropActivity.EXTRA_VIDEO_CROP))
                if (videoPath != null) {
                    scope.launch {
                        controller.importCroppedVideo(kind, path, videoPath, cropRect)
                    }
                }
            } else {
                scope.launch { controller.importCropped(kind, path) }
            }
        }
    }

    fun launchCrop(uri: android.net.Uri, kind: BackgroundKind, aspectRatio: Float) {
        val isVideo = context.contentResolver.getType(uri)?.startsWith("video/") == true
        pendingKind = kind
        cropLauncher.launch(
            Intent(context, CropActivity::class.java)
                .setData(uri)
                .putExtra(CropActivity.EXTRA_KIND, kind.name)
                .putExtra(CropActivity.EXTRA_ASPECT, aspectRatio)
                .putExtra(CropActivity.EXTRA_REAL_SIZE, controller.capturedSizeLabel(kind))
                .putExtra(CropActivity.EXTRA_IS_VIDEO, isVideo)
        )
    }

    val pickPortrait = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            launchCrop(
                uri,
                BackgroundKind.PORTRAIT,
                controller.capturedAspectFor(BackgroundKind.PORTRAIT)
                    ?: BackgroundKind.PORTRAIT.fallbackAspectRatio
            )
        }
    }
    val pickLandscape = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            launchCrop(
                uri,
                BackgroundKind.LANDSCAPE,
                controller.capturedAspectFor(BackgroundKind.LANDSCAPE)
                    ?: BackgroundKind.LANDSCAPE.fallbackAspectRatio
            )
        }
    }

    val runtime by produceState(
        initialValue = RuntimeStatus(serviceConnected = false),
        controller.service,
        runtimeRefresh
    ) {
        while (true) {
            value = controller.inspectRuntime()
            delay(2000L)
        }
    }

    val cardColors = CardDefaults.defaultColors(
        color = MiuixTheme.colorScheme.surfaceContainer,
        contentColor = MiuixTheme.colorScheme.onSurfaceContainer
    )
    val pagerState = rememberPagerState(pageCount = { 3 })
    var selectedTab by remember { mutableStateOf(0) }
    LaunchedEffect(pagerState.currentPage) {
        selectedTab = pagerState.currentPage
    }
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

    var restartDialog by remember { mutableStateOf(RestartDialogState.Hidden) }
    var renderedRestartDialog by remember { mutableStateOf(RestartDialogState.Confirm) }
    var rootChecking by remember { mutableStateOf(false) }
    fun showRestartDialog(state: RestartDialogState) {
        if (state != RestartDialogState.Hidden) {
            renderedRestartDialog = state
        }
        restartDialog = state
    }
    fun requestRestartScope() {
        if (rootChecking) return
        rootChecking = true
        scope.launch {
            val checkingNoticeJob = launch {
                delay(250L)
                if (rootChecking && restartDialog == RestartDialogState.Hidden) {
                    showRestartDialog(RestartDialogState.Checking)
                }
            }
            try {
                val hasRoot = controller.hasRoot()
                checkingNoticeJob.cancel()
                showRestartDialog(
                    if (hasRoot) {
                        RestartDialogState.Confirm
                    } else {
                        RestartDialogState.NoRoot
                    }
                )
            } catch (t: Throwable) {
                checkingNoticeJob.cancel()
                if (t is kotlinx.coroutines.CancellationException) throw t
                showRestartDialog(RestartDialogState.NoRoot)
            } finally {
                checkingNoticeJob.cancel()
                rootChecking = false
            }
        }
    }
    fun executeScopeRestart() {
        showRestartDialog(RestartDialogState.Hidden)
        scope.launch {
            val ok = controller.restartScopeWithRoot()
            runtimeRefresh++
            if (!ok) showRestartDialog(RestartDialogState.Failed)
        }
    }
    fun selectPage(index: Int) {
        if (selectedTab == index) return
        selectedTab = index
        scope.launch {
            pagerState.animateScrollToPage(index, animationSpec = pagerSpring)
        }
    }

    var activeSubPage by remember { mutableStateOf(SubPage.None) }
    MiuixPageTransition(
        targetState = activeSubPage,
        depthOf = { it.depth },
        parentOf = { it.parent },
        predictiveBackEnabled = predictiveBackEnabled,
        onBack = {
            activeSubPage.parent?.let { activeSubPage = it }
        }
    ) { subPage ->
        when (subPage) {
            SubPage.License -> LicensePage(
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.None }
            )
            SubPage.LogViewer -> LogViewerPage(
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.None }
            )
            SubPage.Customization -> CustomizationPage(
                controller = controller,
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.None },
                onOpenMetricsSettings = { activeSubPage = SubPage.Metrics },
                onOpenBackgroundSettings = { activeSubPage = SubPage.Background }
            )
            SubPage.Metrics -> MetricsSettingsPage(
                controller = controller,
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.Customization }
            )
            SubPage.Background -> BackgroundSettingsPage(
                controller = controller,
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.Customization },
                onPickPortrait = {
                    pickPortrait.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                onPickLandscape = {
                    pickLandscape.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                }
            )
            SubPage.None -> {
    val darkUi = LocalPerfDark.current
    val bottomBackdrop = rememberBarBackdrop(barBlurEnabled)
    val navTabs = listOf(
        Triple(0, MiuixIcons.Home, tr("首页", "Home")),
        Triple(1, MiuixIcons.Settings, tr("设置", "Settings")),
        Triple(2, MiuixIcons.Info, tr("关于", "About"))
    )
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            when (navBarStyle) {
                NavBarStyle.Standard -> {
                    val displayMode = when (navBarLabelMode) {
                        NavBarLabelMode.IconOnly -> NavigationBarDisplayMode.IconOnly
                        NavBarLabelMode.IconAndText, NavBarLabelMode.TextOnly ->
                            NavigationBarDisplayMode.IconAndText
                    }
                    NavigationBar(
                        modifier = barBlurModifier(
                            backdrop = bottomBackdrop,
                            dark = darkUi,
                            target = BarBlurTarget.BottomBar
                        ),
                        color = if (bottomBackdrop != null) {
                            Color.Transparent
                        } else {
                            MiuixTheme.colorScheme.surface
                        },
                        showDivider = bottomBackdrop == null,
                        mode = displayMode
                    ) {
                        navTabs.forEach { (index, icon, label) ->
                            if (navBarLabelMode == NavBarLabelMode.TextOnly) {
                                NavigationBarTextItem(
                                    selected = selectedTab == index,
                                    onClick = { selectPage(index) },
                                    label = label
                                )
                            } else {
                                NavigationBarItem(
                                    selected = selectedTab == index,
                                    onClick = { selectPage(index) },
                                    icon = icon,
                                    label = label
                                )
                            }
                        }
                    }
                }
                NavBarStyle.Floating -> {
                    FloatingNavigationBar(
                        modifier = barBlurModifier(
                            backdrop = bottomBackdrop,
                            dark = darkUi,
                            target = BarBlurTarget.FloatingBar
                        ),
                        color = if (bottomBackdrop != null) {
                            Color.Transparent
                        } else {
                            MiuixTheme.colorScheme.surfaceContainer
                        }
                    ) {
                        navTabs.forEach { (index, icon, label) ->
                            when (navBarLabelMode) {
                                NavBarLabelMode.IconOnly -> {
                                    FloatingNavigationBarItem(
                                        selected = selectedTab == index,
                                        onClick = { selectPage(index) },
                                        icon = icon,
                                        label = label
                                    )
                                }
                                NavBarLabelMode.IconAndText -> {
                                    FloatingNavigationBarIconAndTextItem(
                                        selected = selectedTab == index,
                                        onClick = { selectPage(index) },
                                        icon = icon,
                                        label = label
                                    )
                                }
                                NavBarLabelMode.TextOnly -> {
                                    FloatingNavigationBarTextItem(
                                        selected = selectedTab == index,
                                        onClick = { selectPage(index) },
                                        label = label
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { outerPadding ->
        val bottomPadding = outerPadding.calculateBottomPadding()
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .barBackdropSource(bottomBackdrop),
            flingBehavior = pagerFlingBehavior,
            overscrollEffect = null
        ) { page ->
            when (page) {
                0 -> PageScaffold(
                    title = "HyperSidebar",
                    bottomPadding = bottomPadding,
                    onRestartClick = { requestRestartScope() }
                ) { padding, behavior ->
                    HomePage(
                        controller = controller,
                        runtime = runtime,
                        cardColors = cardColors,
                        contentPadding = padding,
                        scrollBehavior = behavior
                    ) { runtimeRefresh++ }
                }
                1 -> PageScaffold(
                    title = tr("设置", "Settings"),
                    bottomPadding = bottomPadding,
                    onRestartClick = { requestRestartScope() }
                ) { padding, behavior ->
                    SettingsPage(
                        controller = controller,
                        cardColors = cardColors,
                        contentPadding = padding,
                        scrollBehavior = behavior,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        navBarStyle = navBarStyle,
                        onNavBarStyleChange = onNavBarStyleChange,
                        navBarLabelMode = navBarLabelMode,
                        onNavBarLabelModeChange = onNavBarLabelModeChange,
                        barBlurEnabled = barBlurEnabled,
                        onBarBlurChange = onBarBlurChange,
                        barMaterialStyle = barMaterialStyle,
                        onBarMaterialStyleChange = onBarMaterialStyleChange,
                        predictiveBackEnabled = predictiveBackEnabled,
                        onPredictiveBackChange = onPredictiveBackChange,
                        language = language,
                        onLanguageChange = onLanguageChange,
                        onOpenCustomization = { activeSubPage = SubPage.Customization },
                        onOpenLogViewer = { activeSubPage = SubPage.LogViewer }
                    )
                }
                else -> PageScaffold(
                    title = tr("关于", "About"),
                    bottomPadding = bottomPadding,
                    onRestartClick = { requestRestartScope() }
                ) { padding, behavior ->
                    AboutPage(
                        cardColors = cardColors,
                        contentPadding = padding,
                        scrollBehavior = behavior,
                        onOpenLicenses = { activeSubPage = SubPage.License }
                    )
                }
            }
        }
    }
            }
        }
    }

    val showRestartDialog = restartDialog != RestartDialogState.Hidden
    val restartDialogTitle = when (renderedRestartDialog) {
        RestartDialogState.Checking -> tr("正在检查root权限", "Checking root access")
        RestartDialogState.NoRoot -> tr("未获取root权限", "Root access not granted")
        RestartDialogState.Confirm -> tr("确认重启作用域应用？", "Restart scoped apps?")
        RestartDialogState.Failed -> tr("重启失败", "Restart failed")
        RestartDialogState.Hidden -> ""
    }
    val restartDialogSummary = when (renderedRestartDialog) {
        RestartDialogState.Checking -> tr(
            "请在弹出的 root 授权窗口中允许本模块。",
            "Allow this module in the root authorization window."
        )
        RestartDialogState.NoRoot -> tr(
            "重启作用域需要 root 权限，当前未获取。",
            "Restarting the scope requires root access, which is not available."
        )
        RestartDialogState.Confirm -> tr(
            "重启后相关应用会暂时关闭，并在下次使用时重新启动。",
            "Scoped apps will close temporarily and restart when used again."
        )
        RestartDialogState.Failed -> controller.message
            ?: tr("无法执行重启作用域命令", "Could not execute the scope restart command")
        RestartDialogState.Hidden -> ""
    }
    WindowDialog(
        show = showRestartDialog,
        title = restartDialogTitle,
        summary = restartDialogSummary,
        onDismissRequest = {
            if (restartDialog != RestartDialogState.Checking) {
                showRestartDialog(RestartDialogState.Hidden)
            }
        }
    ) {
        when (renderedRestartDialog) {
            RestartDialogState.Checking -> {
                Text(
                    text = tr("请稍候…", "Please wait…"),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
            RestartDialogState.NoRoot, RestartDialogState.Failed -> {
                Button(
                    onClick = { showRestartDialog(RestartDialogState.Hidden) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text(tr("确定", "OK"))
                }
            }
            RestartDialogState.Confirm -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = tr("手机管家", "Security Center"),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { showRestartDialog(RestartDialogState.Hidden) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors()
                        ) {
                            Text(tr("取消", "Cancel"))
                        }
                        Button(
                            onClick = { executeScopeRestart() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColorsPrimary()
                        ) {
                            Text(tr("重启", "Restart"))
                        }
                    }
                }
            }
            RestartDialogState.Hidden -> Unit
        }
    }
}

private enum class RestartDialogState {
    Hidden,
    Checking,
    NoRoot,
    Confirm,
    Failed
}

private enum class RuntimeIcon {
    Check,
    CircleExclamation,
    WarningTriangle
}

private sealed class UpdateUiState {
    object Idle : UpdateUiState()
    object Checking : UpdateUiState()
    object UpToDate : UpdateUiState()
    object NoRelease : UpdateUiState()
    object Failed : UpdateUiState()
    data class Available(val version: String, val releaseUrl: String) : UpdateUiState()
}

@Composable
private fun RowScope.NavigationBarTextItem(
    selected: Boolean,
    onClick: () -> Unit,
    label: String
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val alpha = when {
        selected && pressed -> NavigationBarDefaults.SelectedPressedAlpha
        selected -> 1f
        pressed -> NavigationBarDefaults.UnselectedPressedAlpha
        else -> NavigationBarDefaults.UnselectedAlpha
    }
    Box(
        modifier = Modifier
            .weight(1f)
            .height(NavigationBarDefaults.ItemHeight)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = MiuixTheme.colorScheme.onSurfaceContainer.copy(alpha = alpha),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FloatingNavigationBarIconAndTextItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: String
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val alpha = when {
        selected && pressed -> FloatingNavigationBarDefaults.SelectedPressedAlpha
        selected -> 1f
        pressed -> FloatingNavigationBarDefaults.UnselectedPressedAlpha
        else -> FloatingNavigationBarDefaults.UnselectedAlpha
    }
    val tint = MiuixTheme.colorScheme.onSurfaceContainer.copy(alpha = alpha)
    Column(
        modifier = Modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(24.dp),
            tint = tint
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FloatingNavigationBarTextItem(
    selected: Boolean,
    onClick: () -> Unit,
    label: String
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val alpha = when {
        selected && pressed -> FloatingNavigationBarDefaults.SelectedPressedAlpha
        selected -> 1f
        pressed -> FloatingNavigationBarDefaults.UnselectedPressedAlpha
        else -> FloatingNavigationBarDefaults.UnselectedAlpha
    }
    Box(
        modifier = Modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = MiuixTheme.colorScheme.onSurfaceContainer.copy(alpha = alpha),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PageScaffold(
    title: String,
    bottomPadding: Dp,
    onRestartClick: () -> Unit,
    content: @Composable (PaddingValues, ScrollBehavior) -> Unit
) {
    val scrollBehavior = MiuixScrollBehavior()
    val darkUi = LocalPerfDark.current
    val layoutDirection = LocalLayoutDirection.current
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = title,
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
        val mergedPadding = PaddingValues(
            start = innerPadding.calculateStartPadding(layoutDirection),
            top = innerPadding.calculateTopPadding(),
            end = innerPadding.calculateEndPadding(layoutDirection),
            bottom = innerPadding.calculateBottomPadding() + bottomPadding
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .barBackdropSource(topBackdrop)
        ) {
            content(mergedPadding, scrollBehavior)
        }
    }
}

@Composable
private fun HomePage(
    controller: AppController,
    runtime: RuntimeStatus,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    onRefreshRuntime: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = contentPadding,
        overscrollEffect = null
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                RuntimeCard(runtime, controller.enabled, onRefreshRuntime)
                Spacer(Modifier.height(12.dp))
                SmallTitle(
                    text = tr("设备信息", "Device information"),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                )
                DeviceInfoCard(runtime, cardColors)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun CircleExclamationIcon(
    modifier: Modifier = Modifier,
    tint: Color
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = s * 0.40f
        val stroke = s * 0.085f
        drawCircle(
            color = tint,
            radius = radius,
            center = center,
            style = Stroke(stroke)
        )
        drawLine(
            color = tint,
            start = Offset(center.x, center.y - radius * 0.52f),
            end = Offset(center.x, center.y + radius * 0.14f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = tint,
            radius = stroke * 0.60f,
            center = Offset(center.x, center.y + radius * 0.45f)
        )
    }
}

@Composable
private fun RuntimeCard(
    runtime: RuntimeStatus,
    themeEnabled: Boolean,
    onRefresh: () -> Unit
) {
    val loaded = runtime.targetLoaded
    val connected = runtime.serviceConnected
    val darkUi = LocalPerfDark.current
    val title: String
    val subtitle: String
    val detail: String
    val background: Color
    val contentColor: Color
    val iconType: RuntimeIcon
    val iconTint: Color

    when {
        !connected -> {
            title = tr("模块未激活", "Module inactive")
            subtitle = tr("未连接到 Xposed 框架服务", "Not connected to the Xposed framework service")
            detail = tr("请检查 LSPosed 是否已启用本模块", "Check that this module is enabled in LSPosed")
            background = if (darkUi) Color(0xFF2D0A08) else Color(0xFFFFDAD6)
            contentColor = if (darkUi) Color(0xFFFFDAD6) else Color(0xFF5A1410)
            iconType = RuntimeIcon.CircleExclamation
            iconTint = if (darkUi) Color(0xFFE53935) else Color(0xFFD32F2F)
        }
        runtime.error != null -> {
            title = tr("状态读取失败", "Failed to read status")
            subtitle = runtime.error
            detail = tr("Xposed 框架已连接", "Xposed framework connected")
            background = if (darkUi) Color(0xFF2D0A08) else Color(0xFFFFDAD6)
            contentColor = if (darkUi) Color(0xFFFFDAD6) else Color(0xFF5A1410)
            iconType = RuntimeIcon.CircleExclamation
            iconTint = if (darkUi) Color(0xFFE53935) else Color(0xFFD32F2F)
        }
        !runtime.scopeEnabled -> {
            title = tr("未授予作用域", "Scope not enabled")
            subtitle = tr("请在 LSPosed 中勾选手机管家", "Select Security Center in LSPosed")
            detail = listOfNotNull(runtime.frameworkName, runtime.frameworkVersion)
                .joinToString(" ")
            background = if (darkUi) Color(0xFF2D0A08) else Color(0xFFFFDAD6)
            contentColor = if (darkUi) Color(0xFFFFDAD6) else Color(0xFF5A1410)
            iconType = RuntimeIcon.CircleExclamation
            iconTint = if (darkUi) Color(0xFFE53935) else Color(0xFFD32F2F)
        }
        !loaded -> {
            title = tr("等待手机管家进程", "Waiting for Security Center process")
            subtitle = tr("Xposed 已连接，作用域已开启", "Xposed connected and scope enabled")
            detail = tr("打开一次游戏工具箱后加载模块", "Open the Game Toolbox once to load the module")
            background = if (darkUi) Color(0xFF352C16) else Color(0xFFFFF3D6)
            contentColor = if (darkUi) Color(0xFFFFE7B0) else Color(0xFF6A4A00)
            iconType = RuntimeIcon.WarningTriangle
            iconTint = if (darkUi) Color(0xFFF4C76B) else Color(0xFFB26A00)
        }
        else -> {
            title = tr("模块已加载", "Module loaded")
            subtitle = if (themeEnabled) {
                tr("Xposed 已激活 · 手机管家已响应", "Xposed active · Security Center responding")
            } else {
                tr("Xposed 已激活 · 主题总开关已关闭", "Xposed active · master switch is off")
            }
            detail = listOfNotNull(runtime.frameworkName, runtime.frameworkVersion)
                .joinToString(" ") + " · " + tr(
                "${runtime.targetProcessCount} 个进程",
                "${runtime.targetProcessCount} processes"
            )
            background = if (darkUi) Color(0xFF1A3825) else Color(0xFFDFFAE4)
            contentColor = MiuixTheme.colorScheme.onSurfaceContainer
            iconType = RuntimeIcon.Check
            iconTint = Color(0xFF36D167)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(
                color = background,
                contentColor = contentColor
            ),
            onClick = onRefresh,
            showIndication = true,
            pressFeedbackType = PressFeedbackType.Tilt
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .offset(27.dp, 31.dp),
                    contentAlignment = Alignment.BottomEnd
                ) {
                    when (iconType) {
                        RuntimeIcon.Check -> Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(110.dp),
                            tint = iconTint
                        )
                        RuntimeIcon.CircleExclamation -> CircleExclamationIcon(
                            modifier = Modifier.size(110.dp),
                            tint = iconTint
                        )
                        RuntimeIcon.WarningTriangle -> Icon(
                            imageVector = Icons.Outlined.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(110.dp),
                            tint = iconTint
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp, 14.dp),
                    contentAlignment = Alignment.TopStart
                ) {
                    Column(modifier = Modifier.padding(end = 64.dp)) {
                        Text(
                            text = title,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = contentColor
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = subtitle,
                            fontSize = 15.sp,
                            color = contentColor
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = detail,
                            fontSize = 14.sp,
                            color = contentColor.copy(alpha = 0.78f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceInfoCard(
    runtime: RuntimeStatus,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors
) {
    val context = LocalContext.current
    val english = LocalAppEnglish.current
    val device = remember(english) { detailedDeviceModel(context) }
    val android = "${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}"
    val securityCenter = remember(english) {
        try {
            val info = context.packageManager.getPackageInfo("com.miui.securitycenter", 0)
            info.versionName ?: if (english) "Unknown" else "未知"
        } catch (_: PackageManager.NameNotFoundException) {
            if (english) "Not installed/Unknown" else "未安装/未知"
        }
    }
    val xposed = if (runtime.serviceConnected) {
        listOfNotNull(runtime.frameworkName, runtime.frameworkVersion).joinToString(" ")
    } else {
        tr("未连接", "Not connected")
    }
    val scope = when {
        !runtime.serviceConnected -> tr("Xposed 未连接", "Xposed not connected")
        runtime.scopeEnabled -> tr("已勾选手机管家", "Security Center selected")
        else -> tr("未勾选", "Not selected")
    }
    val target = when {
        !runtime.serviceConnected -> "—"
        runtime.targetLoaded -> tr(
            "已加载 ${runtime.targetProcessCount} 个进程",
            "Loaded ${runtime.targetProcessCount} processes"
        )
        else -> tr("未检测到", "Not detected")
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(modifier = Modifier.padding(16.dp)) {
                InfoText(MiuixIcons.Phone, tr("设备型号", "Device model"), device)
                InfoText(MiuixIcons.Info, tr("系统版本", "Android version"), android)
                InfoText(MiuixIcons.Lock, tr("手机管家", "Security Center"), securityCenter)
                InfoText(
                    MiuixIcons.Settings,
                    tr("模块版本", "Module version"),
                    "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    bottomPadding = 0.dp
                )
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(modifier = Modifier.padding(16.dp)) {
                InfoText(MiuixIcons.Link, "Xposed", xposed.ifBlank { tr("未知", "Unknown") })
                InfoText(MiuixIcons.Folder, tr("作用域", "Scope"), scope)
                InfoText(MiuixIcons.Info, tr("进程", "Processes"), target, bottomPadding = 0.dp)
            }
        }
    }
}

@Composable
private fun InfoText(
    icon: ImageVector,
    title: String,
    content: String,
    bottomPadding: androidx.compose.ui.unit.Dp = 24.dp
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = bottomPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            modifier = Modifier
                .padding(end = 12.dp)
                .size(24.dp),
            tint = MiuixTheme.colorScheme.onSurface
        )
        Column {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface
            )
            Text(
                text = content,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun SettingsPage(
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    themeMode: AppThemeMode,
    onThemeModeChange: (AppThemeMode) -> Unit,
    navBarStyle: NavBarStyle,
    onNavBarStyleChange: (NavBarStyle) -> Unit,
    navBarLabelMode: NavBarLabelMode,
    onNavBarLabelModeChange: (NavBarLabelMode) -> Unit,
    barBlurEnabled: Boolean,
    onBarBlurChange: (Boolean) -> Unit,
    barMaterialStyle: BarMaterialStyle,
    onBarMaterialStyleChange: (BarMaterialStyle) -> Unit,
    predictiveBackEnabled: Boolean,
    onPredictiveBackChange: (Boolean) -> Unit,
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    onOpenCustomization: () -> Unit,
    onOpenLogViewer: () -> Unit
) {
    val canEdit = controller.service != null
    val english = LocalAppEnglish.current
    val blurSupported = remember { isBarBlurSupported() }
    var showIssueSheet by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = contentPadding,
        overscrollEffect = null
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                if (!canEdit) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.defaultColors(
                            color = Color(0xFF352C16),
                            contentColor = Color(0xFFFFE3A3)
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = tr(
                                    "Xposed 服务未连接，设置暂时无法保存到手机管家。请先启用模块并重启相关进程。",
                                    "Xposed service is not connected. Settings cannot be saved to Security Center yet. Enable the module and restart the relevant process first."
                                ),
                                fontSize = 13.sp
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }

                SmallTitle(
                    text = tr("模块", "Module"),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                )
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                    SwitchPreference(
                        checked = controller.enabled,
                        onCheckedChange = { controller.updateEnabled(it) },
                        title = tr("总开关", "Master switch"),
                        summary = tr(
                            "开启使用模块自定义；关闭保持原厂界面，重新打开侧边栏生效",
                            "Enable module customizations; disable to keep the stock UI. Reopen the sidebar to apply."
                        ),
                        enabled = canEdit
                    )
                }

                Spacer(Modifier.height(12.dp))
                SmallTitle(
                    text = tr("自定义", "Customization"),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                )
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                    ArrowPreference(
                        title = tr("自定义选项", "Customization"),
                        summary = tr("曲线图表、性能数据、背景自定义", "Curve chart, metrics, background"),
                        onClick = onOpenCustomization
                    )
                }

                Spacer(Modifier.height(12.dp))
                SmallTitle(
                    text = tr("外观", "Appearance"),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                )
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                    WindowDropdownPreference(
                        title = tr("主题模式", "Theme mode"),
                        summary = themeMode.label(english),
                        items = AppThemeMode.entries.map { it.label(english) },
                        selectedIndex = AppThemeMode.entries.indexOf(themeMode),
                        onSelectedIndexChange = { index ->
                            onThemeModeChange(AppThemeMode.entries[index])
                        }
                    )
                    WindowDropdownPreference(
                        title = tr("底部导航栏样式", "Bottom navigation bar style"),
                        summary = navBarStyle.label(english),
                        items = NavBarStyle.entries.map { it.label(english) },
                        selectedIndex = NavBarStyle.entries.indexOf(navBarStyle),
                        onSelectedIndexChange = { index ->
                            onNavBarStyleChange(NavBarStyle.entries[index])
                        }
                    )
                    WindowDropdownPreference(
                        title = tr("底部导航栏标签显示方式", "Bottom bar label display"),
                        summary = navBarLabelMode.label(english),
                        items = NavBarLabelMode.entries.map { it.label(english) },
                        selectedIndex = NavBarLabelMode.entries.indexOf(navBarLabelMode),
                        onSelectedIndexChange = { index ->
                            onNavBarLabelModeChange(NavBarLabelMode.entries[index])
                        }
                    )
                    SwitchPreference(
                        checked = barBlurEnabled && blurSupported,
                        onCheckedChange = onBarBlurChange,
                        title = tr("启用模糊效果", "Enable blur effect"),
                        summary = if (blurSupported) {
                            tr("为顶栏和底栏启用毛玻璃模糊效果", "Enable frosted glass blur for top and bottom bars")
                        } else {
                            tr("当前系统不支持实时模糊（需 Android 13+）", "Real-time blur requires Android 13+")
                        },
                        enabled = blurSupported
                    )
                    WindowDropdownPreference(
                        title = tr("材质风格", "Material style"),
                        summary = barMaterialStyle.label(english),
                        items = BarMaterialStyle.entries.map { it.label(english) },
                        selectedIndex = BarMaterialStyle.entries.indexOf(barMaterialStyle),
                        onSelectedIndexChange = { index ->
                            onBarMaterialStyleChange(BarMaterialStyle.entries[index])
                        },
                        enabled = barBlurEnabled && blurSupported
                    )
                    SwitchPreference(
                        checked = predictiveBackEnabled,
                        onCheckedChange = onPredictiveBackChange,
                        title = tr("预测性返回动画", "Predictive back animation"),
                        summary = tr(
                            "侧滑返回时跟随手势预览上一页",
                            "Follow swipe gesture to preview the previous page"
                        )
                    )
                }

                Spacer(Modifier.height(12.dp))
                SmallTitle(
                    text = tr("语言", "Language"),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                )
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                    WindowDropdownPreference(
                        title = tr("应用语言", "App language"),
                        summary = language.label(english),
                        items = AppLanguage.entries.map { it.label(english) },
                        selectedIndex = AppLanguage.entries.indexOf(language),
                        onSelectedIndexChange = { index ->
                            onLanguageChange(AppLanguage.entries[index])
                        }
                    )
                }

                Spacer(Modifier.height(12.dp))
                SmallTitle(
                    text = tr("故障排查", "Troubleshooting"),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                )
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                    WindowDropdownPreference(
                        title = tr("日志输出等级", "Log output level"),
                        summary = logLevelLabel(controller.logOutputLevel, english),
                        items = LogOutputLevel.entries.map { logLevelLabel(it, english) },
                        selectedIndex = LogOutputLevel.entries.indexOf(controller.logOutputLevel),
                        onSelectedIndexChange = { index ->
                            controller.updateLogOutputLevel(LogOutputLevel.entries[index])
                        }
                    )
                    ArrowPreference(
                        title = tr("查看日志", "View logs"),
                        summary = tr(
                            "查看、筛选、导出与分享应用及 Xposed 日志",
                            "View, filter, export, and share app and Xposed logs"
                        ),
                        onClick = onOpenLogViewer
                    )
                    ArrowPreference(
                        title = tr("提交问题反馈", "Report an issue"),
                        summary = tr(
                            "附带设备信息与诊断日志前往 GitHub 提交 Issue",
                            "Open GitHub Issues with device info and diagnostic logs"
                        ),
                        onClick = { showIssueSheet = true }
                    )
                }

                val message = controller.message
                if (message != null) {
                    Text(
                        text = message,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onBackgroundVariant,
                        modifier = Modifier.padding(top = 10.dp, start = 4.dp)
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    GitHubIssueFeedbackSheet(
        show = showIssueSheet,
        cardColors = cardColors,
        onDismiss = { showIssueSheet = false }
    )
}

private enum class SubPage(val depth: Int) {
    None(0),
    Customization(1),
    License(1),
    LogViewer(1),
    Metrics(2),
    Background(2);

    val parent: SubPage?
        get() = when (this) {
            None -> null
            Customization, License, LogViewer -> None
            Metrics, Background -> Customization
        }
}

private fun logLevelLabel(level: LogOutputLevel, english: Boolean): String = when (level) {
    LogOutputLevel.NORMAL -> if (english) "General logs" else "一般日志"
    LogOutputLevel.OFF -> if (english) "Disable log output" else "禁用日志输出"
}

@Composable
private fun CustomizationPage(
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    onBack: () -> Unit,
    onOpenMetricsSettings: () -> Unit,
    onOpenBackgroundSettings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val canEdit = controller.service != null
    val english = LocalAppEnglish.current
    val scrollBehavior = MiuixScrollBehavior()
    val darkUi = LocalPerfDark.current
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)
    var showResetDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = tr("自定义选项", "Customization"),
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
                    SmallTitle(
                        text = tr("曲线图表", "1-minute chart"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        WindowDropdownPreference(
                            title = tr("1 分钟曲线内容", "1-minute curve metric"),
                            summary = chartMetricLabel(controller.chartMetric, english),
                            items = ChartMetric.entries.map { chartMetricLabel(it, english) },
                            selectedIndex = ChartMetric.entries.indexOf(controller.chartMetric),
                            onSelectedIndexChange = { index ->
                                controller.updateChartMetric(ChartMetric.entries[index])
                            },
                            enabled = canEdit
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("性能数据", "Performance metrics"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    val selectedMetricNames = SidebarMetric.entries
                        .filter { it in controller.visibleMetrics }
                        .map { metricShortLabel(it, english) }
                    val metricsSummary = when {
                        controller.detailedCoreUsage -> tr("详细核心利用率", "Detailed CPU core usage")
                        selectedMetricNames.isEmpty() -> tr("已隐藏全部指标", "All metrics hidden")
                        else -> selectedMetricNames.joinToString(if (english) ", " else "、")
                    }
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ArrowPreference(
                            title = tr("显示数据", "Display metrics"),
                            summary = metricsSummary,
                            onClick = onOpenMetricsSettings,
                            enabled = canEdit
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("背景自定义", "Background"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        SwitchPreference(
                            checked = controller.backgroundEnabled,
                            onCheckedChange = { controller.updateBackgroundEnabled(it) },
                            title = tr("启用自定义背景", "Enable custom background"),
                            summary = tr(
                                "显示在侧边栏内容后方，可调不透明度",
                                "Shown behind sidebar content; opacity is adjustable"
                            ),
                            enabled = canEdit
                        )
                    }
                    if (controller.backgroundEnabled) {
                        Spacer(Modifier.height(12.dp))
                        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                            ArrowPreference(
                                title = tr("自定义背景设置", "Custom background settings"),
                                summary = tr(
                                    "效果预览、不透明度、竖屏/横屏图片",
                                    "Preview, opacity, portrait and landscape images"
                                ),
                                startAction = {
                                    Icon(
                                        imageVector = MiuixIcons.Photos,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .size(24.dp)
                                    )
                                },
                                onClick = onOpenBackgroundSettings,
                                enabled = canEdit
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("重置", "Reset"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    val canResetCustomization = canEdit && (
                        controller.chartMetric != ChartMetric.DEFAULT ||
                            controller.detailedCoreUsage ||
                            controller.visibleMetrics != SidebarMetric.DEFAULT_ENABLED ||
                            controller.backgroundEnabled ||
                            controller.hasPortrait ||
                            controller.hasLandscape ||
                            kotlin.math.abs(
                                controller.backgroundOpacity - ThemePrefs.DEFAULT_BACKGROUND_OPACITY
                            ) > 0.005f
                        )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ArrowPreference(
                            title = tr("恢复默认设置", "Reset to default settings"),
                            summary = tr(
                                "恢复默认曲线图表、显示指标，并关闭和清除自定义背景",
                                "Restore default curve chart and metrics, and disable/clear custom backgrounds"
                            ),
                            startAction = {
                                Icon(
                                    imageVector = MiuixIcons.Reset,
                                    contentDescription = null,
                                    tint = if (canResetCustomization) {
                                        MiuixTheme.colorScheme.onSurface
                                    } else {
                                        MiuixTheme.colorScheme.disabledOnSecondaryVariant
                                    },
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .size(22.dp)
                                )
                            },
                            onClick = { showResetDialog = true },
                            enabled = canResetCustomization
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    WindowDialog(
        show = showResetDialog,
        title = tr("恢复默认设置", "Reset to default settings"),
        summary = tr(
            "恢复默认配置将清除所有更改，确定继续吗？",
            "Restoring default settings will clear all changes. Continue?"
        ),
        onDismissRequest = { showResetDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showResetDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    showResetDialog = false
                    scope.launch { controller.resetCustomizationSettings() }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()
            ) {
                Text(tr("恢复默认", "Reset"))
            }
        }
    }
}

private fun chartMetricLabel(metric: ChartMetric, english: Boolean): String = when (metric) {
    ChartMetric.FPS -> if (english) "Frame rate (FPS)" else "帧率（FPS）"
    ChartMetric.SOC_TEMP -> if (english) "SoC temperature (°C)" else "SoC 温度（°C）"
    ChartMetric.BATTERY_TEMP -> if (english) "Battery temperature (°C)" else "电池温度（°C）"
    ChartMetric.CHARGE_POWER -> if (english) "Charge / discharge power (W)" else "充放电功率（W）"
    ChartMetric.FAN_RPM -> if (english) "Fan speed (RPM)" else "风扇转速（RPM）"
    ChartMetric.PING -> if (english) "Network latency (ms)" else "网络延迟（ms）"
}

private fun metricShortLabel(metric: SidebarMetric, english: Boolean): String = when (metric) {
    SidebarMetric.CPU -> "CPU"
    SidebarMetric.MEMORY -> if (english) "RAM" else "内存"
    SidebarMetric.GPU -> "GPU"
    SidebarMetric.FAN -> if (english) "Fan" else "风扇"
    SidebarMetric.SOC_TEMP -> if (english) "SoC Temp" else "SoC 温度"
    SidebarMetric.BATTERY_TEMP -> if (english) "Battery Temp" else "电池温度"
    SidebarMetric.CHARGE_POWER -> if (english) "Charge Power" else "充电功率"
}

@Composable
private fun MetricsSettingsPage(
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    onBack: () -> Unit
) {
    val canEdit = controller.service != null
    val scrollBehavior = MiuixScrollBehavior()
    val darkUi = LocalPerfDark.current
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)
    var showResetDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = tr("显示数据", "Display metrics"),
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
                    val normalMetricsEditable = canEdit && !controller.detailedCoreUsage

                    SmallTitle(
                        text = tr("核心监控模式", "Core monitor mode"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        SwitchPreference(
                            checked = controller.detailedCoreUsage,
                            onCheckedChange = { controller.updateDetailedCoreUsage(it) },
                            title = tr("显示详细核心利用率", "Detailed CPU core usage"),
                            summary = tr(
                                "开启后仅显示各 CPU 核心实时利用率（%），其余指标开关将不可调整",
                                "Shows only per-core CPU utilization (%) and disables all other metric toggles"
                            ),
                            enabled = canEdit
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("侧边栏指标", "Sidebar metrics"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        SwitchPreference(
                            checked = SidebarMetric.CPU in controller.visibleMetrics,
                            onCheckedChange = { controller.updateMetricEnabled(SidebarMetric.CPU, it) },
                            title = tr("CPU 占用率", "CPU usage"),
                            summary = tr("显示实时 CPU 利用率（%）", "Real-time CPU utilization (%)"),
                            enabled = normalMetricsEditable
                        )
                        SwitchPreference(
                            checked = SidebarMetric.MEMORY in controller.visibleMetrics,
                            onCheckedChange = { controller.updateMetricEnabled(SidebarMetric.MEMORY, it) },
                            title = tr("内存占用率", "Memory usage"),
                            summary = tr("显示实时内存占用率（%）", "Real-time memory usage (%)"),
                            enabled = normalMetricsEditable
                        )
                        SwitchPreference(
                            checked = SidebarMetric.GPU in controller.visibleMetrics,
                            onCheckedChange = { controller.updateMetricEnabled(SidebarMetric.GPU, it) },
                            title = tr("GPU 占用率", "GPU usage"),
                            summary = tr("显示实时 GPU 利用率（%）", "Real-time GPU utilization (%)"),
                            enabled = normalMetricsEditable
                        )
                        SwitchPreference(
                            checked = SidebarMetric.FAN in controller.visibleMetrics,
                            onCheckedChange = { controller.updateMetricEnabled(SidebarMetric.FAN, it) },
                            title = tr("风扇转速", "Fan speed"),
                            summary = tr(
                                "显示实时转速（RPM），无风扇机型或关闭时显示无数据",
                                "Real-time speed (RPM); shows No Data when off or unsupported"
                            ),
                            enabled = normalMetricsEditable
                        )
                        SwitchPreference(
                            checked = SidebarMetric.SOC_TEMP in controller.visibleMetrics,
                            onCheckedChange = { controller.updateMetricEnabled(SidebarMetric.SOC_TEMP, it) },
                            title = tr("SoC 温度", "SoC temperature"),
                            summary = tr("显示芯片热区峰值温度（°C）", "Real-time peak SoC temperature (°C)"),
                            enabled = normalMetricsEditable
                        )
                        SwitchPreference(
                            checked = SidebarMetric.BATTERY_TEMP in controller.visibleMetrics,
                            onCheckedChange = { controller.updateMetricEnabled(SidebarMetric.BATTERY_TEMP, it) },
                            title = tr("电池温度", "Battery temperature"),
                            summary = tr("显示系统电池温度（°C）", "Real-time battery temperature (°C)"),
                            enabled = normalMetricsEditable
                        )
                        SwitchPreference(
                            checked = SidebarMetric.CHARGE_POWER in controller.visibleMetrics,
                            onCheckedChange = { controller.updateMetricEnabled(SidebarMetric.CHARGE_POWER, it) },
                            title = tr("充电功率", "Charging power"),
                            summary = tr(
                                "显示充电实时功率（W），未充电显示无数据",
                                "Real-time charging power (W); shows No Data when unplugged"
                            ),
                            enabled = normalMetricsEditable
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    val canReset = canEdit && (
                        controller.detailedCoreUsage ||
                            controller.visibleMetrics != SidebarMetric.DEFAULT_ENABLED
                        )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ArrowPreference(
                            title = tr("恢复默认显示项", "Reset to default metrics"),
                            summary = tr(
                                "关闭详细核心利用率，并恢复默认指标（CPU、内存、GPU、风扇）",
                                "Disable detailed core usage and restore default metrics (CPU, RAM, GPU, Fan)"
                            ),
                            startAction = {
                                Icon(
                                    imageVector = MiuixIcons.Reset,
                                    contentDescription = null,
                                    tint = if (canReset) {
                                        MiuixTheme.colorScheme.onSurface
                                    } else {
                                        MiuixTheme.colorScheme.disabledOnSecondaryVariant
                                    },
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .size(22.dp)
                                )
                            },
                            onClick = { showResetDialog = true },
                            enabled = canReset
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    WindowDialog(
        show = showResetDialog,
        title = tr("恢复默认显示项？", "Reset to default metrics?"),
        summary = tr(
            "将关闭详细核心利用率，并将侧边栏指标恢复为 CPU、内存、GPU、风扇。",
            "This will disable detailed CPU core usage and restore CPU, RAM, GPU, and Fan."
        ),
        onDismissRequest = { showResetDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showResetDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    showResetDialog = false
                    controller.resetMetricSettings()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()
            ) {
                Text(tr("恢复默认", "Reset"))
            }
        }
    }
}

@Composable
private fun BackgroundSettingsPage(
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    onBack: () -> Unit,
    onPickPortrait: () -> Unit,
    onPickLandscape: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val canEdit = controller.service != null && !controller.busy
    val scrollBehavior = MiuixScrollBehavior()
    val darkUi = LocalPerfDark.current
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)
    val configuration = LocalConfiguration.current
    var previewLandscape by remember {
        mutableStateOf(
            configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        )
    }
    LaunchedEffect(Unit) {
        while (true) {
            controller.refreshCapturedPreviews()
            delay(1000L)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = tr("自定义背景", "Custom background"),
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
                    BackgroundPreviewCard(
                        controller = controller,
                        cardColors = cardColors,
                        landscape = previewLandscape,
                        onLandscapeChange = { previewLandscape = it }
                    )
                    Spacer(Modifier.height(12.dp))
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        SliderPreference(
                            value = controller.backgroundOpacity,
                            onValueChange = { controller.updateBackgroundOpacity(it) },
                            modifier = Modifier.fillMaxWidth(),
                            title = tr("不透明度", "Opacity"),
                            summary = "${(controller.backgroundOpacity * 100).roundToInt()}%",
                            enabled = controller.service != null,
                            valueRange = 0f..1f
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        val portraitStatus = when {
                            !controller.hasPortrait -> tr("未设置", "Not set")
                            controller.portraitMediaType == BackgroundMediaType.VIDEO ->
                                tr("已设置（视频）", "Set (Video)")
                            else -> tr("已设置（图片）", "Set (Image)")
                        }
                        val landscapeStatus = when {
                            !controller.hasLandscape -> tr("未设置", "Not set")
                            controller.landscapeMediaType == BackgroundMediaType.VIDEO ->
                                tr("已设置（视频）", "Set (Video)")
                            else -> tr("已设置（图片）", "Set (Image)")
                        }
                        ArrowPreference(
                            title = tr("竖屏侧边栏背景", "Portrait sidebar background"),
                            summary = (
                                controller.capturedSizeLabel(BackgroundKind.PORTRAIT)
                                    ?.let { tr("真实 $it · ", "Real $it · ") }
                                    ?: tr("未抓取真实尺寸 · ", "Real size not captured · ")
                                ) + portraitStatus,
                            startAction = {
                                BackgroundThumb(
                                    preview = controller.portraitPreview,
                                    isVideo = controller.hasPortrait &&
                                        controller.portraitMediaType == BackgroundMediaType.VIDEO
                                )
                            },
                            onClick = onPickPortrait,
                            enabled = canEdit
                        )
                        ArrowPreference(
                            title = tr("横屏侧边栏背景", "Landscape sidebar background"),
                            summary = (
                                controller.capturedSizeLabel(BackgroundKind.LANDSCAPE)
                                    ?.let { tr("真实 $it · ", "Real $it · ") }
                                    ?: tr("未抓取真实尺寸 · ", "Real size not captured · ")
                                ) + landscapeStatus,
                            startAction = {
                                BackgroundThumb(
                                    preview = controller.landscapePreview,
                                    isVideo = controller.hasLandscape &&
                                        controller.landscapeMediaType == BackgroundMediaType.VIDEO
                                )
                            },
                            onClick = onPickLandscape,
                            enabled = canEdit
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            scope.launch { controller.resetBackground() }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = canEdit,
                        colors = ButtonDefaults.buttonColors(
                            color = MiuixTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MiuixTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Reset,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(tr("恢复默认", "Reset to default"))
                    }
                    Text(
                        text = tr(
                            "支持图片与视频，裁切比例跟随抓取到的真实侧边栏宽高比；未抓到对应方向时暂用默认比例。",
                            "Supports images and videos. The crop ratio follows the captured real sidebar ratio; if that orientation is not captured, the default ratio is used."
                        ),
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 12.dp, start = 4.dp, end = 4.dp)
                    )
                    val message = controller.message
                    if (message != null) {
                        Text(
                            text = message,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackgroundVariant,
                            modifier = Modifier.padding(top = 8.dp, start = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun BackgroundPreviewCard(
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    landscape: Boolean,
    onLandscapeChange: (Boolean) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Text(
                text = tr("效果预览", "Preview"),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            TabRowWithContour(
                tabs = listOf(
                    tr("竖屏背景", "Portrait background"),
                    tr("横屏背景", "Landscape background")
                ),
                selectedTabIndex = if (landscape) 1 else 0,
                onTabSelected = { onLandscapeChange(it == 1) },
                colors = TabRowDefaults.tabRowColors(
                    backgroundColor = Color(0xFF2C2C2F),
                    contentColor = Color(0xFFBFBFC6),
                    selectedBackgroundColor = Color(0xFF48484C),
                    selectedContentColor = Color.White
                )
            )
            Spacer(Modifier.height(8.dp))
            AnimatedContent(
                targetState = landscape,
                transitionSpec = {
                    (
                        fadeIn(animationSpec = tween(180)) +
                            slideInHorizontally(
                                animationSpec = tween(240),
                                initialOffsetX = { it / 10 }
                            )
                        ).togetherWith(
                        fadeOut(animationSpec = tween(140)) +
                            slideOutHorizontally(
                                animationSpec = tween(200),
                                targetOffsetX = { -it / 10 }
                            )
                    )
                },
                label = "backgroundPreviewOrientation"
            ) { targetLandscape ->
                val preview = if (targetLandscape) {
                    controller.landscapePreview
                } else {
                    controller.portraitPreview
                }
                val hasImage = if (targetLandscape) {
                    controller.hasLandscape
                } else {
                    controller.hasPortrait
                }
                val mediaType = if (targetLandscape) {
                    controller.landscapeMediaType
                } else {
                    controller.portraitMediaType
                }
                val videoFile = if (targetLandscape) {
                    controller.landscapeVideoFile
                } else {
                    controller.portraitVideoFile
                }
                val videoCrop = if (targetLandscape) {
                    controller.landscapeVideoCrop
                } else {
                    controller.portraitVideoCrop
                }
                val isVideo = hasImage &&
                    mediaType == BackgroundMediaType.VIDEO &&
                    videoFile != null &&
                    videoFile.isFile
                val captured = if (targetLandscape) {
                    controller.capturedLandscape
                } else {
                    controller.capturedPortrait
                }
                val defaultCaptured = if (targetLandscape) {
                    controller.defaultLandscape
                } else {
                    controller.defaultPortrait
                }
                val actualWidth = if (targetLandscape) {
                    controller.capturedLandscapeWidthDp
                } else {
                    controller.capturedPortraitWidthDp
                }
                val actualHeight = if (targetLandscape) {
                    controller.capturedLandscapeHeightDp
                } else {
                    controller.capturedPortraitHeightDp
                }
                val fallbackAspect = if (targetLandscape) {
                    BackgroundKind.LANDSCAPE.fallbackAspectRatio
                } else {
                    BackgroundKind.PORTRAIT.fallbackAspectRatio
                }
                val fullDefault = if (hasImage) null else defaultCaptured
                val visualCapture = fullDefault ?: captured
                val frameAspect = visualCapture?.let {
                    it.width.toFloat() / it.height
                } ?: if (
                    actualWidth != null && actualHeight != null && actualHeight > 0f
                ) {
                    actualWidth / actualHeight
                } else {
                    fallbackAspect
                }
                val frameWidth = if (actualWidth != null) {
                    minOf(actualWidth, 300f).dp
                } else {
                    300.dp
                }
                val frameHeight = frameWidth / frameAspect
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .width(frameWidth)
                            .height(frameHeight)
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF1B1D22), Color(0xFF0C0D10))
                                )
                            )
                    ) {
                        if (isVideo) {
                            LoopingVideoPreview(
                                videoFile = videoFile!!,
                                poster = preview,
                                opacity = controller.backgroundOpacity,
                                cropRect = videoCrop,
                                revision = controller.backgroundRevision,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (hasImage && preview != null) {
                            Image(
                                bitmap = preview.asImageBitmap(),
                                contentDescription = tr("自定义背景效果预览", "Custom background preview"),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(controller.backgroundOpacity),
                                contentScale = ContentScale.Crop
                            )
                        }
                        if (fullDefault != null) {
                            Image(
                                bitmap = fullDefault.asImageBitmap(),
                                contentDescription = tr("真实默认侧边栏预览", "Real default sidebar preview"),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                        } else if (captured != null) {
                            Image(
                                bitmap = captured.asImageBitmap(),
                                contentDescription = tr("真实侧边栏界面预览", "Real sidebar UI preview"),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                        }
                        if (visualCapture == null) {
                            Text(
                                text = tr(
                                    "尚未抓取真实界面\n打开一次游戏工具箱后自动生成",
                                    "No real UI captured yet\nIt will be generated after opening the Game Toolbox once"
                                ),
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = Color.White.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val sizeText = if (visualCapture != null) {
                        val width = actualWidth?.roundToInt()
                        val height = actualHeight?.roundToInt()
                        if (width != null && height != null) {
                            tr("真实界面 ${width}×${height}dp", "Real UI ${width}×${height}dp")
                        } else {
                            tr("真实界面", "Real UI")
                        }
                    } else {
                        tr(
                            "尚未抓取${if (targetLandscape) "横屏" else "竖屏"}真实界面",
                            "No landscape real UI captured yet".takeIf { targetLandscape }
                                ?: "No portrait real UI captured yet"
                        )
                    }
                    val backgroundText = when {
                        isVideo -> tr("自定义视频背景", "Custom video background")
                        hasImage -> tr("自定义图片背景", "Custom image background")
                        defaultCaptured != null -> tr("真实默认背景", "Real default background")
                        else -> tr("默认背景", "Default background")
                    }
                    Text(
                        text = "$sizeText · " +
                            "$backgroundText · " +
                            tr(
                                "不透明度 ${(controller.backgroundOpacity * 100).roundToInt()}%",
                                "Opacity ${(controller.backgroundOpacity * 100).roundToInt()}%"
                            ),
                        fontSize = 11.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }
    }
}

@Composable
private fun GameToolboxPreview() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x730D0F13))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PreviewTabs()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Spacer(Modifier.height(4.dp))
                PreviewStatusRow()
                Spacer(Modifier.height(4.dp))
                PreviewFpsCard()
                Spacer(Modifier.height(8.dp))
                PreviewMetricGrid()
                Spacer(Modifier.height(8.dp))
                PreviewModeSwitch()
                Spacer(Modifier.height(10.dp))
                PreviewFeatureGrid()
                Spacer(Modifier.height(10.dp))
                PreviewToolGrid()
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun PreviewTabs() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(Color(0xB817191D))
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "游戏工具",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "游戏中心",
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.55f)
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 42.dp)
                .width(92.dp)
                .height(2.dp)
                .background(Color(0xFFD30000))
        )
    }
}

@Composable
private fun PreviewStatusRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "10:57",
            fontSize = 8.sp,
            color = Color.White.copy(alpha = 0.7f)
        )
        Spacer(Modifier.weight(1f))
        PreviewBatteryIcon()
        Spacer(Modifier.width(4.dp))
        Text(
            text = "77%",
            fontSize = 8.sp,
            color = Color.White.copy(alpha = 0.8f)
        )
    }
}

@Composable
private fun PreviewBatteryIcon() {
    Canvas(modifier = Modifier.size(15.dp, 7.dp)) {
        val stroke = 1.dp.toPx()
        drawRoundRect(
            color = Color.White.copy(alpha = 0.75f),
            topLeft = Offset(0f, 0f),
            size = Size(size.width - 2.dp.toPx(), size.height),
            cornerRadius = CornerRadius(1.5.dp.toPx()),
            style = Stroke(stroke)
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.85f),
            topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
            size = Size((size.width - 4.dp.toPx()) * 0.77f, size.height - 4.dp.toPx()),
            cornerRadius = CornerRadius(0.8.dp.toPx())
        )
        drawRect(
            color = Color.White.copy(alpha = 0.75f),
            topLeft = Offset(size.width - 2.dp.toPx(), size.height * 0.3f),
            size = Size(2.dp.toPx(), size.height * 0.4f)
        )
    }
}

@Composable
private fun PreviewFpsCard() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(88.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xD91F2126))
            .border(
                width = 1.dp,
                color = Color(0x33FFFFFF),
                shape = RoundedCornerShape(16.dp)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.width(78.dp)) {
                Text(
                    text = "帧率",
                    fontSize = 9.sp,
                    color = Color.White.copy(alpha = 0.62f)
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "94",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "FPS",
                        fontSize = 8.sp,
                        color = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xB3202227))
                    .border(
                        width = 1.dp,
                        color = Color(0x22FFFFFF),
                        shape = RoundedCornerShape(10.dp)
                    )
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 24.dp, top = 6.dp, end = 6.dp, bottom = 6.dp)
                ) {
                    val gridColor = Color(0x24FFFFFF)
                    for (fraction in listOf(0f, 0.5f, 1f)) {
                        val y = size.height * fraction
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    val points = listOf(
                        0.74f, 0.78f, 0.76f, 0.8f, 0.77f, 0.79f, 0.75f, 0.81f,
                        0.78f, 0.76f, 0.8f, 0.77f, 0.79f, 0.76f, 0.78f, 0.75f,
                        0.8f, 0.77f, 0.79f, 0.76f
                    )
                    val step = size.width / (points.size - 1)
                    val path = Path()
                    points.forEachIndexed { index, fraction ->
                        val x = index * step
                        val y = size.height * (1f - fraction)
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFFD30000), Color(0xFFF54900))
                        ),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                    val lastY = size.height * (1f - points.last())
                    drawCircle(
                        color = Color(0xFFF54900),
                        radius = 2.dp.toPx(),
                        center = Offset(size.width, lastY)
                    )
                }
                Text(
                    text = "120",
                    fontSize = 7.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 4.dp, top = 2.dp)
                )
                Text(
                    text = "60",
                    fontSize = 7.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 4.dp)
                )
                Text(
                    text = "0",
                    fontSize = 7.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 4.dp, bottom = 2.dp)
                )
                Text(
                    text = "1min",
                    fontSize = 7.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 2.dp, end = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PreviewMetricGrid() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PreviewMetricLarge("CPU", "23", "%", 0.23f, Modifier.weight(1f))
            PreviewMetricLarge("内存", "53", "%", 0.53f, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PreviewMetricLarge("GPU", "17", "%", 0.17f, Modifier.weight(1f))
            PreviewMetricLarge("风扇", "22256", "RPM", 0.92f, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PreviewMetricLarge(
    label: String,
    value: String,
    unit: String,
    progress: Float,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                fontSize = 9.sp,
                color = Color.White.copy(alpha = 0.62f)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = value,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
            Spacer(Modifier.width(2.dp))
            Text(
                text = unit,
                fontSize = 8.sp,
                color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.padding(top = 5.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        PreviewSegmentedBar(progress)
    }
}

@Composable
private fun PreviewSegmentedBar(progress: Float) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
    ) {
        val count = 24
        val gap = 2.dp.toPx()
        val segmentWidth = (size.width - gap * (count - 1)) / count
        val filled = (progress.coerceIn(0f, 1f) * count).roundToInt()
        val brush = Brush.horizontalGradient(
            listOf(Color(0xFFD30000), Color(0xFFF54900))
        )
        for (index in 0 until count) {
            val left = index * (segmentWidth + gap)
            if (index < filled) {
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(left, 0f),
                    size = Size(segmentWidth, size.height),
                    cornerRadius = CornerRadius(1.dp.toPx())
                )
            } else {
                drawRoundRect(
                    color = Color(0x33333333),
                    topLeft = Offset(left, 0f),
                    size = Size(segmentWidth, size.height),
                    cornerRadius = CornerRadius(1.dp.toPx())
                )
            }
        }
    }
}

@Composable
private fun PreviewModeSwitch() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xCC2A2C31)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "均衡模式",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.55f)
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xFFD30000), Color(0xFFB71C1C))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "狂暴模式",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun PreviewFeatureGrid() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PreviewFeatureCard(
                title = "独显增强",
                subtitle = "调整分辨率与帧率",
                kind = PreviewFeature.Chip,
                modifier = Modifier.weight(1f)
            )
            PreviewFeatureCard(
                title = "触控增强",
                subtitle = "调节游戏触控灵敏度",
                kind = PreviewFeature.Touch,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PreviewFeatureCard(
                title = "网络加速",
                subtitle = "降低网络延迟与抖动",
                kind = PreviewFeature.Globe,
                modifier = Modifier.weight(1f)
            )
            PreviewFeatureCard(
                title = "内存优化",
                subtitle = "释放设备内存",
                kind = PreviewFeature.Rocket,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PreviewFeatureCard(
    title: String,
    subtitle: String,
    kind: PreviewFeature,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xCC202227))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 8.sp,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1
            )
        }
        PreviewFeatureIcon(
            kind = kind,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun PreviewFeatureIcon(
    kind: PreviewFeature,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val cx = size.width / 2f
        val cy = size.height / 2f
        val stroke = 1.6.dp.toPx()
        val white = Color.White
        when (kind) {
            PreviewFeature.Chip -> {
                val body = s * 0.48f
                drawRoundRect(
                    color = white,
                    topLeft = Offset(cx - body / 2f, cy - body / 2f),
                    size = Size(body, body),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = Stroke(stroke)
                )
                for (offset in listOf(-0.16f, 0.16f)) {
                    drawLine(
                        white,
                        Offset(cx + s * offset, cy - s * 0.42f),
                        Offset(cx + s * offset, cy - body / 2f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        white,
                        Offset(cx + s * offset, cy + body / 2f),
                        Offset(cx + s * offset, cy + s * 0.42f),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        white,
                        Offset(cx - s * 0.42f, cy + s * offset),
                        Offset(cx - body / 2f, cy + s * offset),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        white,
                        Offset(cx + body / 2f, cy + s * offset),
                        Offset(cx + s * 0.42f, cy + s * offset),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
            }
            PreviewFeature.Touch -> {
                drawRoundRect(
                    color = white,
                    topLeft = Offset(cx - s * 0.07f, cy - s * 0.30f),
                    size = Size(s * 0.14f, s * 0.40f),
                    cornerRadius = CornerRadius(s * 0.07f)
                )
                drawRoundRect(
                    color = white,
                    topLeft = Offset(cx - s * 0.27f, cy - s * 0.02f),
                    size = Size(s * 0.52f, s * 0.30f),
                    cornerRadius = CornerRadius(s * 0.14f)
                )
                drawRoundRect(
                    color = white,
                    topLeft = Offset(cx - s * 0.38f, cy),
                    size = Size(s * 0.18f, s * 0.18f),
                    cornerRadius = CornerRadius(s * 0.09f)
                )
                drawArc(
                    color = white,
                    startAngle = 205f,
                    sweepAngle = 130f,
                    useCenter = false,
                    topLeft = Offset(cx - s * 0.34f, cy - s * 0.38f),
                    size = Size(s * 0.68f, s * 0.68f),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
            PreviewFeature.Globe -> {
                drawCircle(
                    color = white,
                    radius = s * 0.36f,
                    center = Offset(cx, cy),
                    style = Stroke(stroke)
                )
                drawOval(
                    color = white,
                    topLeft = Offset(cx - s * 0.16f, cy - s * 0.36f),
                    size = Size(s * 0.32f, s * 0.72f),
                    style = Stroke(stroke)
                )
                drawLine(
                    white,
                    Offset(cx - s * 0.36f, cy),
                    Offset(cx + s * 0.36f, cy),
                    strokeWidth = stroke
                )
            }
            PreviewFeature.Rocket -> {
                val path = Path()
                path.moveTo(cx, cy - s * 0.40f)
                path.cubicTo(
                    cx + s * 0.20f, cy - s * 0.12f,
                    cx + s * 0.14f, cy + s * 0.16f,
                    cx + s * 0.06f, cy + s * 0.30f
                )
                path.lineTo(cx - s * 0.06f, cy + s * 0.30f)
                path.cubicTo(
                    cx - s * 0.14f, cy + s * 0.16f,
                    cx - s * 0.20f, cy - s * 0.12f,
                    cx, cy - s * 0.40f
                )
                path.close()
                drawPath(path, white)
                drawCircle(
                    color = Color(0xFF202227),
                    radius = s * 0.06f,
                    center = Offset(cx, cy - s * 0.12f)
                )
                drawLine(
                    white,
                    Offset(cx - s * 0.20f, cy + s * 0.16f),
                    Offset(cx - s * 0.34f, cy + s * 0.30f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                drawLine(
                    white,
                    Offset(cx + s * 0.20f, cy + s * 0.16f),
                    Offset(cx + s * 0.34f, cy + s * 0.30f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun PreviewToolGrid() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            PreviewToolItem("变声器", PreviewTool.Mic, Modifier.weight(1f))
            PreviewToolItem("截屏", PreviewTool.Scissors, Modifier.weight(1f))
            PreviewToolItem("录屏", PreviewTool.Screen, Modifier.weight(1f))
            PreviewToolItem("防误触", PreviewTool.HandBlock, Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            PreviewToolItem("散热风扇", PreviewTool.Fan, Modifier.weight(1f))
            PreviewToolItem("静音启动", PreviewTool.Mute, Modifier.weight(1f))
            PreviewToolItem("消息屏蔽", PreviewTool.Message, Modifier.weight(1f))
            PreviewToolItem("自动连招", PreviewTool.Auto, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PreviewToolItem(
    label: String,
    kind: PreviewTool,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center
        ) {
            when (kind) {
                PreviewTool.Mic -> Icon(
                    imageVector = MiuixIcons.Mic,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    tint = Color.White
                )
                PreviewTool.Scissors -> Icon(
                    imageVector = MiuixIcons.Cut,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    tint = Color.White
                )
                PreviewTool.Screen -> Icon(
                    imageVector = MiuixIcons.ScreenCapture,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    tint = Color.White
                )
                PreviewTool.HandBlock -> PreviewHandIcon(
                    modifier = Modifier.fillMaxSize(),
                    blocked = true
                )
                PreviewTool.Fan -> PreviewFanIcon(
                    modifier = Modifier.fillMaxSize()
                )
                PreviewTool.Mute -> Icon(
                    imageVector = MiuixIcons.VolumeOff,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    tint = Color.White
                )
                PreviewTool.Message -> Icon(
                    imageVector = MiuixIcons.Messages,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    tint = Color.White
                )
                PreviewTool.Auto -> PreviewHandIcon(
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 8.sp,
            color = Color.White.copy(alpha = 0.7f),
            maxLines = 1
        )
    }
}

@Composable
private fun PreviewHandIcon(
    modifier: Modifier = Modifier,
    blocked: Boolean = false
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val cx = size.width / 2f
        val cy = size.height / 2f
        val white = Color.White
        drawRoundRect(
            color = white,
            topLeft = Offset(cx - s * 0.07f, cy - s * 0.34f),
            size = Size(s * 0.15f, s * 0.42f),
            cornerRadius = CornerRadius(s * 0.075f)
        )
        drawRoundRect(
            color = white,
            topLeft = Offset(cx - s * 0.28f, cy - s * 0.04f),
            size = Size(s * 0.53f, s * 0.34f),
            cornerRadius = CornerRadius(s * 0.16f)
        )
        drawRoundRect(
            color = white,
            topLeft = Offset(cx - s * 0.39f, cy - s * 0.02f),
            size = Size(s * 0.18f, s * 0.20f),
            cornerRadius = CornerRadius(s * 0.09f)
        )
        if (blocked) {
            drawLine(
                color = Color(0xFFE53935),
                start = Offset(cx + s * 0.22f, cy - s * 0.34f),
                end = Offset(cx + s * 0.40f, cy - s * 0.52f),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun PreviewFanIcon(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val cx = size.width / 2f
        val cy = size.height / 2f
        val color = Color(0xFF3B82F6)
        for (angle in listOf(0f, 90f, 180f, 270f)) {
            rotate(degrees = angle, pivot = Offset(cx, cy)) {
                drawOval(
                    color = color,
                    topLeft = Offset(cx - s * 0.12f, cy - s * 0.40f),
                    size = Size(s * 0.24f, s * 0.48f)
                )
            }
        }
        drawCircle(
            color = color,
            radius = s * 0.12f,
            center = Offset(cx, cy)
        )
    }
}

private enum class PreviewFeature {
    Chip,
    Touch,
    Globe,
    Rocket
}

private enum class PreviewTool {
    Mic,
    Scissors,
    Screen,
    HandBlock,
    Fan,
    Mute,
    Message,
    Auto
}

@Composable
private fun SidebarPreview(landscape: Boolean) {
    val pad = if (landscape) 6.dp else 8.dp
    val gap = if (landscape) 4.dp else 6.dp
    val labelSize = if (landscape) 8.sp else 9.sp
    val smallSize = if (landscape) 7.sp else 8.sp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(pad),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "游戏工具箱",
                fontSize = labelSize,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(if (landscape) 14.dp else 16.dp)
                    .clip(CircleShape)
                    .background(Color(0x55FFFFFF))
            )
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(if (landscape) 14.dp else 16.dp)
                    .clip(CircleShape)
                    .background(Color(0x55FFFFFF))
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x99191C22))
                .padding(8.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "帧率",
                        fontSize = smallSize,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "120",
                        fontSize = if (landscape) 18.sp else 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF4CE38B)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = "FPS",
                        fontSize = smallSize,
                        color = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val points = listOf(0.28f, 0.42f, 0.36f, 0.58f, 0.52f, 0.74f, 0.64f, 0.86f)
                    val path = Path()
                    val step = size.width / (points.size - 1)
                    points.forEachIndexed { index, fraction ->
                        val x = index * step
                        val y = size.height * (1f - fraction)
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = Color(0xFF4CE38B),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (landscape) 28.dp else 34.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PreviewMetric(
                label = "GPU",
                value = "42%",
                fraction = 0.42f,
                fontSize = smallSize,
                modifier = Modifier.weight(1f)
            )
            PreviewMetric(
                label = "风扇",
                value = "3200",
                fraction = 0.58f,
                fontSize = smallSize,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (landscape) 20.dp else 24.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PreviewMode(
                label = "均衡",
                selected = true,
                color = Color(0xFF3482FF),
                fontSize = smallSize,
                modifier = Modifier.weight(1f)
            )
            PreviewMode(
                label = "狂暴",
                selected = false,
                color = Color(0xFFD30000),
                fontSize = smallSize,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PreviewMetric(
    label: String,
    value: String,
    fraction: Float,
    fontSize: TextUnit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = fontSize,
                color = Color.White.copy(alpha = 0.65f)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = value,
                fontSize = fontSize,
                color = Color.White.copy(alpha = 0.9f)
            )
        }
        Spacer(Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x44FFFFFF))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF3482FF), Color(0xFF00E1FF))
                        )
                    )
            )
        }
    }
}

@Composable
private fun PreviewMode(
    label: String,
    selected: Boolean,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(color, color.copy(alpha = 0.65f)))
                } else {
                    SolidColor(Color(0x332B2E35))
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.7f)
        )
    }
}

@Composable
private fun LoopingVideoPreview(
    videoFile: File,
    poster: android.graphics.Bitmap?,
    opacity: Float,
    cropRect: VideoCropRect,
    revision: Int,
    modifier: Modifier = Modifier
) {
    var firstFrameReady by remember(videoFile.absolutePath, revision) { mutableStateOf(false) }
    val playerHolder = remember(videoFile.absolutePath, revision) {
        object {
            var player: MediaPlayer? = null
            var surface: Surface? = null
            var videoWidth: Int = 0
            var videoHeight: Int = 0
            var started: Boolean = false
            var released: Boolean = false

            fun release() {
                if (released) return
                released = true
                player?.let { mp ->
                    runCatching { if (mp.isPlaying) mp.stop() }
                    runCatching { mp.reset() }
                    runCatching { mp.release() }
                }
                player = null
                runCatching { surface?.release() }
                surface = null
            }
        }
    }

    DisposableEffect(videoFile.absolutePath, revision) {
        onDispose { playerHolder.release() }
    }

    Box(modifier = modifier) {
        if (!firstFrameReady && poster != null) {
            Image(
                bitmap = poster.asImageBitmap(),
                contentDescription = tr("视频背景封面预览", "Video background poster preview"),
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(opacity),
                contentScale = ContentScale.Crop
            )
        }
        androidx.compose.runtime.key(videoFile.absolutePath, revision) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (firstFrameReady) opacity else 0f),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = false
                        fun updateTransform(viewW: Int, viewH: Int) {
                            val vw = playerHolder.videoWidth
                            val vh = playerHolder.videoHeight
                            if (viewW <= 0 || viewH <= 0 || vw <= 0 || vh <= 0) return
                            setTransform(cropRect.buildTextureMatrix(viewW, viewH, vw, vh))
                        }
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                if (playerHolder.released || !videoFile.isFile) return
                                val surface = Surface(surfaceTexture)
                                playerHolder.surface = surface
                                val mp = MediaPlayer()
                                playerHolder.player = mp
                                try {
                                    mp.setSurface(surface)
                                    mp.setDataSource(videoFile.absolutePath)
                                    mp.isLooping = true
                                    mp.setVolume(0f, 0f)
                                    mp.setOnVideoSizeChangedListener { _, vw, vh ->
                                        playerHolder.videoWidth = vw
                                        playerHolder.videoHeight = vh
                                        updateTransform(
                                            this@apply.width.takeIf { it > 0 } ?: width,
                                            this@apply.height.takeIf { it > 0 } ?: height
                                        )
                                    }
                                    mp.setOnInfoListener { _, what, _ ->
                                        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                            firstFrameReady = true
                                        }
                                        false
                                    }
                                    mp.setOnPreparedListener { p ->
                                        if (playerHolder.released) {
                                            runCatching { p.release() }
                                            return@setOnPreparedListener
                                        }
                                        playerHolder.videoWidth = p.videoWidth
                                        playerHolder.videoHeight = p.videoHeight
                                        updateTransform(
                                            this@apply.width.takeIf { it > 0 } ?: width,
                                            this@apply.height.takeIf { it > 0 } ?: height
                                        )
                                        playerHolder.started = true
                                        runCatching { p.start() }
                                    }
                                    mp.setOnErrorListener { _, _, _ -> true }
                                    mp.prepareAsync()
                                } catch (_: Throwable) {
                                    playerHolder.release()
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                updateTransform(width, height)
                            }

                            override fun onSurfaceTextureDestroyed(
                                surfaceTexture: SurfaceTexture
                            ): Boolean {
                                playerHolder.release()
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
                                if (playerHolder.started && !firstFrameReady) {
                                    firstFrameReady = true
                                }
                            }
                        }
                    }
                },
                update = { tv ->
                    val vw = playerHolder.videoWidth
                    val vh = playerHolder.videoHeight
                    if (tv.width > 0 && tv.height > 0 && vw > 0 && vh > 0) {
                        tv.setTransform(cropRect.buildTextureMatrix(tv.width, tv.height, vw, vh))
                    }
                }
            )
        }
    }
}

@Composable
private fun BackgroundThumb(
    preview: android.graphics.Bitmap?,
    isVideo: Boolean = false
) {
    Box(
        modifier = Modifier
            .padding(end = 6.dp)
            .size(32.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        if (preview != null) {
            Image(
                bitmap = preview.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                imageVector = MiuixIcons.Photos,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(18.dp)
            )
        }
        if (isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f)),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(8.dp)) {
                    val path = Path().apply {
                        moveTo(size.width * 0.22f, size.height * 0.12f)
                        lineTo(size.width * 0.88f, size.height * 0.5f)
                        lineTo(size.width * 0.22f, size.height * 0.88f)
                        close()
                    }
                    drawPath(path = path, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun MiuixLogo(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.miuix_logo),
            contentDescription = "Miuix",
            modifier = Modifier.fillMaxSize(0.82f),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun LicensePage(
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scrollBehavior = MiuixScrollBehavior()
    val darkUi = LocalPerfDark.current
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)
    val copyrightYear = remember { java.time.Year.now().value }
    val apacheLicense = remember {
        runCatching {
            context.assets.open("licenses/apache-2.0.txt")
                .bufferedReader()
                .use { it.readText() }
        }.getOrDefault("")
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = tr("开源许可", "Open-source licenses"),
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
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "HyperSidebar",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            Text(
                                text = tr(
                                    "本项目代码采用 Apache License 2.0。",
                                    "This project's code is licensed under the Apache License 2.0."
                                ),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                            Text(
                                text = "Copyright © $copyrightYear qingmoink",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = tr(
                            "HyperSidebar 使用了以下第三方开源组件，版权归各自作者所有。",
                            "HyperSidebar uses the following third-party open-source components. Copyrights belong to their respective authors."
                        ),
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ArrowPreference(
                            title = "Miuix",
                            summary = tr(
                                "Apache-2.0 · Compose Multiplatform UI 组件库与官方图标",
                                "Apache-2.0 · Compose Multiplatform UI library and official icon"
                            ),
                            endActions = {
                                Text(
                                    text = "GitHub",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            },
                            onClick = {
                                uriHandler.openUri("https://github.com/compose-miuix-ui/miuix")
                            }
                        )
                        ArrowPreference(
                            title = "libxposed",
                            summary = tr(
                                "Apache-2.0 · Xposed / LSPosed 模块 API",
                                "Apache-2.0 · Xposed / LSPosed module API"
                            ),
                            endActions = {
                                Text(
                                    text = "GitHub",
                                    fontSize = 13.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            },
                            onClick = {
                                uriHandler.openUri("https://github.com/libxposed/api")
                            }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = tr("其他组件", "Other components"),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            Text(
                                text = tr(
                                    "AndroidX、Jetpack Compose、Kotlin 和 kotlinx.coroutines 同样使用 Apache License 2.0。",
                                    "AndroidX, Jetpack Compose, Kotlin, and kotlinx.coroutines also use Apache License 2.0."
                                ),
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Apache License 2.0",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            Text(
                                text = apacheLicense,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun AboutPage(
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    onOpenLicenses: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val copyrightYear = remember { java.time.Year.now().value }
    val scope = rememberCoroutineScope()
    var updateState by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    val updateStatusText = when (val state = updateState) {
        UpdateUiState.Idle -> tr("尚未检查更新", "Not checked yet")
        UpdateUiState.Checking -> tr("正在检查更新…", "Checking for updates…")
        UpdateUiState.UpToDate -> tr("已是最新版本", "You are up to date")
        UpdateUiState.NoRelease -> tr("暂无已发布版本", "No released version yet")
        UpdateUiState.Failed -> tr(
            "检查更新失败，请检查网络连接",
            "Update check failed. Check your network connection."
        )
        is UpdateUiState.Available ->
            tr("发现新版本 v${state.version}", "New version v${state.version} available")
    }
    val availableUpdate = updateState as? UpdateUiState.Available
    val requestUpdateCheck: () -> Unit = {
        if (updateState !is UpdateUiState.Checking) {
            scope.launch {
                updateState = UpdateUiState.Checking
                try {
                    updateState = when (val result = checkForUpdate(BuildConfig.VERSION_NAME)) {
                        is UpdateCheckResult.Available ->
                            UpdateUiState.Available(result.version, result.releaseUrl)
                        UpdateCheckResult.UpToDate -> UpdateUiState.UpToDate
                        UpdateCheckResult.NoRelease -> UpdateUiState.NoRelease
                    }
                } catch (_: Throwable) {
                    updateState = UpdateUiState.Failed
                }
            }
        }
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = contentPadding,
        overscrollEffect = null
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            Image(
                painter = painterResource(R.drawable.ic_theme),
                contentDescription = null,
                modifier = Modifier.size(88.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "HyperSidebar",
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onBackground
            )
            Text(
                text = tr(
                    "版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                ),
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Spacer(Modifier.height(22.dp))
        SmallTitle(
            text = tr("开发者", "Developer"),
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        )
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            ArrowPreference(
                title = "qingmoink",
                summary = "@qingmoink",
                startAction = {
                    Image(
                        painter = painterResource(R.drawable.github_avatar),
                        contentDescription = tr("GitHub 头像", "GitHub avatar"),
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(52.dp)
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                },
                endActions = {
                    Text(
                        text = "GitHub",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                },
                onClick = { uriHandler.openUri("https://github.com/qingmoink") }
            )
        }
        Spacer(Modifier.height(12.dp))
        SmallTitle(
            text = tr("引用", "References"),
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        )
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            ArrowPreference(
                title = tr("本项目基于Miuix构建", "Built with Miuix"),
                summary = tr(
                    "Miuix 是一个 Compose Multiplatform 的组件库，" +
                        "提供了一系列 小米澎湃OS 风格的组件",
                    "Miuix is a Compose Multiplatform component library " +
                        "with a set of Xiaomi HyperOS-style components"
                ),
                startAction = {
                    MiuixLogo(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(46.dp)
                    )
                },
                onClick = {
                    uriHandler.openUri("https://github.com/compose-miuix-ui/miuix")
                }
            )
            ArrowPreference(
                title = tr("开源许可", "Open-source licenses"),
                summary = tr(
                    "Miuix、libxposed 等第三方组件许可证",
                    "Licenses for Miuix, libxposed, and other third-party components"
                ),
                startAction = {
                    Icon(
                        imageVector = MiuixIcons.Info,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(24.dp)
                    )
                },
                onClick = onOpenLicenses
            )
        }
        Spacer(Modifier.height(12.dp))
        SmallTitle(
            text = tr("检查更新", "Check for updates"),
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        )
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr(
                                "当前版本 ${BuildConfig.VERSION_NAME}",
                                "Current version ${BuildConfig.VERSION_NAME}"
                            ),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                        Text(
                            text = updateStatusText,
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        onClick = requestUpdateCheck,
                        enabled = updateState !is UpdateUiState.Checking,
                        colors = ButtonDefaults.buttonColorsPrimary()
                    ) {
                        Text(
                            if (updateState is UpdateUiState.Checking) {
                                tr("检查中", "Checking")
                            } else {
                                tr("检查", "Check")
                            }
                        )
                    }
                }
                if (availableUpdate != null) {
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { uriHandler.openUri(availableUpdate.releaseUrl) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColorsPrimary()
                    ) {
                        Text(tr("前往下载", "View release"))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SmallTitle(
            text = tr("项目地址", "Project link"),
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        )
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            ArrowPreference(
                title = "HyperSidebar",
                summary = "https://github.com/qingmoink/HyperSidebar",
                endActions = {
                    Text(
                        text = "GitHub",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                },
                onClick = { uriHandler.openUri("https://github.com/qingmoink/HyperSidebar") }
            )
        }
        Spacer(Modifier.height(12.dp))
        SmallTitle(
            text = tr("其他", "Other"),
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        )
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "HyperSidebar",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Text(
                    text = tr(
                        "为HyperOS游戏侧边栏添加一些自定义功能。独立 LSPosed 模块，作用于手机管家 com.miui.securitycenter 的游戏工具箱性能面板。",
                        "Adds some customization features to the HyperOS game sidebar. " +
                            "An independent LSPosed module for the game toolbox performance panel " +
                            "of com.miui.securitycenter."
                    ),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = tr("功能", "Features"),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Text(
                    text = tr(
                        "为原版游戏侧边栏增加自定义 1 分钟曲线、自由勾选性能指标（含详细核心利用率、SoC/电池温度与充电功率）、直驱供电快捷开关与可调背景图等功能。",
                        "Enhances the stock game sidebar with a customizable 1-minute curve, selectable performance metrics (including per-core CPU usage, SoC/battery temperatures, and charging power), a bypass-charging quick toggle, and adjustable background images."
                    ),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = tr("使用步骤", "Setup"),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface
                )
                Text(
                    text = tr(
                        "1. 在 LSPosed 启用本模块并勾选手机管家\n" +
                            "2. 在设置中打开总开关\n" +
                            "3. 打开游戏工具箱；设置修改后重新打开侧边栏生效\n" +
                            "4. 关闭总开关可恢复原厂界面",
                        "1. Enable this module in LSPosed and select Security Center\n" +
                            "2. Turn on the master switch in Settings\n" +
                            "3. Open the Game Toolbox; reopen the sidebar after changing settings\n" +
                            "4. Turn off the master switch to restore the stock UI"
                    ),
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
            Spacer(Modifier.height(20.dp))
            Text(
                text = tr(
                    "版权所有 © $copyrightYear qingmoink\n" +
                        "Copyright © $copyrightYear qingmoink. All rights reserved.",
                    "Copyright © $copyrightYear qingmoink. All rights reserved."
                ),
                fontSize = 11.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(24.dp))
            }
        }
    }
}
