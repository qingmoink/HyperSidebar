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
import android.net.Uri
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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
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
import com.qingmoink.hypersidebar.ui.GalleryItem
import com.qingmoink.hypersidebar.ui.GalleryPickerActivity
import com.qingmoink.hypersidebar.ui.MiuixPageTransition
import com.qingmoink.hypersidebar.ui.VideoGalleryItem
import com.qingmoink.hypersidebar.ui.VideoTrimHelper
import com.qingmoink.hypersidebar.ui.extractPickerMediaId
import com.qingmoink.hypersidebar.ui.PerfMiuixTheme
import com.qingmoink.hypersidebar.ui.RuntimeStatus
import com.qingmoink.hypersidebar.ui.AppThemeMode
import com.qingmoink.hypersidebar.ui.AppThemePrefs
import com.qingmoink.hypersidebar.ui.AppLanguage
import com.qingmoink.hypersidebar.ui.AppLanguagePrefs
import com.qingmoink.hypersidebar.ui.AppDropdownPreference
import com.qingmoink.hypersidebar.ui.BarBlurTarget
import com.qingmoink.hypersidebar.ui.BarMaterialStyle
import com.qingmoink.hypersidebar.ui.LiquidGlassNavigationBar
import com.qingmoink.hypersidebar.ui.LocalAppEnglish
import com.qingmoink.hypersidebar.ui.LocalBarBlurEnabled
import com.qingmoink.hypersidebar.ui.LocalBarMaterialStyle
import com.qingmoink.hypersidebar.ui.LocalPopupBackdrop
import com.qingmoink.hypersidebar.ui.NavBarLabelMode
import com.qingmoink.hypersidebar.ui.NavBarStyle
import com.qingmoink.hypersidebar.ui.barBackdropSource
import com.qingmoink.hypersidebar.ui.barBlurModifier
import com.qingmoink.hypersidebar.ui.glassTouchGlow
import com.qingmoink.hypersidebar.ui.isBarBlurSupported
import com.qingmoink.hypersidebar.ui.neutralPassthroughGlassStyle
import com.qingmoink.hypersidebar.ui.rememberBarBackdrop
import com.qingmoink.hypersidebar.ui.softGlassMaterial
import com.qingmoink.hypersidebar.ui.softGlassStroke
import com.qingmoink.hypersidebar.ui.UpdateDialogHost
import com.qingmoink.hypersidebar.ui.UpdateDialogState
import com.qingmoink.hypersidebar.ui.UpdateManager
import com.qingmoink.hypersidebar.ui.UpdateUiState
import com.qingmoink.hypersidebar.ui.rememberUpdateManager
import com.qingmoink.hypersidebar.ui.localized
import com.qingmoink.hypersidebar.ui.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarDefaults
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.material.GlassColorBlendMode
import top.yukonga.miuix.kmp.material.GlassColorLayer
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterial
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
    val controller = remember { AppController.getInstance(context) }
    val updateManager = rememberUpdateManager()
    val scope = rememberCoroutineScope()
    var runtimeRefresh by remember { mutableStateOf(0) }
    var pendingKind by remember { mutableStateOf<BackgroundKind?>(null) }
    var bgConflictPrompt by remember { mutableStateOf<BackgroundConflictPrompt?>(null) }
    var renderedBgConflictPrompt by remember {
        mutableStateOf<BackgroundConflictPrompt>(
            BackgroundConflictPrompt.DisableSlideshowForVideo(BackgroundKind.PORTRAIT)
        )
    }
    fun showBgConflict(prompt: BackgroundConflictPrompt?) {
        if (prompt != null) renderedBgConflictPrompt = prompt
        bgConflictPrompt = prompt
    }
    var oversizeVideoPrompt by remember { mutableStateOf<OversizeVideoPrompt?>(null) }
    var renderedOversizeVideoPrompt by remember { mutableStateOf<OversizeVideoPrompt?>(null) }
    fun showOversizeVideo(prompt: OversizeVideoPrompt?) {
        if (prompt != null) renderedOversizeVideoPrompt = prompt
        oversizeVideoPrompt = prompt
    }
    var reselectVideoTrigger by remember { mutableStateOf(0) }

    val cropLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val kind = pendingKind
        if (result.resultCode == CropActivity.RESULT_RESELECT && kind != null) {
            reselectVideoTrigger++
            return@rememberLauncherForActivityResult
        }
        val data = result.data
        val path = data?.getStringExtra(CropActivity.EXTRA_PATH)
        if (result.resultCode == Activity.RESULT_OK && path != null && kind != null) {
            val isVideo = data.getBooleanExtra(CropActivity.EXTRA_IS_VIDEO, false)
            if (isVideo) {
                val videoPath = data.getStringExtra(CropActivity.EXTRA_VIDEO_PATH)
                val cropRect = VideoCropRect.parse(data.getStringExtra(CropActivity.EXTRA_VIDEO_CROP))
                val replaceId = data.getStringExtra(CropActivity.EXTRA_REPLACE_ID)
                if (videoPath != null) {
                    val slideshowWasOn = controller.slideshowEnabledFor(kind)
                    scope.launch {
                        val res = controller.importCroppedVideo(
                            kind = kind,
                            posterCachePath = path,
                            videoCachePath = videoPath,
                            cropRect = cropRect,
                            enableImmediately = !slideshowWasOn,
                            replaceId = replaceId
                        )
                        if (res.isSuccess && replaceId == null && slideshowWasOn) {
                            showBgConflict(BackgroundConflictPrompt.DisableSlideshowForVideo(kind))
                        }
                    }
                }
            } else {
                val sourcePath = data.getStringExtra(CropActivity.EXTRA_SOURCE_PATH)
                val replaceId = data.getStringExtra(CropActivity.EXTRA_REPLACE_ID)
                val sourceMediaId = data.getLongExtra(CropActivity.EXTRA_SOURCE_MEDIA_ID, -1L)
                val sourceHash = data.getStringExtra(CropActivity.EXTRA_SOURCE_HASH)
                val sourceSizeBytes = data.getLongExtra(CropActivity.EXTRA_SOURCE_SIZE, -1L)
                scope.launch {
                    controller.importCropped(
                        kind = kind,
                        cachePath = path,
                        sourcePath = sourcePath,
                        replaceId = replaceId,
                        sourceMediaId = sourceMediaId,
                        sourceHash = sourceHash,
                        sourceSizeBytes = sourceSizeBytes
                    )
                }
            }
        }
    }

    fun launchCrop(
        uri: Uri,
        kind: BackgroundKind,
        isVideo: Boolean,
        replaceId: String? = null,
        trimFirst: Boolean = false,
        sourceMediaId: Long = -1L,
        sourceHash: String? = null,
        sourceSizeBytes: Long = -1L
    ) {
        val aspectRatio = controller.capturedAspectFor(kind) ?: kind.fallbackAspectRatio
        pendingKind = kind
        cropLauncher.launch(
            Intent(context, CropActivity::class.java)
                .setData(uri)
                .putExtra(CropActivity.EXTRA_KIND, kind.name)
                .putExtra(CropActivity.EXTRA_ASPECT, aspectRatio)
                .putExtra(CropActivity.EXTRA_REAL_SIZE, controller.capturedSizeLabel(kind))
                .putExtra(CropActivity.EXTRA_IS_VIDEO, isVideo)
                .putExtra(CropActivity.EXTRA_TRIM_FIRST, trimFirst)
                .apply {
                    if (replaceId != null) putExtra(CropActivity.EXTRA_REPLACE_ID, replaceId)
                    if (sourceMediaId > 0L) putExtra(CropActivity.EXTRA_SOURCE_MEDIA_ID, sourceMediaId)
                    if (!sourceHash.isNullOrBlank()) putExtra(CropActivity.EXTRA_SOURCE_HASH, sourceHash)
                    if (sourceSizeBytes > 0L) putExtra(CropActivity.EXTRA_SOURCE_SIZE, sourceSizeBytes)
                }
        )
    }

    val pickSingleImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val kind = pendingKind
        if (uri != null && kind != null) {
            scope.launch {
                val fp = withContext(Dispatchers.IO) { controller.computeUriFingerprint(uri) }
                launchCrop(
                    uri = uri,
                    kind = kind,
                    isVideo = false,
                    sourceMediaId = extractPickerMediaId(uri),
                    sourceHash = fp?.hash,
                    sourceSizeBytes = fp?.sizeBytes ?: -1L
                )
            }
        }
    }
    val pickMultipleImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(ThemePrefs.MAX_GALLERY_IMAGES)
    ) { uris ->
        val kind = pendingKind
        if (kind != null && uris.isNotEmpty()) {
            if (uris.size == 1) {
                scope.launch {
                    val uri = uris.first()
                    val fp = withContext(Dispatchers.IO) { controller.computeUriFingerprint(uri) }
                    launchCrop(
                        uri = uri,
                        kind = kind,
                        isVideo = false,
                        sourceMediaId = extractPickerMediaId(uri),
                        sourceHash = fp?.hash,
                        sourceSizeBytes = fp?.sizeBytes ?: -1L
                    )
                }
            } else {
                scope.launch { controller.importGalleryImages(kind, uris) }
            }
        }
    }
    var systemImagePickerFallbackTrigger by remember { mutableStateOf(0) }
    val galleryPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val kind = pendingKind ?: return@rememberLauncherForActivityResult
        if (result.resultCode == GalleryPickerActivity.RESULT_USE_SYSTEM_PICKER) {
            systemImagePickerFallbackTrigger++
            return@rememberLauncherForActivityResult
        }
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val uris = androidx.core.content.IntentCompat.getParcelableArrayListExtra(
                data,
                GalleryPickerActivity.EXTRA_SELECTED_URIS,
                Uri::class.java
            ).orEmpty()
            val mediaIds = data.getLongArrayExtra(GalleryPickerActivity.EXTRA_SELECTED_MEDIA_IDS)
                ?.toList()
                .orEmpty()
            if (uris.size == 1) {
                scope.launch {
                    val uri = uris.first()
                    val mediaId = mediaIds.firstOrNull()?.takeIf { it > 0L }
                        ?: extractPickerMediaId(uri)
                    val fp = withContext(Dispatchers.IO) { controller.computeUriFingerprint(uri) }
                    launchCrop(
                        uri = uri,
                        kind = kind,
                        isVideo = false,
                        sourceMediaId = mediaId,
                        sourceHash = fp?.hash,
                        sourceSizeBytes = fp?.sizeBytes ?: -1L
                    )
                }
            } else if (uris.size > 1) {
                scope.launch { controller.importGalleryImages(kind, uris, mediaIds) }
            }
        }
    }
    LaunchedEffect(systemImagePickerFallbackTrigger) {
        val kind = pendingKind
        if (systemImagePickerFallbackTrigger > 0 && kind != null) {
            val remaining = ThemePrefs.MAX_GALLERY_IMAGES - controller.galleryFor(kind).size
            if (remaining == 1) {
                pickSingleImage.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            } else if (remaining > 1) {
                pickMultipleImages.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        }
    }
    val pickVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val kind = pendingKind
        if (uri != null && kind != null) {
            scope.launch {
                val sizeBytes = withContext(Dispatchers.IO) {
                    VideoTrimHelper.queryUriFileSize(context, uri)
                }
                if (sizeBytes > ThemePrefs.MAX_VIDEO_BYTES) {
                    showOversizeVideo(OversizeVideoPrompt(uri = uri, kind = kind, sizeBytes = sizeBytes))
                } else {
                    launchCrop(uri, kind, isVideo = true, trimFirst = false)
                }
            }
        }
    }
    LaunchedEffect(reselectVideoTrigger) {
        if (reselectVideoTrigger > 0 && pendingKind != null) {
            pickVideo.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
            )
        }
    }

    var runtime by remember {
        mutableStateOf(RuntimeStatus(serviceConnected = controller.service != null))
    }
    var runtimeRefreshing by remember { mutableStateOf(false) }
    var runtimeRefreshedTick by remember { mutableStateOf(0) }
    LaunchedEffect(controller.service, runtimeRefresh) {
        while (true) {
            runtime = controller.inspectRuntime()
            delay(2000L)
        }
    }
    fun triggerManualRuntimeRefresh() {
        if (runtimeRefreshing) return
        runtimeRefreshing = true
        scope.launch {
            val startedAt = android.os.SystemClock.uptimeMillis()
            try {
                runtime = controller.refreshStatus()
            } finally {
                val elapsed = android.os.SystemClock.uptimeMillis() - startedAt
                if (elapsed < 360L) {
                    delay(360L - elapsed)
                }
                runtimeRefreshing = false
                runtimeRefreshedTick++
                runtimeRefresh++
            }
        }
    }

    val cardColors = CardDefaults.defaultColors(
        color = MiuixTheme.colorScheme.surfaceContainer,
        contentColor = MiuixTheme.colorScheme.onSurfaceContainer
    )
    val pagerState = rememberPagerState(pageCount = { 3 })
    var selectedTab by remember { mutableStateOf(0) }
    var programmaticTargetTab by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pagerState.currentPage, pagerState.isScrollInProgress) {
        val target = programmaticTargetTab
        if (target != null) {
            if (!pagerState.isScrollInProgress || pagerState.currentPage == target) {
                selectedTab = pagerState.currentPage
                programmaticTargetTab = null
            }
        } else {
            selectedTab = pagerState.currentPage
        }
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
    var selectedRestartPackages by remember { mutableStateOf<Set<String>>(emptySet()) }
    var rootChecking by remember { mutableStateOf(false) }
    fun showRestartDialog(state: RestartDialogState) {
        if (state == RestartDialogState.Confirm) {
            selectedRestartPackages = emptySet()
        }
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
    fun executeScopeRestart(packages: Set<String>) {
        if (packages.isEmpty()) return
        showRestartDialog(RestartDialogState.Hidden)
        scope.launch {
            val ok = controller.restartScopeWithRoot(packages)
            runtimeRefresh++
            if (!ok) showRestartDialog(RestartDialogState.Failed)
        }
    }
    fun selectPage(index: Int) {
        if (selectedTab == index && programmaticTargetTab == null) return
        selectedTab = index
        programmaticTargetTab = index
        scope.launch {
            try {
                pagerState.animateScrollToPage(index, animationSpec = pagerSpring)
            } finally {
                if (programmaticTargetTab == index) {
                    programmaticTargetTab = null
                    selectedTab = pagerState.currentPage
                }
            }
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
                onRestartClick = { requestRestartScope() },
                onOpenMetricsSettings = { activeSubPage = SubPage.Metrics },
                onOpenBackgroundSettings = { activeSubPage = SubPage.Background },
                onOpenVideoBackgroundSettings = { activeSubPage = SubPage.VideoBackground },
                onOpenSidebarStyleSettings = { activeSubPage = SubPage.SidebarStyle }
            )
            SubPage.SidebarStyle -> SidebarStylePage(
                controller = controller,
                cardColors = cardColors,
                darkUi = LocalPerfDark.current,
                onBack = { activeSubPage = SubPage.Customization },
                onRestartClick = { requestRestartScope() }
            )
            SubPage.FeatureUnlock -> FeatureUnlockPage(
                controller = controller,
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.None },
                onRestartClick = { requestRestartScope() },
                onOpenAudioEnhance = {
                    controller.refreshNativeFeatures()
                    activeSubPage = SubPage.AudioEnhanceUnlock
                }
            )
            SubPage.AudioEnhanceUnlock -> AudioEnhanceUnlockPage(
                controller = controller,
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.FeatureUnlock },
                onRestartClick = { requestRestartScope() }
            )
            SubPage.Metrics -> MetricsSettingsPage(
                controller = controller,
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.Customization },
                onRestartClick = { requestRestartScope() }
            )
            SubPage.Background, SubPage.VideoBackground -> BackgroundSettingsPage(
                target = if (subPage == SubPage.VideoBackground) {
                    SidebarTarget.VIDEO
                } else {
                    SidebarTarget.GAME
                },
                controller = controller,
                cardColors = cardColors,
                onBack = { activeSubPage = SubPage.Customization },
                onRestartClick = { requestRestartScope() },
                onPickImages = { kind ->
                    val remaining = ThemePrefs.MAX_GALLERY_IMAGES - controller.galleryFor(kind).size
                    if (remaining > 0) {
                        pendingKind = kind
                        galleryPickerLauncher.launch(
                            Intent(context, GalleryPickerActivity::class.java)
                                .putExtra(GalleryPickerActivity.EXTRA_MAX_SELECT, remaining)
                                .putExtra(
                                    GalleryPickerActivity.EXTRA_ALREADY_MEDIA_IDS,
                                    controller.importedMediaIdsFor(kind).toLongArray()
                                )
                                .putExtra(
                                    GalleryPickerActivity.EXTRA_ALREADY_SIZES,
                                    controller.importedSizesFor(kind).toLongArray()
                                )
                                .putStringArrayListExtra(
                                    GalleryPickerActivity.EXTRA_ALREADY_HASHES,
                                    ArrayList(controller.importedHashesFor(kind))
                                )
                        )
                    }
                },
                onRecropImage = { kind, item ->
                    val source = item.sourceFile.takeIf { it.isFile } ?: item.cropFile
                    if (source.isFile) {
                        launchCrop(
                            uri = Uri.fromFile(source),
                            kind = kind,
                            isVideo = false,
                            replaceId = item.id
                        )
                    }
                },
                onPickVideo = { kind ->
                    if (controller.videoGalleryFor(kind).size < ThemePrefs.MAX_GALLERY_VIDEOS) {
                        pendingKind = kind
                        pickVideo.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    }
                },
                onRecropVideo = { kind, item ->
                    if (item.videoFile.isFile) {
                        launchCrop(
                            uri = Uri.fromFile(item.videoFile),
                            kind = kind,
                            isVideo = true,
                            replaceId = item.id
                        )
                    }
                },
                onRequestConflictPrompt = { prompt -> showBgConflict(prompt) }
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
                    if (navBarLabelMode == NavBarLabelMode.TextOnly) {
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
                            },
                            showDivider = bottomBackdrop == null
                        ) {
                            navTabs.forEach { (index, _, label) ->
                                FloatingNavigationBarTextItem(
                                    selected = selectedTab == index,
                                    onClick = { selectPage(index) },
                                    label = label
                                )
                            }
                        }
                    } else {
                        val glassItems = remember(navTabs, navBarLabelMode) {
                            navTabs.map { (_, icon, label) ->
                                GlassNavigationItem(
                                    icon = icon,
                                    label = if (navBarLabelMode == NavBarLabelMode.IconAndText) label else null,
                                    contentDescription = label
                                )
                            }
                        }
                        val isLiquidGlass = bottomBackdrop != null &&
                            barMaterialStyle == BarMaterialStyle.LiquidGlass
                        val isSoftGlass = bottomBackdrop != null &&
                            barMaterialStyle == BarMaterialStyle.SoftGlass
                        if (isLiquidGlass) {
                            LiquidGlassNavigationBar(
                                items = glassItems,
                                selectedIndex = selectedTab,
                                onSelect = { index -> selectPage(index) },
                                backdrop = bottomBackdrop,
                                dark = darkUi,
                                selectedColor = MiuixTheme.colorScheme.primary,
                                unselectedColor = MiuixTheme.colorScheme.onSurface.copy(
                                    alpha = if (darkUi) 0.84f else 0.90f
                                ),
                                capsuleMaxWidth = GlassNavigationBarDefaults.maxWidth(navTabs.size)
                            )
                        } else {
                        val surfaceContainer = MiuixTheme.colorScheme.surfaceContainer
                        val softNavMat = softGlassMaterial(darkUi)
                        val softNavStroke = softGlassStroke(darkUi)
                        val navBarMaterial = if (isSoftGlass) {
                            softNavMat
                        } else {
                            remember(darkUi, surfaceContainer) {
                                GlassMaterial(
                                    blurRadius = 28.dp,
                                    first = GlassColorLayer(
                                        color = surfaceContainer.copy(alpha = if (darkUi) 0.76f else 0.88f),
                                        mode = GlassColorBlendMode.SrcOver
                                    )
                                )
                            }
                        }
                        val navBarStroke = if (isSoftGlass) {
                            softNavStroke
                        } else {
                            null
                        }
                        GlassNavigationBar(
                            items = glassItems,
                            selectedIndex = selectedTab,
                            onSelect = { index -> selectPage(index) },
                            backdrop = bottomBackdrop,
                            style = neutralPassthroughGlassStyle,
                            material = navBarMaterial,
                            stroke = navBarStroke,
                            indicatorColor = if (darkUi) {
                                Color.White.copy(alpha = if (isSoftGlass) 0.16f else 0.11f)
                            } else {
                                Color.Black.copy(alpha = if (isSoftGlass) 0.10f else 0.085f)
                            },
                            indicatorPressedColor = if (darkUi) {
                                Color.White.copy(alpha = 0.26f)
                            } else {
                                Color.Black.copy(alpha = 0.16f)
                            },
                            selectedColor = MiuixTheme.colorScheme.primary,
                            unselectedColor = MiuixTheme.colorScheme.onSurface.copy(
                                alpha = if (darkUi) 0.84f else 0.88f
                            ),
                            capsuleMaxWidth = GlassNavigationBarDefaults.maxWidth(navTabs.size)
                        )
                        }
                    }
                }
            }
        }
    ) { outerPadding ->
        val bottomPadding = outerPadding.calculateBottomPadding()
        CompositionLocalProvider(LocalPopupBackdrop provides bottomBackdrop) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .barBackdropSource(bottomBackdrop),
            beyondViewportPageCount = 2,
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
                        runtimeRefreshing = runtimeRefreshing,
                        runtimeRefreshedTick = runtimeRefreshedTick,
                        cardColors = cardColors,
                        contentPadding = padding,
                        scrollBehavior = behavior,
                        onRefreshRuntime = { triggerManualRuntimeRefresh() }
                    )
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
                        onOpenFeatureUnlock = {
                            controller.refreshNativeFeatures()
                            activeSubPage = SubPage.FeatureUnlock
                        },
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
                        updateManager = updateManager,
                        onOpenLicenses = { activeSubPage = SubPage.License }
                    )
                }
            }
        }
        }
    }
            }
        }
    }

    val oversizePromptData = renderedOversizeVideoPrompt
    WindowDialog(
        show = oversizeVideoPrompt != null && oversizePromptData != null,
        title = tr("视频文件过大", "Video file too large"),
        summary = if (oversizePromptData != null) {
            val sizeText = VideoTrimHelper.formatSizeMb(oversizePromptData.sizeBytes)
            tr(
                "所选视频大小约 $sizeText，超过 50 MB 上限，需要裁剪片段后使用。",
                "The selected video is $sizeText, exceeding the 50 MB limit. Trim a shorter clip or select another video."
            )
        } else {
            ""
        },
        onDismissRequest = { showOversizeVideo(null) }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = {
                    val prompt = oversizeVideoPrompt
                    showOversizeVideo(null)
                    if (prompt != null) {
                        pendingKind = prompt.kind
                        pickVideo.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("重新选择", "Reselect"))
            }
            Button(
                onClick = {
                    val prompt = oversizeVideoPrompt
                    showOversizeVideo(null)
                    if (prompt != null) {
                        launchCrop(
                            uri = prompt.uri,
                            kind = prompt.kind,
                            isVideo = true,
                            trimFirst = true
                        )
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()
            ) {
                Text(tr("裁剪", "Trim"))
            }
        }
    }

    val showBgConflictDialog = bgConflictPrompt != null
    val bgConflictTitle = when (renderedBgConflictPrompt) {
        is BackgroundConflictPrompt.DisableSlideshowForVideo ->
            tr("关闭相册轮播？", "Disable album slideshow?")
        is BackgroundConflictPrompt.DisableVideoForSlideshow ->
            tr("关闭视频背景？", "Disable video background?")
    }
    val bgConflictSummary = when (renderedBgConflictPrompt) {
        is BackgroundConflictPrompt.DisableSlideshowForVideo -> tr(
            "当前已启用相册轮播，启用视频背景需先关闭相册轮播。",
            "Album slideshow is currently enabled. Disable it to enable video background?"
        )
        is BackgroundConflictPrompt.DisableVideoForSlideshow -> tr(
            "当前已启用视频背景，启用相册轮播需先关闭视频背景。",
            "Video background is currently enabled. Disable it to enable album slideshow?"
        )
    }
    WindowDialog(
        show = showBgConflictDialog,
        title = bgConflictTitle,
        summary = bgConflictSummary,
        onDismissRequest = { showBgConflict(null) }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showBgConflict(null) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    val prompt = bgConflictPrompt
                    showBgConflict(null)
                    when (prompt) {
                        is BackgroundConflictPrompt.DisableSlideshowForVideo ->
                            controller.setVideoEnabled(
                                kind = prompt.kind,
                                enabled = true,
                                disableSlideshowIfNeeded = true
                            )
                        is BackgroundConflictPrompt.DisableVideoForSlideshow ->
                            controller.setSlideshowEnabled(
                                kind = prompt.kind,
                                enabled = true,
                                disableVideoIfNeeded = true
                            )
                        null -> Unit
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()
            ) {
                Text(tr("关闭", "Disable"))
            }
        }
    }

    val showRestartDialog = restartDialog != RestartDialogState.Hidden
    val restartDialogTitle = when (renderedRestartDialog) {
        RestartDialogState.Checking -> tr("正在检查root权限", "Checking root access")
        RestartDialogState.NoRoot -> tr("未获取root权限", "Root access not granted")
        RestartDialogState.Confirm -> tr("重启作用域应用", "Restart scoped apps")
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
            "选择需要重启的应用",
            "Select apps to restart"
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
                val restartTargets = buildList {
                    add(tr("手机管家", "Security Center") to ThemeEntry.TARGET_PACKAGE)
                    if (controller.securityAddScopeEnabled || controller.securityAddInstalled) {
                        add(tr("系统服务组件", "System Service Plugin") to ThemeEntry.SECURITY_ADD_PACKAGE)
                    }
                    if (controller.joyoseScopeEnabled ||
                        runCatching {
                            context.packageManager.getPackageInfo(ThemeEntry.JOYOSE_PACKAGE, 0)
                            true
                        }.getOrDefault(false)
                    ) {
                        add("Joyose" to ThemeEntry.JOYOSE_PACKAGE)
                    }
                    if (controller.phoneScopeEnabled) {
                        add(tr("电话服务", "Phone Services") to ThemeEntry.PHONE_PACKAGE)
                    }
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    restartTargets.forEach { (appName, pkgName) ->
                        val checked = pkgName in selectedRestartPackages
                        val toggle = {
                            selectedRestartPackages = if (checked) {
                                selectedRestartPackages - pkgName
                            } else {
                                selectedRestartPackages + pkgName
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = toggle)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                state = ToggleableState(checked),
                                onClick = toggle
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = appName,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Normal,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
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
                            onClick = { executeScopeRestart(selectedRestartPackages) },
                            enabled = selectedRestartPackages.isNotEmpty(),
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

    UpdateDialogHost(updateManager)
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
        selected && pressed -> 0.5f
        selected -> 1f
        pressed -> FloatingNavigationBarDefaults.UnselectedAlpha * 0.65f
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
        selected && pressed -> 0.5f
        selected -> 1f
        pressed -> FloatingNavigationBarDefaults.UnselectedAlpha * 0.65f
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
private fun BetaNoticeCard() {
    val darkUi = LocalPerfDark.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = if (darkUi) Color(0xFF352C16) else Color(0xFFFFF3D6),
            contentColor = if (darkUi) Color(0xFFFFE3A3) else Color(0xFF6A4A00)
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = tr(
                    "当前为测试版（v${BuildConfig.VERSION_NAME}），仅供灰度测试，可能存在不稳定或未完善之处。如遇异常请导出诊断日志反馈。",
                    "This is a beta build (v${BuildConfig.VERSION_NAME}) for preview testing only and may contain unfinished changes. Export diagnostic logs if you run into any issues."
                ),
                fontSize = 13.sp
            )
        }
    }
}

private fun isBetaVersion(): Boolean {
    val v = BuildConfig.VERSION_NAME.lowercase()
    return "beta" in v || "alpha" in v || "rc" in v || "dev" in v
}

@Composable
private fun HomePage(
    controller: AppController,
    runtime: RuntimeStatus,
    runtimeRefreshing: Boolean,
    runtimeRefreshedTick: Int,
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
                if (isBetaVersion()) {
                    BetaNoticeCard()
                    Spacer(Modifier.height(12.dp))
                }
                RuntimeCard(
                    runtime = runtime,
                    themeEnabled = controller.enabled,
                    isRefreshing = runtimeRefreshing,
                    refreshedTick = runtimeRefreshedTick,
                    onRefresh = onRefreshRuntime
                )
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
    isRefreshing: Boolean,
    refreshedTick: Int,
    onRefresh: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var spinCount by remember { mutableStateOf(0) }
    var showRefreshedLabel by remember { mutableStateOf(false) }
    LaunchedEffect(refreshedTick) {
        if (refreshedTick > 0) {
            showRefreshedLabel = true
            delay(1400L)
            showRefreshedLabel = false
        }
    }
    val spinRotation by animateFloatAsState(
        targetValue = spinCount * 360f,
        animationSpec = tween(durationMillis = 480),
        label = "runtimeCardRefreshSpin"
    )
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
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                spinCount++
                onRefresh()
            },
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
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 14.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val statusHint = when {
                        isRefreshing -> tr("刷新中…", "Refreshing…")
                        showRefreshedLabel -> tr("已刷新", "Refreshed")
                        else -> null
                    }
                    if (statusHint != null) {
                        Text(
                            text = statusHint,
                            fontSize = 12.sp,
                            color = contentColor.copy(alpha = 0.72f)
                        )
                    }
                    Icon(
                        imageVector = MiuixIcons.Refresh,
                        contentDescription = tr("刷新状态", "Refresh status"),
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = spinRotation },
                        tint = contentColor.copy(alpha = if (isRefreshing) 0.9f else 0.58f)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp, 14.dp),
                    contentAlignment = Alignment.TopStart
                ) {
                    Column(modifier = Modifier.padding(end = 72.dp)) {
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
    val selectedScopes = buildList {
        if (runtime.scopeEnabled) add(tr("手机管家", "Security Center"))
        if (runtime.joyoseScopeEnabled) add("Joyose")
        if (runtime.phoneScopeEnabled) add(tr("电话服务", "Phone Services"))
        if (runtime.systemScopeEnabled) add(tr("系统框架", "System Framework"))
    }
    val scope = when {
        !runtime.serviceConnected -> tr("Xposed 未连接", "Xposed not connected")
        selectedScopes.isNotEmpty() -> if (english) {
            "${selectedScopes.joinToString(", ")} selected"
        } else {
            "已勾选${selectedScopes.joinToString("、")}"
        }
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
    onOpenFeatureUnlock: () -> Unit,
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
                        summary = tr("曲线图表、性能数据、自定义背景", "Curve chart, metrics, custom background"),
                        onClick = onOpenCustomization
                    )
                }

                Spacer(Modifier.height(12.dp))
                SmallTitle(
                    text = tr("限定功能", "Exclusive features"),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                )
                val unlockedCount = controller.unlockedFeatures.count {
                    controller.featureState(it) == FeatureSupportState.UNLOCKABLE
                }
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                    ArrowPreference(
                        title = tr("解锁限定功能", "Unlock exclusive features"),
                        summary = if (unlockedCount > 0) {
                            tr(
                                "已启用 $unlockedCount 项解锁 · 游戏工具箱、视频工具箱与其他",
                                "$unlockedCount unlocked · Game Toolbox, Video Toolbox & more"
                            )
                        } else {
                            tr(
                                "游戏工具箱、视频工具箱与其他机型限定功能",
                                "Device-exclusive features for Game, Video Toolbox & more"
                            )
                        },
                        onClick = onOpenFeatureUnlock
                    )
                }

                Spacer(Modifier.height(12.dp))
                SmallTitle(
                    text = tr("外观", "Appearance"),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                )
                Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                    AppDropdownPreference(
                        title = tr("主题模式", "Theme mode"),
                        summary = themeMode.label(english),
                        items = AppThemeMode.entries.map { it.label(english) },
                        selectedIndex = AppThemeMode.entries.indexOf(themeMode),
                        onSelectedIndexChange = { index ->
                            onThemeModeChange(AppThemeMode.entries[index])
                        }
                    )
                    AppDropdownPreference(
                        title = tr("底部导航栏样式", "Bottom navigation bar style"),
                        summary = navBarStyle.label(english),
                        items = NavBarStyle.entries.map { it.label(english) },
                        selectedIndex = NavBarStyle.entries.indexOf(navBarStyle),
                        onSelectedIndexChange = { index ->
                            onNavBarStyleChange(NavBarStyle.entries[index])
                        }
                    )
                    AppDropdownPreference(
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
                    AppDropdownPreference(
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
                    AppDropdownPreference(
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
                    AppDropdownPreference(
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
    FeatureUnlock(1),
    License(1),
    LogViewer(1),
    Metrics(2),
    Background(2),
    VideoBackground(2),
    SidebarStyle(2),
    AudioEnhanceUnlock(2);

    val parent: SubPage?
        get() = when (this) {
            None -> null
            Customization, FeatureUnlock, License, LogViewer -> None
            Metrics, Background, VideoBackground, SidebarStyle -> Customization
            AudioEnhanceUnlock -> FeatureUnlock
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
    onRestartClick: () -> Unit,
    onOpenMetricsSettings: () -> Unit,
    onOpenBackgroundSettings: () -> Unit,
    onOpenVideoBackgroundSettings: () -> Unit,
    onOpenSidebarStyleSettings: () -> Unit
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
                CompositionLocalProvider(LocalPopupBackdrop provides topBackdrop) {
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
                        AppDropdownPreference(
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
                        text = tr("面板布局", "Panel layout"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        val materialItems = listOf(
                            tr("轻透磨砂", "Light frosted"),
                            tr("柔光玻璃", "Soft glass"),
                            tr("液态玻璃", "Liquid glass")
                        )
                        val materialIndex = SidebarMaterialStyle.entries
                            .indexOf(controller.sidebarMaterial)
                            .coerceAtLeast(0)
                        SwitchPreference(
                            checked = controller.hideGameHeader,
                            onCheckedChange = { controller.updateHideGameHeader(it) },
                            title = tr("隐藏顶部标签栏", "Hide top tab bar"),
                            summary = tr(
                                "移除「游戏工具 / 游戏中心」顶栏",
                                "Remove the Gaming Tools / Games header bar"
                            ),
                            enabled = canEdit
                        )
                        AppDropdownPreference(
                            title = tr("侧边栏材质", "Sidebar material"),
                            summary = materialItems[materialIndex],
                            items = materialItems,
                            selectedIndex = materialIndex,
                            onSelectedIndexChange = { index ->
                                SidebarMaterialStyle.entries.getOrNull(index)?.let {
                                    controller.updateSidebarMaterial(it)
                                }
                            },
                            enabled = canEdit
                        )
                        SwitchPreference(
                            checked = controller.fullDockCapsule,
                            onCheckedChange = { controller.updateFullDockCapsule(it) },
                            title = tr("快捷栏完整胶囊圆角", "Full capsule dock corners"),
                            summary = tr(
                                "将快捷栏改为圆角胶囊外观",
                                "Give the dock strip a rounded capsule look"
                            ),
                            enabled = canEdit
                        )
                        SwitchPreference(
                            checked = controller.landscapeTwoColDock,
                            onCheckedChange = { controller.updateLandscapeTwoColDock(it) },
                            title = tr("横屏双排侧边栏", "Landscape 2-column sidebar"),
                            summary = tr(
                                "横屏时将快捷应用侧边栏切换为双列排布",
                                "Switch the quick-launch sidebar to two columns in landscape"
                            ),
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
                                title = tr("自定义游戏侧边栏背景", "Game sidebar background"),
                                summary = if (controller.isSyncedToOther(SidebarTarget.GAME)) {
                                    tr("已同步视频侧边栏设置", "Synced with Video Sidebar settings")
                                } else {
                                    tr(
                                        "效果预览、横竖屏独立背景与不透明度",
                                        "Preview, separate portrait/landscape background & opacity"
                                    )
                                },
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
                            ArrowPreference(
                                title = tr("自定义视频侧边栏背景", "Video sidebar background"),
                                summary = if (controller.isSyncedToOther(SidebarTarget.VIDEO)) {
                                    tr("已同步游戏侧边栏设置", "Synced with Game Sidebar settings")
                                } else {
                                    tr(
                                        "效果预览、横竖屏独立背景与不透明度",
                                        "Preview, separate portrait/landscape background & opacity"
                                    )
                                },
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
                                onClick = onOpenVideoBackgroundSettings,
                                enabled = canEdit
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("文字、图标与颜色", "Text, icons & colors"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        val styleModeLabel = when (controller.sidebarStyleMode) {
                            SidebarStyleMode.DEFAULT -> tr("原厂默认", "Stock default")
                            SidebarStyleMode.DYNAMIC -> tr("自动动态取色", "Auto dynamic colors")
                            SidebarStyleMode.CUSTOM -> tr("手动自定义", "Custom colors")
                        }
                        val styleSummary = if (controller.customFontEnabled && controller.customFontName.isNotEmpty()) {
                            "$styleModeLabel · ${controller.customFontName}"
                        } else {
                            styleModeLabel
                        }
                        ArrowPreference(
                            title = tr("侧边栏文字与图标样式", "Sidebar text & icon style"),
                            summary = styleSummary,
                            startAction = {
                                Icon(
                                    imageVector = MiuixIcons.Settings,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .size(22.dp)
                                )
                            },
                            onClick = onOpenSidebarStyleSettings,
                            enabled = canEdit
                        )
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
                            controller.hideGameHeader ||
                            controller.sidebarMaterial != SidebarMaterialStyle.DEFAULT ||
                            controller.fullDockCapsule ||
                            controller.landscapeTwoColDock ||
                            controller.hasAnyCustomBackgroundChanges() ||
                            controller.hasAnyCustomStyleChanges()
                        )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ArrowPreference(
                            title = tr("恢复默认设置", "Reset to default settings"),
                            summary = tr(
                                "恢复默认曲线图表、显示指标与自定义背景",
                                "Restore default chart, metrics, and backgrounds"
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

private fun exclusiveFeatureTitle(feature: ExclusiveFeature, english: Boolean): String = when (feature) {
    ExclusiveFeature.GAME_GUNSIGHT -> if (english) "Crosshair assist" else "准星辅助"
    ExclusiveFeature.GAME_MACRO_BLACKLIST -> if (english) {
        "Remove auto combo blacklist"
    } else {
        "移除自动连招黑名单"
    }
    ExclusiveFeature.GAME_AUDIO_WHITELIST -> if (english) {
        "Unlock game audio whitelist"
    } else {
        "解锁游戏沉浸声白名单"
    }
    ExclusiveFeature.GAME_GPU_TUNER -> if (english) {
        "Unlock GPU settings"
    } else {
        "解锁 GPU 设置"
    }
    ExclusiveFeature.GAME_UPQ -> if (english) {
        "Unlock UPQ ultra-clear rendering"
    } else {
        "解锁 UPQ 极清渲染"
    }
    ExclusiveFeature.GAME_VRS -> if (english) {
        "Unlock VRS variable rate shading"
    } else {
        "解锁 VRS 可变速率着色"
    }
    ExclusiveFeature.GAME_GPU_FRC -> if (english) {
        "Unlock Snapdragon GPU AI FRC"
    } else {
        "解锁骁龙 GPU AI 插帧 (GFRC)"
    }
    ExclusiveFeature.GAME_NO_CLOUD_FPS_LIMIT -> if (english) {
        "Block Joyose cloud FPS limit"
    } else {
        "屏蔽云控降帧"
    }
    ExclusiveFeature.GAME_GYRO_BOOST -> if (english) "Gyroscope boost" else "陀螺仪加速"
    ExclusiveFeature.GAME_HDR -> if (english) {
        "Unlock display style & Game HDR"
    } else {
        "解锁画面风格游戏HDR"
    }
    ExclusiveFeature.GAME_WILD_BOOST -> if (english) "Wild Boost" else "狂暴引擎"
    ExclusiveFeature.GAME_HANGUP -> if (english) "Screen-off gaming" else "息屏挂机"
    ExclusiveFeature.GAME_WIFI_LOW_LATENCY -> if (english) "Wi-Fi low latency" else "Wi-Fi 低延迟"
    ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM -> if (english) "Disable secondary SIM" else "屏蔽副卡"
    ExclusiveFeature.GAME_ADD_SYSTEM_APPS -> if (english) "Allow adding system apps" else "允许添加系统应用"
    ExclusiveFeature.VTB_HANGUP -> if (english) "Screen-off playback" else "息屏听剧"
    ExclusiveFeature.VTB_DISPLAY_STYLE -> if (english) "Style" else "影像风格"
    ExclusiveFeature.VTB_FULL_DISPLAY_STYLE -> if (english) "Full display styles" else "完整影像风格"
    ExclusiveFeature.VTB_THEATRE_MODE -> if (english) "Theatre mode" else "影院模式"
    ExclusiveFeature.VTB_DUAL_CORE_VISUAL -> if (english) "Dual-core visual" else "双芯视效"
    ExclusiveFeature.VTB_FRC -> if (english) "Motion compensation" else "动态画面补偿"
    ExclusiveFeature.VTB_SUPER_RES -> if (english) "Ultra-clear playback" else "极清播放"
    ExclusiveFeature.VTB_VPP_AIE -> if (english) "Image contour enhancement" else "影像轮廓增强"
    ExclusiveFeature.VTB_DOLBY_VISION -> if (english) "Dolby Vision" else "杜比视界"
    ExclusiveFeature.VTB_AUDIO_DOLBY -> if (english) "Dolby Atmos" else "杜比全景声"
    ExclusiveFeature.VTB_AUDIO_IMMERSIVE -> if (english) "Immersive sound" else "沉浸声"
    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING -> if (english) "Head tracking" else "头部追踪"
    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST -> if (english) {
        "Unlock head-tracking earbud whitelist"
    } else {
        "解锁头部追踪耳机白名单"
    }
    ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL -> if (english) "Surround & vocal enhancement" else "环绕与人声"
    ExclusiveFeature.OTHER_FREEFORM_BLACKLIST -> if (english) {
        "Remove freeform app blacklist"
    } else {
        "解除小窗应用黑名单"
    }
}

private fun exclusiveFeatureHardwareUnsupportedSummary(
    feature: ExclusiveFeature,
    english: Boolean
): String = when (feature) {
    ExclusiveFeature.GAME_MACRO_BLACKLIST -> if (english) {
        "Auto combo is not supported on this device"
    } else {
        "当前设备不支持自动连招功能"
    }
    ExclusiveFeature.GAME_AUDIO_WHITELIST -> if (english) {
        "Game audio effect engine not found on this device"
    } else {
        "当前设备不支持游戏沉浸声引擎"
    }
    ExclusiveFeature.GAME_GPU_TUNER -> if (english) {
        "Joyose service not found on this device"
    } else {
        "当前设备未安装 Joyose 服务，不支持"
    }
    ExclusiveFeature.GAME_UPQ -> if (english) {
        "Joyose GPU Tuner service not found on this device"
    } else {
        "当前设备缺少 Joyose GPU 调优服务，不支持"
    }
    ExclusiveFeature.GAME_VRS -> if (english) {
        "GPU hardware does not support VRS (requires Adreno 660+) or Joyose is missing"
    } else {
        "当前 GPU 硬件不支持可变速率着色（高通需 Adreno 660 及以上）或缺少 Joyose 服务"
    }
    ExclusiveFeature.GAME_GPU_FRC -> if (english) {
        "Requires Snapdragon 8 Elite/Ultra without discrete display chip and Qualcomm GPP service"
    } else {
        "需要无独显芯片的高通旗舰平台（骁龙 8 至尊版/超级至尊版）及系统 GPP 插帧驱动"
    }
    ExclusiveFeature.GAME_NO_CLOUD_FPS_LIMIT -> if (english) {
        "Joyose service not found on this device"
    } else {
        "当前设备未安装 Joyose 服务，不支持"
    }
    ExclusiveFeature.GAME_GYRO_BOOST -> if (english) {
        "No gyroscope sensor detected; hardware not supported"
    } else {
        "当前设备无陀螺仪传感器，硬件不支持"
    }
    ExclusiveFeature.GAME_HDR -> if (english) {
        "System display feature service not found on this device"
    } else {
        "当前设备缺少显示色彩服务，不支持"
    }
    ExclusiveFeature.VTB_DUAL_CORE_VISUAL -> if (english) {
        "No independent display chip detected; hardware not supported"
    } else {
        "当前设备无独显芯片，硬件不支持"
    }
    ExclusiveFeature.VTB_AUDIO_DOLBY -> if (english) {
        "Dolby Atmos audio HAL/library not found on this device"
    } else {
        "当前设备缺少杜比音频组件，不支持"
    }
    ExclusiveFeature.VTB_AUDIO_IMMERSIVE -> if (english) {
        "Requires Android 12L+ or system spatial audio framework"
    } else {
        "当前系统缺少空间音频框架，不支持"
    }
    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING,
    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST -> if (english) {
        "System head-tracking audio framework not found"
    } else {
        "当前设备缺少头部追踪音频组件，不支持"
    }
    else -> if (english) {
        "Hardware not supported on this device"
    } else {
        "当前设备硬件不支持"
    }
}

private fun exclusiveFeatureSummary(feature: ExclusiveFeature, english: Boolean): String = when (feature) {
    ExclusiveFeature.GAME_GUNSIGHT -> if (english) {
        "Unlock Game Turbo crosshair overlay; restart required"
    } else {
        "解锁游戏工具箱准星辅助浮窗，重启生效"
    }
    ExclusiveFeature.GAME_MACRO_BLACKLIST -> if (english) {
        "Bypass local & cloud blacklists for Auto Combo; takes effect immediately"
    } else {
        "解除自动连招本地及云控游戏黑名单，即时生效"
    }
    ExclusiveFeature.GAME_AUDIO_WHITELIST -> if (english) {
        "Bypass Game Immersive Sound whitelist; enable System Framework & reboot"
    } else {
        "解除游戏沉浸声白名单限制，需勾选系统框架并重启手机生效"
    }
    ExclusiveFeature.GAME_GPU_TUNER -> if (english) {
        "Adds game GPU settings to the bottom center of Game Space when enabled"
    } else {
        "开启后「游戏空间」的底部中间增加游戏 GPU 相关设置"
    }
    ExclusiveFeature.GAME_UPQ -> if (english) {
        "Bypass UPQ device & cooler limits (Genshin & HSR only); enable Joyose scope"
    } else {
        "解除 UPQ 机型与背夹限制（仅原神、星铁可用），需勾选 Joyose 作用域"
    }
    ExclusiveFeature.GAME_VRS -> if (english) {
        "Unlock GPU custom panel & VRS whitelist; enable Joyose scope"
    } else {
        "开放 GPU 自定义与 VRS 白名单，需勾选 Joyose 作用域"
    }
    ExclusiveFeature.GAME_GPU_FRC -> if (english) {
        "Unlock Qualcomm GFRC hardware AI FRC (whitelisted games only); enable Joyose scope"
    } else {
        "解锁高通 GFRC 硬件级 AI 插帧（仅系统白名单游戏可用），需勾选 Joyose 作用域"
    }
    ExclusiveFeature.GAME_NO_CLOUD_FPS_LIMIT -> if (english) {
        "Block Joyose cloud dynamic FPS throttling; enable Joyose scope"
    } else {
        "拦截 Joyose 云控动态降帧，需勾选 Joyose 作用域"
    }
    ExclusiveFeature.GAME_GYRO_BOOST -> if (english) {
        "Unlock Game Turbo gyroscope boost (supported games only); restart required"
    } else {
        "解锁游戏工具箱陀螺仪加速（仅支持陀螺仪的游戏可用），重启生效"
    }
    ExclusiveFeature.GAME_HDR -> if (english) {
        "Unlock Game Turbo display styles and Game HDR mode; restart required"
    } else {
        "解锁游戏画面风格及游戏 HDR 模式，重启生效"
    }
    ExclusiveFeature.GAME_WILD_BOOST -> if (english) {
        "Unlock Wild Boost and bypass region restrictions; restart required"
    } else {
        "解锁狂暴引擎并解除地区白名单限制，重启生效"
    }
    ExclusiveFeature.GAME_HANGUP -> if (english) {
        "Restore screen-off gaming hangup entry; restart required"
    } else {
        "恢复游戏工具箱息屏挂机入口，重启生效"
    }
    ExclusiveFeature.GAME_WIFI_LOW_LATENCY -> if (english) {
        "Unlock Wi-Fi low-latency mode and network optimization; restart required"
    } else {
        "解锁 Wi-Fi 低延迟与网络调度优化，重启生效"
    }
    ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM -> if (english) {
        "Disable secondary SIM on mobile data (Smart Dual-SIM off); enable Phone Services scope"
    } else {
        "移动网络游戏且关闭智能双卡时屏蔽副卡，需勾选电话服务作用域"
    }
    ExclusiveFeature.GAME_ADD_SYSTEM_APPS -> if (english) {
        "Allow adding system apps in Game Space; takes effect immediately"
    } else {
        "允许在游戏空间添加系统应用，即时生效"
    }
    ExclusiveFeature.VTB_HANGUP -> if (english) {
        "Restore screen-off playback entry; restart required"
    } else {
        "恢复视频工具箱息屏听剧入口，重启生效"
    }
    ExclusiveFeature.VTB_DISPLAY_STYLE -> if (english) {
        "Unlock Video Toolbox display style filters; restart required"
    } else {
        "解锁视频工具箱影像风格滤镜，重启生效"
    }
    ExclusiveFeature.VTB_FULL_DISPLAY_STYLE -> if (english) {
        "Restore all 12 video display style filters; restart required"
    } else {
        "恢复全部 12 种视频影像风格滤镜，重启生效"
    }
    ExclusiveFeature.VTB_THEATRE_MODE -> if (english) {
        "Unlock Theatre Mode (requires hardware support); restart required"
    } else {
        "解锁影院模式画质与音效增强（需硬件支持），重启生效"
    }
    ExclusiveFeature.VTB_DUAL_CORE_VISUAL -> if (english) {
        "Unlock Dual-Core Visual entry; restart required"
    } else {
        "解锁独显芯片双芯视效入口，重启生效"
    }
    ExclusiveFeature.VTB_FRC -> if (english) {
        "Unlock MEMC motion compensation (requires driver/VPP support); restart required"
    } else {
        "解锁视频动态画面补偿插帧（需底层算法支持），重启生效"
    }
    ExclusiveFeature.VTB_SUPER_RES -> if (english) {
        "Unlock AI video super-resolution (requires media algorithm); restart required"
    } else {
        "解锁视频 AI 超分极清播放（需底层算法支持），重启生效"
    }
    ExclusiveFeature.VTB_VPP_AIE -> if (english) {
        "Unlock video contour enhancement (requires vendor VPP library); restart required"
    } else {
        "解锁视频影像轮廓增强开关（需底层画质库支持），重启生效"
    }
    ExclusiveFeature.VTB_DOLBY_VISION -> if (english) {
        "Unlock Dolby Vision toggle (requires display pipeline support); restart required"
    } else {
        "解锁视频工具箱杜比视界开关（需显示管线支持），重启生效"
    }
    ExclusiveFeature.VTB_AUDIO_DOLBY -> if (english) {
        "Unlock Dolby Atmos and dialog enhancer; restart required"
    } else {
        "解锁杜比全景声与对白增强，重启生效"
    }
    ExclusiveFeature.VTB_AUDIO_IMMERSIVE -> if (english) {
        "Unlock Video Toolbox Immersive Sound toggle; restart required"
    } else {
        "解锁视频工具箱沉浸声开关，重启生效"
    }
    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING -> if (english) {
        "Unlock spatial audio head-tracking (requires compatible earphones); restart required"
    } else {
        "解锁空间音频头部追踪开关（需兼容耳机），重启生效"
    }
    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST -> if (english) {
        "Bypass head-tracking earbud whitelist (requires HID head-tracking); restart required"
    } else {
        "解除头部追踪耳机型号白名单（需耳机支持头追协议），重启生效"
    }
    ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL -> if (english) {
        "Unlock surround sound and vocal enhancement; restart required"
    } else {
        "解锁虚拟环绕声与人声增强，重启生效"
    }
    ExclusiveFeature.OTHER_FREEFORM_BLACKLIST -> if (english) {
        "Bypass system & sidebar freeform app blacklist; enable System Framework & reboot"
    } else {
        "解除系统与侧边栏小窗应用黑名单，需勾选系统框架并重启手机生效"
    }
}

private fun requiredRestartPackagesForFeature(
    feature: ExclusiveFeature,
    controller: AppController
): List<String> = when (feature) {
    ExclusiveFeature.GAME_MACRO_BLACKLIST,
    ExclusiveFeature.GAME_AUDIO_WHITELIST -> emptyList()

    ExclusiveFeature.OTHER_FREEFORM_BLACKLIST ->
        if (controller.systemLoaded) listOf(ThemeEntry.TARGET_PACKAGE) else emptyList()

    ExclusiveFeature.GAME_GPU_TUNER,
    ExclusiveFeature.GAME_UPQ,
    ExclusiveFeature.GAME_VRS,
    ExclusiveFeature.GAME_GPU_FRC -> buildList {
        add(ThemeEntry.TARGET_PACKAGE)
        if (!controller.joyoseLoaded) add(ThemeEntry.JOYOSE_PACKAGE)
    }

    ExclusiveFeature.GAME_NO_CLOUD_FPS_LIMIT ->
        if (controller.joyoseLoaded) emptyList() else listOf(ThemeEntry.JOYOSE_PACKAGE)

    ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM -> buildList {
        add(ThemeEntry.TARGET_PACKAGE)
        if (!controller.phoneLoaded) add(ThemeEntry.PHONE_PACKAGE)
    }

    ExclusiveFeature.GAME_ADD_SYSTEM_APPS ->
        if (controller.securityAddInstalled && !controller.securityAddLoaded) {
            listOf(ThemeEntry.SECURITY_ADD_PACKAGE)
        } else {
            emptyList()
        }

    ExclusiveFeature.GAME_GUNSIGHT,
    ExclusiveFeature.GAME_GYRO_BOOST,
    ExclusiveFeature.GAME_HDR,
    ExclusiveFeature.GAME_WILD_BOOST,
    ExclusiveFeature.GAME_HANGUP,
    ExclusiveFeature.GAME_WIFI_LOW_LATENCY,
    ExclusiveFeature.VTB_HANGUP,
    ExclusiveFeature.VTB_DISPLAY_STYLE,
    ExclusiveFeature.VTB_FULL_DISPLAY_STYLE,
    ExclusiveFeature.VTB_THEATRE_MODE,
    ExclusiveFeature.VTB_DUAL_CORE_VISUAL,
    ExclusiveFeature.VTB_FRC,
    ExclusiveFeature.VTB_SUPER_RES,
    ExclusiveFeature.VTB_VPP_AIE,
    ExclusiveFeature.VTB_DOLBY_VISION,
    ExclusiveFeature.VTB_AUDIO_DOLBY,
    ExclusiveFeature.VTB_AUDIO_IMMERSIVE,
    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING,
    ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST,
    ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL -> listOf(ThemeEntry.TARGET_PACKAGE)
}

private fun scopePackageDisplayName(pkg: String, english: Boolean): String = when (pkg) {
    ThemeEntry.TARGET_PACKAGE -> if (english) "Security Center" else "手机管家"
    ThemeEntry.SECURITY_ADD_PACKAGE -> if (english) "System Service Plugin" else "系统服务组件"
    ThemeEntry.JOYOSE_PACKAGE -> "Joyose"
    ThemeEntry.PHONE_PACKAGE -> if (english) "Phone Services" else "电话服务"
    else -> pkg
}

@Composable
private fun ExclusiveFeatureSwitchItem(
    feature: ExclusiveFeature,
    controller: AppController,
    canEdit: Boolean,
    english: Boolean
) {
    val state = controller.featureState(feature)
    val coroutineScope = rememberCoroutineScope()
    val featureTitle = exclusiveFeatureTitle(feature, english)
    var showRebootHintDialog by remember { mutableStateOf(false) }
    var showSecondarySimConfirmDialog by remember { mutableStateOf(false) }
    var showScopeRestartDialog by remember { mutableStateOf(false) }
    var pendingRestartPackages by remember { mutableStateOf<List<String>>(emptyList()) }
    var isRestartingScope by remember { mutableStateOf(false) }
    var restartErrorText by remember { mutableStateOf<String?>(null) }

    fun proceedEnableFeature() {
        val restartPkgs = requiredRestartPackagesForFeature(feature, controller)
        if (restartPkgs.isNotEmpty()) {
            pendingRestartPackages = restartPkgs
            restartErrorText = null
            isRestartingScope = false
            showScopeRestartDialog = true
        } else {
            controller.updateFeatureUnlock(feature, true)
            if ((feature == ExclusiveFeature.GAME_AUDIO_WHITELIST ||
                    feature == ExclusiveFeature.OTHER_FREEFORM_BLACKLIST) &&
                !controller.systemLoaded
            ) {
                showRebootHintDialog = true
            }
        }
    }

    SwitchPreference(
        checked = when (state) {
            FeatureSupportState.NATIVE_SUPPORTED -> true
            FeatureSupportState.HARDWARE_UNSUPPORTED,
            FeatureSupportState.SUPERSEDED_BY_DUAL_DPU,
            FeatureSupportState.SUPERSEDED_BY_DSDA -> false
            FeatureSupportState.UNLOCKABLE -> controller.isFeatureUnlocked(feature)
        },
        onCheckedChange = { checked ->
            if (!checked) {
                controller.updateFeatureUnlock(feature, false)
            } else if (feature == ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM) {
                showSecondarySimConfirmDialog = true
            } else {
                proceedEnableFeature()
            }
        },
        title = featureTitle,
        summary = when (state) {
            FeatureSupportState.NATIVE_SUPPORTED ->
                tr("当前设备原生已支持", "Natively supported on this device")
            FeatureSupportState.HARDWARE_UNSUPPORTED ->
                exclusiveFeatureHardwareUnsupportedSummary(feature, english)
            FeatureSupportState.SUPERSEDED_BY_DUAL_DPU ->
                tr(
                    "当前设备已由双芯视效提供插帧功能",
                    "Replaced by Dual-Core Visual on this device"
                )
            FeatureSupportState.SUPERSEDED_BY_DSDA ->
                tr(
                    "设备已支持体验更佳的双卡双通",
                    "Device already supports Dual-SIM Dual-Active (DSDA)"
                )
            FeatureSupportState.UNLOCKABLE -> {
                when (feature) {
                    ExclusiveFeature.GAME_AUDIO_WHITELIST -> when {
                        controller.systemLoaded -> tr(
                            "系统框架已就绪，为所有游戏加速应用启用游戏沉浸声，即时生效",
                            "System Framework ready; enables Game Immersive Sound for all games immediately"
                        )
                        controller.systemScopeEnabled -> tr(
                            "解除游戏沉浸声白名单限制，重启手机生效",
                            "Bypass Game Immersive Sound whitelist; reboot device to apply"
                        )
                        else -> exclusiveFeatureSummary(feature, english)
                    }
                    ExclusiveFeature.GAME_UPQ -> when {
                        controller.joyoseLoaded -> tr(
                            "Joyose 已就绪，解除 UPQ 机型与背夹限制（仅原神、星铁可用），重启生效",
                            "Joyose ready; bypasses UPQ device & cooler limits (Genshin & HSR only), restart required"
                        )
                        controller.joyoseScopeEnabled -> tr(
                            "解除 UPQ 机型与背夹限制（仅原神、星铁可用），需重启手机管家与 Joyose",
                            "Bypass UPQ limits (Genshin & HSR only); restart Security Center & Joyose"
                        )
                        else -> exclusiveFeatureSummary(feature, english)
                    }
                    ExclusiveFeature.GAME_VRS -> when {
                        controller.joyoseLoaded -> tr(
                            "Joyose 已就绪，开放 GPU 自定义与 VRS 白名单，重启生效",
                            "Joyose ready; unlocks GPU custom panel & VRS whitelist, restart required"
                        )
                        controller.joyoseScopeEnabled -> tr(
                            "开放 GPU 自定义与 VRS 白名单，需重启手机管家与 Joyose",
                            "Unlock GPU custom panel & VRS whitelist; restart Security Center & Joyose"
                        )
                        else -> exclusiveFeatureSummary(feature, english)
                    }
                    ExclusiveFeature.GAME_GPU_FRC -> when {
                        controller.joyoseLoaded -> tr(
                            "Joyose 已就绪，解锁高通 GFRC 硬件级 AI 插帧（仅系统白名单游戏可用），重启生效",
                            "Joyose ready; unlocks Qualcomm GFRC AI FRC (whitelisted games only), restart required"
                        )
                        controller.joyoseScopeEnabled -> tr(
                            "解锁高通 GFRC 硬件级 AI 插帧（仅系统白名单游戏可用），需重启手机管家与 Joyose",
                            "Unlock Qualcomm GFRC AI FRC (whitelisted games only); restart Security Center & Joyose"
                        )
                        else -> exclusiveFeatureSummary(feature, english)
                    }
                    ExclusiveFeature.GAME_NO_CLOUD_FPS_LIMIT -> when {
                        controller.joyoseLoaded && controller.isFeatureUnlocked(feature) -> tr(
                            "Joyose 已就绪，累计已拦截 ${controller.joyoseFpsBlockedCount} 次限帧请求",
                            "Joyose ready; ${controller.joyoseFpsBlockedCount} FPS-limit requests blocked"
                        )
                        controller.joyoseLoaded -> tr(
                            "Joyose 已就绪，开启后拦截云控动态降帧，即时生效",
                            "Joyose ready; enable to block cloud FPS throttling immediately"
                        )
                        controller.joyoseScopeEnabled -> tr(
                            "拦截 Joyose 云控动态降帧，需重启 Joyose 生效",
                            "Block Joyose cloud FPS throttling; restart Joyose to apply"
                        )
                        else -> exclusiveFeatureSummary(feature, english)
                    }
                    ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM -> when {
                        controller.phoneLoaded -> tr(
                            "电话服务已就绪，移动网络游戏且关闭智能双卡时屏蔽副卡，重启生效",
                            "Phone Services ready; disables secondary SIM on mobile data (Smart Dual-SIM off), restart required"
                        )
                        controller.phoneScopeEnabled -> tr(
                            "移动网络游戏且关闭智能双卡时屏蔽副卡，需重启手机管家与电话服务",
                            "Disable secondary SIM on mobile data (Smart Dual-SIM off); restart Security Center & Phone Services"
                        )
                        else -> exclusiveFeatureSummary(feature, english)
                    }
                    ExclusiveFeature.GAME_ADD_SYSTEM_APPS -> when {
                        !controller.securityAddInstalled -> exclusiveFeatureSummary(feature, english)
                        controller.securityAddLoaded -> tr(
                            "系统服务组件已就绪，允许在游戏空间添加系统应用，即时生效",
                            "System Service Plugin ready; allow adding system apps immediately"
                        )
                        controller.securityAddScopeEnabled -> tr(
                            "允许在游戏空间添加系统应用，需重启系统服务组件",
                            "Allow adding system apps; restart System Service Plugin to apply"
                        )
                        else -> tr(
                            "允许在游戏空间添加系统应用，需勾选系统服务组件作用域",
                            "Allow adding system apps; enable System Service Plugin scope"
                        )
                    }
                    ExclusiveFeature.OTHER_FREEFORM_BLACKLIST -> when {
                        controller.systemLoaded -> tr(
                            "系统框架已就绪，解除系统与侧边栏小窗应用黑名单，重启生效",
                            "System Framework ready; bypasses system & sidebar freeform blacklist, restart required"
                        )
                        controller.systemScopeEnabled -> tr(
                            "解除系统与侧边栏小窗应用黑名单，重启手机生效",
                            "Bypass system & sidebar freeform blacklist; reboot device to apply"
                        )
                        else -> exclusiveFeatureSummary(feature, english)
                    }
                    else -> exclusiveFeatureSummary(feature, english)
                }
            }
        },
        enabled = state == FeatureSupportState.UNLOCKABLE && canEdit
    )
    WindowDialog(
        show = showSecondarySimConfirmDialog,
        title = tr("开启屏蔽副卡", "Enable Disable Secondary SIM"),
        summary = tr(
            "如果开启，副卡功能将被禁用，在游戏中您可能无法收到来自副卡的短信或电话。",
            "If enabled, secondary SIM functionality will be disabled during gameplay, and you may not receive SMS or calls from the secondary SIM."
        ),
        onDismissRequest = { showSecondarySimConfirmDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showSecondarySimConfirmDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    showSecondarySimConfirmDialog = false
                    proceedEnableFeature()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()
            ) {
                Text(tr("确认开启", "Enable"))
            }
        }
    }
    WindowDialog(
        show = showScopeRestartDialog,
        title = tr("需要重启作用域生效", "Restart scope to apply"),
        summary = restartErrorText ?: tr(
            "开启「$featureTitle」需要重启以下应用才能生效：",
            "Enabling \"$featureTitle\" requires restarting the following apps to take effect:"
        ),
        onDismissRequest = {
            if (!isRestartingScope) {
                showScopeRestartDialog = false
                restartErrorText = null
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (restartErrorText == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pendingRestartPackages.forEach { pkg ->
                        Column {
                            Text(
                                text = scopePackageDisplayName(pkg, english),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            Text(
                                text = pkg,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            showScopeRestartDialog = false
                            restartErrorText = null
                        },
                        enabled = !isRestartingScope,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors()
                    ) {
                        Text(tr("取消", "Cancel"))
                    }
                    Button(
                        onClick = {
                            if (isRestartingScope) return@Button
                            isRestartingScope = true
                            val targets = pendingRestartPackages.toList()
                            coroutineScope.launch {
                                controller.updateFeatureUnlock(feature, true)
                                delay(150L)
                                val hasRoot = runCatching { controller.hasRoot() }.getOrDefault(false)
                                if (!hasRoot) {
                                    isRestartingScope = false
                                    restartErrorText = if (english) {
                                        "\"$featureTitle\" is enabled, but Root access is unavailable for automatic restart. Please restart the apps above manually."
                                    } else {
                                        "「$featureTitle」已开启，但未获取到 Root 权限无法自动重启，请手动重启上述应用或前往 LSPosed 重启作用域。"
                                    }
                                    return@launch
                                }
                                val ok = runCatching {
                                    controller.restartScopeWithRoot(targets)
                                }.getOrDefault(false)
                                controller.inspectRuntime()
                                isRestartingScope = false
                                if (ok) {
                                    showScopeRestartDialog = false
                                    restartErrorText = null
                                } else {
                                    restartErrorText = if (english) {
                                        "\"$featureTitle\" is enabled, but automatic restart failed. Please check Root access or restart the apps manually."
                                    } else {
                                        "「$featureTitle」已开启，但自动重启失败，请确认 Root 权限正常或手动重启上述应用。"
                                    }
                                }
                            }
                        },
                        enabled = !isRestartingScope,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColorsPrimary()
                    ) {
                        Text(
                            if (isRestartingScope) {
                                tr("重启中…", "Restarting…")
                            } else {
                                tr("重启", "Restart")
                            }
                        )
                    }
                }
            } else {
                Button(
                    onClick = {
                        showScopeRestartDialog = false
                        restartErrorText = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text(tr("我知道了", "Got it"))
                }
            }
        }
    }
    WindowDialog(
        show = showRebootHintDialog,
        title = tr("需要重启手机生效", "Reboot required"),
        summary = if (controller.systemScopeEnabled) {
            tr(
                "「$featureTitle」作用于系统框架，需要手动重启手机后才会生效。",
                "\"$featureTitle\" hooks System Framework and requires a manual device reboot to take effect."
            )
        } else {
            tr(
                "「$featureTitle」作用于系统框架，请先在 LSPosed 中确认已勾选「系统框架」，再手动重启手机生效。",
                "\"$featureTitle\" hooks System Framework. Make sure System Framework is enabled in LSPosed, then reboot your device manually."
            )
        },
        onDismissRequest = { showRebootHintDialog = false }
    ) {
        Button(
            onClick = { showRebootHintDialog = false },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColorsPrimary()
        ) {
            Text(tr("我知道了", "Got it"))
        }
    }
}

@Composable
private fun FeatureUnlockPage(
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    onBack: () -> Unit,
    onRestartClick: () -> Unit,
    onOpenAudioEnhance: () -> Unit
) {
    val canEdit = controller.service != null
    val english = LocalAppEnglish.current
    val scrollBehavior = MiuixScrollBehavior()
    val darkUi = LocalPerfDark.current
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        controller.refreshNativeFeatures()
        controller.inspectRuntime()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = tr("解锁限定功能", "Unlock exclusive features"),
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
                    SmallTitle(
                        text = tr("游戏工具箱", "Game Toolbox"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ExclusiveFeature.GAME_FEATURES.forEach { feature ->
                            ExclusiveFeatureSwitchItem(feature, controller, canEdit, english)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("视频工具箱", "Video Toolbox"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ExclusiveFeature.VIDEO_FEATURES.forEach { feature ->
                            ExclusiveFeatureSwitchItem(feature, controller, canEdit, english)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    val audioUnlockedCount = ExclusiveFeature.AUDIO_FEATURES.count { feature ->
                        controller.featureState(feature) == FeatureSupportState.UNLOCKABLE &&
                            controller.isFeatureUnlocked(feature)
                    }
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ArrowPreference(
                            title = tr("音效增强", "Sound enhancement"),
                            summary = if (audioUnlockedCount > 0) {
                                tr(
                                    "已解锁 $audioUnlockedCount 项 · 杜比全景声、沉浸声、头部追踪、环绕与人声",
                                    "$audioUnlockedCount unlocked · Dolby Atmos, Immersive, Head tracking, Surround & vocal"
                                )
                            } else {
                                tr(
                                    "杜比全景声、沉浸声、头部追踪、环绕与人声",
                                    "Dolby Atmos, Immersive sound, Head tracking, Surround & vocal"
                                )
                            },
                            onClick = onOpenAudioEnhance
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("其他", "Other"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ExclusiveFeature.OTHER_FEATURES.forEach { feature ->
                            ExclusiveFeatureSwitchItem(feature, controller, canEdit, english)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("重置", "Reset"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    val canReset = canEdit && controller.unlockedFeatures.isNotEmpty()
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ArrowPreference(
                            title = tr("恢复默认设置", "Reset to default settings"),
                            summary = tr(
                                "关闭所有手动解锁的限定功能开关",
                                "Turn off all manually unlocked exclusive features"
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
                    controller.resetFeatureUnlockSettings()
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
private fun AudioEnhanceUnlockPage(
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    onBack: () -> Unit,
    onRestartClick: () -> Unit
) {
    val canEdit = controller.service != null
    val english = LocalAppEnglish.current
    val scrollBehavior = MiuixScrollBehavior()
    val darkUi = LocalPerfDark.current
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        controller.refreshNativeFeatures()
        controller.inspectRuntime()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = tr("音效增强", "Sound enhancement"),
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
                    SmallTitle(
                        text = tr("音效选项", "Audio options"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ExclusiveFeature.AUDIO_FEATURES.forEach { feature ->
                            ExclusiveFeatureSwitchItem(feature, controller, canEdit, english)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("重置", "Reset"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    )
                    val canReset = canEdit && ExclusiveFeature.AUDIO_FEATURES.any {
                        controller.isFeatureUnlocked(it)
                    }
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        ArrowPreference(
                            title = tr("恢复默认设置", "Reset to default settings"),
                            summary = tr(
                                "关闭所有手动解锁的音效增强开关",
                                "Turn off all manually unlocked audio enhancement features"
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
                    controller.resetAudioFeatureUnlockSettings()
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
    onBack: () -> Unit,
    onRestartClick: () -> Unit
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

private data class OversizeVideoPrompt(
    val uri: Uri,
    val kind: BackgroundKind,
    val sizeBytes: Long
)

private sealed interface BackgroundConflictPrompt {
    val kind: BackgroundKind
    data class DisableSlideshowForVideo(override val kind: BackgroundKind) : BackgroundConflictPrompt
    data class DisableVideoForSlideshow(override val kind: BackgroundKind) : BackgroundConflictPrompt
}

private fun slideshowOrderLabel(order: SlideshowOrder, english: Boolean): String = when (order) {
    SlideshowOrder.SEQUENTIAL -> if (english) "Sequential" else "顺序播放"
    SlideshowOrder.RANDOM -> if (english) "Random" else "随机播放"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BackgroundSettingsPage(
    target: SidebarTarget,
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    onBack: () -> Unit,
    onRestartClick: () -> Unit,
    onPickImages: (BackgroundKind) -> Unit,
    onRecropImage: (BackgroundKind, GalleryItem) -> Unit,
    onPickVideo: (BackgroundKind) -> Unit,
    onRecropVideo: (BackgroundKind, VideoGalleryItem) -> Unit,
    onRequestConflictPrompt: (BackgroundConflictPrompt) -> Unit
) {
    val scope = rememberCoroutineScope()
    val english = LocalAppEnglish.current
    val haptic = LocalHapticFeedback.current
    val canEdit = controller.service != null && !controller.busy
    val isSyncedToOther = controller.isSyncedToOther(target)
    val controlsEnabled = canEdit && !isSyncedToOther
    val opacityEnabled = controller.service != null && !isSyncedToOther
    val scrollBehavior = MiuixScrollBehavior()
    val darkUi = LocalPerfDark.current
    val topBackdrop = rememberBarBackdrop(LocalBarBlurEnabled.current)
    val configuration = LocalConfiguration.current
    var previewLandscape by remember(target) {
        mutableStateOf(
            configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        )
    }
    var viewingItem by remember { mutableStateOf<GalleryItem?>(null) }
    var renderedViewingItem by remember { mutableStateOf<GalleryItem?>(null) }
    var viewingKind by remember { mutableStateOf(BackgroundKind.of(target, false)) }
    fun openImageViewer(kind: BackgroundKind, item: GalleryItem) {
        viewingKind = kind
        renderedViewingItem = item
        viewingItem = item
    }

    var viewingVideoItem by remember { mutableStateOf<VideoGalleryItem?>(null) }
    var renderedViewingVideoItem by remember { mutableStateOf<VideoGalleryItem?>(null) }
    var viewingVideoKind by remember { mutableStateOf(BackgroundKind.of(target, false)) }
    fun openVideoViewer(kind: BackgroundKind, item: VideoGalleryItem) {
        viewingVideoKind = kind
        renderedViewingVideoItem = item
        viewingVideoItem = item
    }

    var showResetDefaultDialog by remember { mutableStateOf(false) }
    var showClearImagesDialog by remember { mutableStateOf(false) }
    var showClearVideosDialog by remember { mutableStateOf(false) }
    var showDeleteSelectedImagesDialog by remember { mutableStateOf(false) }
    var showDeleteSelectedVideosDialog by remember { mutableStateOf(false) }
    var showSyncConfirmDialog by remember { mutableStateOf(false) }
    var pendingSyncEnable by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        while (true) {
            controller.refreshCapturedPreviews()
            delay(1000L)
        }
    }

    val activeKind = BackgroundKind.of(target, previewLandscape)
    var imageSelectMode by remember(activeKind) { mutableStateOf(false) }
    var selectedImageIds by remember(activeKind) { mutableStateOf<Set<String>>(emptySet()) }
    var videoSelectMode by remember(activeKind) { mutableStateOf(false) }
    var selectedVideoIds by remember(activeKind) { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(isSyncedToOther) {
        if (isSyncedToOther) {
            imageSelectMode = false
            selectedImageIds = emptySet()
            videoSelectMode = false
            selectedVideoIds = emptySet()
        }
    }

    val activeOpacity = controller.opacityFor(activeKind)
    val activeGallery = controller.galleryFor(activeKind)
    val activeGalleryItem = controller.activeGalleryItemFor(activeKind)
    val activeSlideshowEnabled = controller.slideshowEnabledFor(activeKind)
    val activeSlideshowOrder = controller.slideshowOrderFor(activeKind)
    val activeVideoGallery = controller.videoGalleryFor(activeKind)
    val activeVideoItem = controller.activeVideoItemFor(activeKind)
    val activeHasVideo = controller.hasVideoFor(activeKind)
    val activeVideoEnabled = controller.videoEnabledFor(activeKind)

    LaunchedEffect(activeGallery) {
        val valid = activeGallery.mapTo(HashSet()) { it.id }
        val filtered = selectedImageIds.intersect(valid)
        if (filtered != selectedImageIds) selectedImageIds = filtered
        if (activeGallery.isEmpty()) imageSelectMode = false
    }
    LaunchedEffect(activeVideoGallery) {
        val valid = activeVideoGallery.mapTo(HashSet()) { it.id }
        val filtered = selectedVideoIds.intersect(valid)
        if (filtered != selectedVideoIds) selectedVideoIds = filtered
        if (activeVideoGallery.isEmpty()) videoSelectMode = false
    }

    val destructiveBg = if (darkUi) Color(0xFF472426) else Color(0xFFFCE4E4)
    val destructiveFg = if (darkUi) Color(0xFFFF6B6B) else Color(0xFFD93025)
    val selectRedAccent = if (darkUi) Color(0xFFFF5C5C) else Color(0xFFD93025)
    val pageTitle = if (target == SidebarTarget.VIDEO) {
        tr("自定义视频侧边栏背景", "Video sidebar background")
    } else {
        tr("自定义游戏侧边栏背景", "Game sidebar background")
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = pageTitle,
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
                    BackgroundPreviewCard(
                        target = target,
                        controller = controller,
                        cardColors = cardColors,
                        landscape = previewLandscape,
                        onLandscapeChange = { previewLandscape = it }
                    )
                    Spacer(Modifier.height(12.dp))
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        SliderPreference(
                            value = activeOpacity,
                            onValueChange = { controller.updateBackgroundOpacity(activeKind, it) },
                            modifier = Modifier.fillMaxWidth(),
                            title = tr("不透明度", "Opacity"),
                            summary = "${(activeOpacity * 100).roundToInt()}%",
                            enabled = opacityEnabled,
                            valueRange = 0f..1f
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("自定义图片", "Custom images"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        val imageCountText = if (activeGallery.size >= ThemePrefs.MAX_GALLERY_IMAGES) {
                            tr(
                                "已达上限 ${activeGallery.size}/${ThemePrefs.MAX_GALLERY_IMAGES} 张",
                                "Limit reached (${activeGallery.size}/${ThemePrefs.MAX_GALLERY_IMAGES})"
                            )
                        } else if (activeGallery.isNotEmpty()) {
                            tr(
                                "已上传 ${activeGallery.size}/${ThemePrefs.MAX_GALLERY_IMAGES} 张",
                                "${activeGallery.size}/${ThemePrefs.MAX_GALLERY_IMAGES} uploaded"
                            )
                        } else {
                            tr(
                                "最多上传 ${ThemePrefs.MAX_GALLERY_IMAGES} 张",
                                "Up to ${ThemePrefs.MAX_GALLERY_IMAGES} images"
                            )
                        }
                        ArrowPreference(
                            title = tr("上传自定义图片", "Upload custom images"),
                            summary = imageCountText,
                            onClick = { onPickImages(activeKind) },
                            enabled = controlsEnabled && activeGallery.size < ThemePrefs.MAX_GALLERY_IMAGES
                        )
                        if (activeGallery.isNotEmpty()) {
                            val thumbWidth = if (previewLandscape) 108.dp else 68.dp
                            val thumbHeight = if (previewLandscape) 72.dp else 108.dp
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (isSyncedToOther) 0.42f else 1f),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(
                                    items = activeGallery,
                                    key = { _, item -> item.id }
                                ) { index, item ->
                                    val isChecked = item.id in selectedImageIds
                                    val isSelected = if (imageSelectMode) isChecked else item.id == activeGalleryItem?.id
                                    val borderColor = when {
                                        imageSelectMode && isChecked -> selectRedAccent
                                        !imageSelectMode && isSelected -> MiuixTheme.colorScheme.primary
                                        else -> MiuixTheme.colorScheme.outline.copy(alpha = 0.28f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(thumbWidth)
                                            .height(thumbHeight)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                                            .border(
                                                width = if (isSelected) 2.dp else 1.dp,
                                                color = borderColor,
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .combinedClickable(
                                                enabled = controlsEnabled,
                                                onClick = {
                                                    if (imageSelectMode) {
                                                        val next = if (isChecked) {
                                                            selectedImageIds - item.id
                                                        } else {
                                                            selectedImageIds + item.id
                                                        }
                                                        selectedImageIds = next
                                                        if (next.isEmpty()) imageSelectMode = false
                                                    } else {
                                                        controller.selectActiveGalleryImage(activeKind, item.id)
                                                    }
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    if (!imageSelectMode) {
                                                        imageSelectMode = true
                                                        selectedImageIds = setOf(item.id)
                                                    } else if (!isChecked) {
                                                        selectedImageIds = selectedImageIds + item.id
                                                    }
                                                }
                                            )
                                    ) {
                                        val thumbBitmap = item.preview
                                        if (thumbBitmap != null) {
                                            Image(
                                                bitmap = thumbBitmap.asImageBitmap(),
                                                contentDescription = tr(
                                                    "自定义背景图片 ${index + 1}",
                                                    "Custom background image ${index + 1}"
                                                ),
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                        if (imageSelectMode && isChecked) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(Color(0x33000000))
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(5.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    if (!imageSelectMode && isSelected) {
                                                        MiuixTheme.colorScheme.primary
                                                    } else {
                                                        Color(0x99000000)
                                                    }
                                                )
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "${index + 1}",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = Color.White
                                            )
                                        }
                                        if (imageSelectMode) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(5.dp)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isChecked) selectRedAccent else Color(0x66000000)
                                                    )
                                                    .border(
                                                        width = 1.5.dp,
                                                        color = if (isChecked) selectRedAccent else Color.White.copy(alpha = 0.85f),
                                                        shape = CircleShape
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isChecked) {
                                                    Text(
                                                        text = "✓",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (imageSelectMode) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            imageSelectMode = false
                                            selectedImageIds = emptySet()
                                        },
                                        enabled = controlsEnabled,
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors()
                                    ) {
                                        Text(tr("取消", "Cancel"))
                                    }
                                    Button(
                                        onClick = { showDeleteSelectedImagesDialog = true },
                                        enabled = controlsEnabled && selectedImageIds.isNotEmpty(),
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(
                                            color = destructiveBg,
                                            contentColor = destructiveFg
                                        )
                                    ) {
                                        Text(
                                            text = tr(
                                                "删除 (${selectedImageIds.size})",
                                                "Delete (${selectedImageIds.size})"
                                            ),
                                            color = destructiveFg
                                        )
                                    }
                                }
                            } else {
                                Button(
                                    onClick = {
                                        activeGalleryItem?.let { openImageViewer(activeKind, it) }
                                    },
                                    enabled = controlsEnabled && activeGalleryItem != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
                                    colors = ButtonDefaults.buttonColorsPrimary()
                                ) {
                                    Text(tr("编辑", "Edit"))
                                }
                            }
                        }
                        SwitchPreference(
                            checked = activeSlideshowEnabled,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (activeVideoEnabled) {
                                        onRequestConflictPrompt(
                                            BackgroundConflictPrompt.DisableVideoForSlideshow(activeKind)
                                        )
                                    } else {
                                        controller.setSlideshowEnabled(activeKind, true)
                                    }
                                } else {
                                    controller.setSlideshowEnabled(activeKind, false)
                                }
                            },
                            title = tr("启用相册轮播", "Enable album slideshow"),
                            summary = tr(
                                "开启后每次打开侧边栏会切换一张图片",
                                "Switches to another image each time the sidebar opens"
                            ),
                            enabled = controlsEnabled
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        CompositionLocalProvider(LocalPopupBackdrop provides topBackdrop) {
                            AppDropdownPreference(
                                title = tr("播放顺序", "Playback order"),
                                summary = slideshowOrderLabel(activeSlideshowOrder, english),
                                items = SlideshowOrder.entries.map { slideshowOrderLabel(it, english) },
                                selectedIndex = SlideshowOrder.entries.indexOf(activeSlideshowOrder),
                                onSelectedIndexChange = { idx ->
                                    controller.setSlideshowOrder(activeKind, SlideshowOrder.entries[idx])
                                },
                                enabled = controlsEnabled
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    DestructiveClearCard(
                        cardColors = cardColors,
                        title = tr("清空已上传的图片", "Clear uploaded images"),
                        summary = if (activeGallery.isNotEmpty()) {
                            tr(
                                "清除当前方向已上传的 ${activeGallery.size} 张图片",
                                "Remove all ${activeGallery.size} uploaded images for this orientation"
                            )
                        } else {
                            tr("当前暂无已上传图片", "No uploaded images")
                        },
                        enabled = controlsEnabled && activeGallery.isNotEmpty(),
                        darkUi = darkUi,
                        onClick = { showClearImagesDialog = true }
                    )

                    Spacer(Modifier.height(12.dp))
                    SmallTitle(
                        text = tr("自定义视频", "Custom video"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        val videoCountText = if (activeVideoGallery.size >= ThemePrefs.MAX_GALLERY_VIDEOS) {
                            tr(
                                "已达上限 ${activeVideoGallery.size}/${ThemePrefs.MAX_GALLERY_VIDEOS} 个",
                                "Limit reached (${activeVideoGallery.size}/${ThemePrefs.MAX_GALLERY_VIDEOS})"
                            )
                        } else if (activeVideoGallery.isNotEmpty()) {
                            tr(
                                "已上传 ${activeVideoGallery.size}/${ThemePrefs.MAX_GALLERY_VIDEOS} 个",
                                "${activeVideoGallery.size}/${ThemePrefs.MAX_GALLERY_VIDEOS} uploaded"
                            )
                        } else {
                            tr(
                                "最多上传 ${ThemePrefs.MAX_GALLERY_VIDEOS} 个",
                                "Up to ${ThemePrefs.MAX_GALLERY_VIDEOS} videos"
                            )
                        }
                        ArrowPreference(
                            title = tr("上传自定义视频", "Upload custom video"),
                            summary = videoCountText,
                            onClick = { onPickVideo(activeKind) },
                            enabled = controlsEnabled && activeVideoGallery.size < ThemePrefs.MAX_GALLERY_VIDEOS
                        )
                        if (activeVideoGallery.isNotEmpty()) {
                            val thumbWidth = if (previewLandscape) 108.dp else 68.dp
                            val thumbHeight = if (previewLandscape) 72.dp else 108.dp
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (isSyncedToOther) 0.42f else 1f),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(
                                    items = activeVideoGallery,
                                    key = { _, item -> item.id }
                                ) { index, item ->
                                    val isChecked = item.id in selectedVideoIds
                                    val isSelected = if (videoSelectMode) isChecked else item.id == activeVideoItem?.id
                                    val borderColor = when {
                                        videoSelectMode && isChecked -> selectRedAccent
                                        !videoSelectMode && isSelected -> MiuixTheme.colorScheme.primary
                                        else -> MiuixTheme.colorScheme.outline.copy(alpha = 0.28f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(thumbWidth)
                                            .height(thumbHeight)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                                            .border(
                                                width = if (isSelected) 2.dp else 1.dp,
                                                color = borderColor,
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .combinedClickable(
                                                enabled = controlsEnabled,
                                                onClick = {
                                                    if (videoSelectMode) {
                                                        val next = if (isChecked) {
                                                            selectedVideoIds - item.id
                                                        } else {
                                                            selectedVideoIds + item.id
                                                        }
                                                        selectedVideoIds = next
                                                        if (next.isEmpty()) videoSelectMode = false
                                                    } else {
                                                        scope.launch {
                                                            controller.selectActiveVideo(activeKind, item.id)
                                                        }
                                                    }
                                                },
                                                onLongClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    if (!videoSelectMode) {
                                                        videoSelectMode = true
                                                        selectedVideoIds = setOf(item.id)
                                                    } else if (!isChecked) {
                                                        selectedVideoIds = selectedVideoIds + item.id
                                                    }
                                                }
                                            )
                                    ) {
                                        val posterBmp = item.poster
                                        if (posterBmp != null) {
                                            Image(
                                                bitmap = posterBmp.asImageBitmap(),
                                                contentDescription = tr(
                                                    "自定义背景视频 ${index + 1}",
                                                    "Custom background video ${index + 1}"
                                                ),
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                        if (videoSelectMode && isChecked) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(Color(0x33000000))
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(5.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    if (!videoSelectMode && isSelected) {
                                                        MiuixTheme.colorScheme.primary
                                                    } else {
                                                        Color(0x99000000)
                                                    }
                                                )
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "${index + 1}",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = Color.White
                                            )
                                        }
                                        if (videoSelectMode) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(5.dp)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isChecked) selectRedAccent else Color(0x66000000)
                                                    )
                                                    .border(
                                                        width = 1.5.dp,
                                                        color = if (isChecked) selectRedAccent else Color.White.copy(alpha = 0.85f),
                                                        shape = CircleShape
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isChecked) {
                                                    Text(
                                                        text = "✓",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(5.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(Color(0x99000000))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = tr("视频", "VID"),
                                                fontSize = 9.sp,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                            if (videoSelectMode) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            videoSelectMode = false
                                            selectedVideoIds = emptySet()
                                        },
                                        enabled = controlsEnabled,
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors()
                                    ) {
                                        Text(tr("取消", "Cancel"))
                                    }
                                    Button(
                                        onClick = { showDeleteSelectedVideosDialog = true },
                                        enabled = controlsEnabled && selectedVideoIds.isNotEmpty(),
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(
                                            color = destructiveBg,
                                            contentColor = destructiveFg
                                        )
                                    ) {
                                        Text(
                                            text = tr(
                                                "删除 (${selectedVideoIds.size})",
                                                "Delete (${selectedVideoIds.size})"
                                            ),
                                            color = destructiveFg
                                        )
                                    }
                                }
                            } else {
                                Button(
                                    onClick = {
                                        activeVideoItem?.let { openVideoViewer(activeKind, it) }
                                    },
                                    enabled = controlsEnabled && activeVideoItem != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 10.dp),
                                    colors = ButtonDefaults.buttonColorsPrimary()
                                ) {
                                    Text(tr("编辑", "Edit"))
                                }
                            }
                        }
                        SwitchPreference(
                            checked = activeVideoEnabled,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (activeSlideshowEnabled) {
                                        onRequestConflictPrompt(
                                            BackgroundConflictPrompt.DisableSlideshowForVideo(activeKind)
                                        )
                                    } else {
                                        controller.setVideoEnabled(activeKind, true)
                                    }
                                } else {
                                    controller.setVideoEnabled(activeKind, false)
                                }
                            },
                            title = tr("启用视频背景", "Enable video background"),
                            summary = if (activeHasVideo) {
                                tr(
                                    "开启后侧边栏将循环播放当前选中的视频背景",
                                    "Loop the selected video behind the sidebar"
                                )
                            } else {
                                tr(
                                    "请先上传自定义视频",
                                    "Upload a custom video first"
                                )
                            },
                            enabled = controlsEnabled && activeHasVideo
                        )
                        SwitchPreference(
                            checked = controller.videoResumePosition,
                            onCheckedChange = { controller.updateVideoResumePosition(it) },
                            title = tr("记忆上次播放位置", "Remember playback position"),
                            summary = tr(
                                "下次打开侧边栏时从上次关闭时的进度继续播放",
                                "Resume video playback from where you last closed the sidebar"
                            ),
                            enabled = controlsEnabled && activeHasVideo && activeVideoEnabled
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    DestructiveClearCard(
                        cardColors = cardColors,
                        title = tr("清空已上传的视频", "Clear uploaded videos"),
                        summary = if (activeVideoGallery.isNotEmpty()) {
                            tr(
                                "清除当前方向已上传的 ${activeVideoGallery.size} 个视频",
                                "Remove all ${activeVideoGallery.size} uploaded videos for this orientation"
                            )
                        } else {
                            tr("当前暂无已上传视频", "No uploaded videos")
                        },
                        enabled = controlsEnabled && activeVideoGallery.isNotEmpty(),
                        darkUi = darkUi,
                        onClick = { showClearVideosDialog = true }
                    )

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { showResetDefaultDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = controlsEnabled,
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

                    Spacer(Modifier.height(14.dp))
                    SmallTitle(
                        text = tr("同步", "Sync"),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                    )
                    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
                        val syncTitle = if (target == SidebarTarget.GAME) {
                            tr("同步视频侧边栏设置", "Sync Video Sidebar settings")
                        } else {
                            tr("同步游戏侧边栏设置", "Sync Game Sidebar settings")
                        }
                        val syncSummary = if (target == SidebarTarget.GAME) {
                            tr(
                                "开启后使用视频侧边栏的背景设置",
                                "Use Video Sidebar background settings"
                            )
                        } else {
                            tr(
                                "开启后使用游戏侧边栏的背景设置",
                                "Use Game Sidebar background settings"
                            )
                        }
                        SwitchPreference(
                            checked = isSyncedToOther,
                            onCheckedChange = { wantEnable ->
                                pendingSyncEnable = wantEnable
                                showSyncConfirmDialog = true
                            },
                            title = syncTitle,
                            summary = syncSummary,
                            enabled = canEdit
                        )
                    }
                    Text(
                        text = tr(
                            "左右滑动上方预览卡片可切换竖屏与横屏设置；图片与视频均支持最多保存 20 个，恢复默认仅恢复默认背景不会删除已上传媒体。",
                            "Swipe the preview card to switch portrait and landscape settings. Up to 20 images and 20 videos can be saved; restoring default keeps uploaded media."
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

    val dialogItem = renderedViewingItem
    val fullPreviewBitmap = remember(dialogItem?.id, controller.backgroundRevision) {
        val file = dialogItem?.cropFile
        if (file != null && file.isFile) {
            runCatching {
                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
                var sample = 1
                while (opts.outWidth / sample > 1200 || opts.outHeight / sample > 1200) sample *= 2
                android.graphics.BitmapFactory.decodeFile(
                    file.absolutePath,
                    android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }.getOrNull() ?: dialogItem.preview
        } else {
            dialogItem?.preview
        }
    }
    WindowDialog(
        show = viewingItem != null && dialogItem != null,
        title = tr("图片预览", "Image preview"),
        onDismissRequest = { viewingItem = null }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (fullPreviewBitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 360.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF141518)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = fullPreviewBitmap.asImageBitmap(),
                        contentDescription = tr("已上传图片大图预览", "Uploaded image full preview"),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        contentScale = ContentScale.Fit
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val deleteBg = if (darkUi) Color(0xFF472426) else Color(0xFFFCE4E4)
                val deleteFg = if (darkUi) Color(0xFFFF6B6B) else Color(0xFFD93025)
                Button(
                    onClick = {
                        val target = viewingItem
                        viewingItem = null
                        if (target != null) {
                            scope.launch { controller.deleteGalleryImage(viewingKind, target.id) }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        color = deleteBg,
                        contentColor = deleteFg
                    )
                ) {
                    Text(
                        text = tr("删除", "Delete"),
                        color = deleteFg
                    )
                }
                Button(
                    onClick = {
                        val target = viewingItem
                        viewingItem = null
                        if (target != null) {
                            onRecropImage(viewingKind, target)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text(tr("重新裁剪", "Re-crop"))
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { viewingItem = null },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("关闭", "Close"))
            }
        }
    }

    val dialogVideoItem = renderedViewingVideoItem
    WindowDialog(
        show = viewingVideoItem != null && dialogVideoItem != null,
        title = tr("视频预览", "Video preview"),
        onDismissRequest = { viewingVideoItem = null }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (dialogVideoItem != null && dialogVideoItem.videoFile.isFile) {
                val aspect = controller.capturedAspectFor(viewingVideoKind)
                    ?: viewingVideoKind.fallbackAspectRatio
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 340.dp)
                        .aspectRatio(aspect.coerceIn(0.45f, 2.2f))
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF141518)),
                    contentAlignment = Alignment.Center
                ) {
                    LoopingVideoPreview(
                        videoFile = dialogVideoItem.videoFile,
                        poster = dialogVideoItem.poster,
                        opacity = 1f,
                        cropRect = dialogVideoItem.cropRect,
                        revision = controller.backgroundRevision,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val deleteBg = if (darkUi) Color(0xFF472426) else Color(0xFFFCE4E4)
                val deleteFg = if (darkUi) Color(0xFFFF6B6B) else Color(0xFFD93025)
                Button(
                    onClick = {
                        val target = viewingVideoItem
                        viewingVideoItem = null
                        if (target != null) {
                            scope.launch { controller.deleteVideoGalleryItem(viewingVideoKind, target.id) }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        color = deleteBg,
                        contentColor = deleteFg
                    )
                ) {
                    Text(
                        text = tr("删除", "Delete"),
                        color = deleteFg
                    )
                }
                Button(
                    onClick = {
                        val target = viewingVideoItem
                        viewingVideoItem = null
                        if (target != null) {
                            onRecropVideo(viewingVideoKind, target)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary()
                ) {
                    Text(tr("重新裁剪", "Re-crop"))
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { viewingVideoItem = null },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("关闭", "Close"))
            }
        }
    }

    WindowDialog(
        show = showResetDefaultDialog,
        title = tr("恢复默认背景？", "Restore default background?"),
        summary = tr(
            "将恢复${activeKind.label(false)}默认背景与默认不透明度，不会清空已上传的图片和视频。",
            "Restores the default ${activeKind.label(true).lowercase()} background and opacity without deleting uploaded images or videos."
        ),
        onDismissRequest = { showResetDefaultDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showResetDefaultDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    showResetDefaultDialog = false
                    scope.launch { controller.resetBackground(activeKind) }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()
            ) {
                Text(tr("恢复默认", "Reset"))
            }
        }
    }

    WindowDialog(
        show = showClearImagesDialog,
        title = tr("清空已上传的图片？", "Clear uploaded images?"),
        summary = tr(
            "将永久删除${activeKind.label(false)}方向已上传的全部 ${activeGallery.size} 张图片，此操作不可撤销。",
            "Permanently delete all ${activeGallery.size} uploaded ${activeKind.label(true).lowercase()} images? This cannot be undone."
        ),
        onDismissRequest = { showClearImagesDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showClearImagesDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    showClearImagesDialog = false
                    scope.launch { controller.clearUploadedImages(activeKind) }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    color = destructiveBg,
                    contentColor = destructiveFg
                )
            ) {
                Text(
                    text = tr("清空", "Clear"),
                    color = destructiveFg
                )
            }
        }
    }

    WindowDialog(
        show = showClearVideosDialog,
        title = tr("清空已上传的视频？", "Clear uploaded videos?"),
        summary = tr(
            "将永久删除${activeKind.label(false)}方向已上传的全部 ${activeVideoGallery.size} 个视频，此操作不可撤销。",
            "Permanently delete all ${activeVideoGallery.size} uploaded ${activeKind.label(true).lowercase()} videos? This cannot be undone."
        ),
        onDismissRequest = { showClearVideosDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showClearVideosDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    showClearVideosDialog = false
                    scope.launch { controller.clearUploadedVideos(activeKind) }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    color = destructiveBg,
                    contentColor = destructiveFg
                )
            ) {
                Text(
                    text = tr("清空", "Clear"),
                    color = destructiveFg
                )
            }
        }
    }

    WindowDialog(
        show = showDeleteSelectedImagesDialog,
        title = tr("删除已选中的内容？", "Delete selected items?"),
        summary = tr(
            "确定删除已选中的 ${selectedImageIds.size} 张图片吗？此操作不可撤销。",
            "Delete the ${selectedImageIds.size} selected images? This cannot be undone."
        ),
        onDismissRequest = { showDeleteSelectedImagesDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showDeleteSelectedImagesDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    val toDelete = selectedImageIds
                    showDeleteSelectedImagesDialog = false
                    imageSelectMode = false
                    selectedImageIds = emptySet()
                    if (toDelete.isNotEmpty()) {
                        scope.launch { controller.deleteGalleryImages(activeKind, toDelete) }
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    color = destructiveBg,
                    contentColor = destructiveFg
                )
            ) {
                Text(
                    text = tr("删除", "Delete"),
                    color = destructiveFg
                )
            }
        }
    }

    WindowDialog(
        show = showDeleteSelectedVideosDialog,
        title = tr("删除已选中的内容？", "Delete selected items?"),
        summary = tr(
            "确定删除已选中的 ${selectedVideoIds.size} 个视频吗？此操作不可撤销。",
            "Delete the ${selectedVideoIds.size} selected videos? This cannot be undone."
        ),
        onDismissRequest = { showDeleteSelectedVideosDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showDeleteSelectedVideosDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    val toDelete = selectedVideoIds
                    showDeleteSelectedVideosDialog = false
                    videoSelectMode = false
                    selectedVideoIds = emptySet()
                    if (toDelete.isNotEmpty()) {
                        scope.launch { controller.deleteVideoGalleryItems(activeKind, toDelete) }
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    color = destructiveBg,
                    contentColor = destructiveFg
                )
            ) {
                Text(
                    text = tr("删除", "Delete"),
                    color = destructiveFg
                )
            }
        }
    }

    val otherSidebarName = if (target == SidebarTarget.GAME) {
        tr("视频侧边栏", "Video Sidebar")
    } else {
        tr("游戏侧边栏", "Game Sidebar")
    }
    val selfSidebarName = if (target == SidebarTarget.GAME) {
        tr("游戏侧边栏", "Game Sidebar")
    } else {
        tr("视频侧边栏", "Video Sidebar")
    }
    val otherWasSyncing = controller.isSyncedToOther(target.other())
    WindowDialog(
        show = showSyncConfirmDialog,
        title = if (pendingSyncEnable) {
            if (target == SidebarTarget.GAME) {
                tr("同步视频侧边栏设置", "Sync Video Sidebar settings")
            } else {
                tr("同步游戏侧边栏设置", "Sync Game Sidebar settings")
            }
        } else {
            tr("关闭同步设置", "Disable sync settings")
        },
        summary = if (pendingSyncEnable) {
            if (otherWasSyncing) {
                tr(
                    "开启后将自动关闭另一侧的同步开关，并改为同步${otherSidebarName}的背景设置。确定开启吗？",
                    "This will disable sync on the other sidebar and use $otherSidebarName settings instead. Continue?"
                )
            } else {
                tr(
                    "开启后将使用${otherSidebarName}的背景设置，效果预览底图也会同步切换。确定开启吗？",
                    "Use $otherSidebarName background settings and preview backdrop. Continue?"
                )
            }
        } else {
            tr(
                "关闭后将恢复${selfSidebarName}的独立自定义背景设置。确定关闭吗？",
                "Restore independent custom background settings for $selfSidebarName. Continue?"
            )
        },
        onDismissRequest = { showSyncConfirmDialog = false }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showSyncConfirmDialog = false },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("取消", "Cancel"))
            }
            Button(
                onClick = {
                    val enable = pendingSyncEnable
                    showSyncConfirmDialog = false
                    controller.setSyncToOther(target, enable)
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()
            ) {
                Text(
                    if (pendingSyncEnable) tr("确定开启", "Enable") else tr("确定关闭", "Disable")
                )
            }
        }
    }
}

@Composable
private fun DestructiveClearCard(
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    title: String,
    summary: String,
    enabled: Boolean,
    darkUi: Boolean,
    onClick: () -> Unit
) {
    val activeRed = if (darkUi) Color(0xFFFF5C5C) else Color(0xFFD93025)
    val contentColor = if (enabled) activeRed else MiuixTheme.colorScheme.disabledOnSecondaryVariant
    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = MiuixIcons.Delete,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = contentColor
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    fontSize = 13.sp,
                    color = if (enabled) {
                        activeRed.copy(alpha = 0.72f)
                    } else {
                        MiuixTheme.colorScheme.disabledOnSecondaryVariant
                    }
                )
            }
        }
    }
}

private fun computePreviewFrameSize(
    controller: AppController,
    target: SidebarTarget,
    landscape: Boolean
): Pair<Dp, Dp> {
    val uiKind = BackgroundKind.of(target, landscape)
    val bgKind = controller.effectiveBackgroundKind(uiKind)
    val useDefault = controller.useDefaultFor(bgKind)
    val videoFile = controller.videoFileFor(bgKind)
    val isVideo = !useDefault &&
        controller.videoEnabledFor(bgKind) &&
        controller.hasVideoFor(bgKind) &&
        videoFile != null &&
        videoFile.isFile
    val hasCustomImage = !useDefault &&
        !isVideo &&
        controller.galleryFor(bgKind).isNotEmpty() &&
        controller.activeGalleryItemFor(bgKind)?.preview != null
    val hasAnyCustom = isVideo || hasCustomImage
    val cap = controller.capturedFor(uiKind)
    val captured = cap.captured
    val defaultCaptured = cap.defaultCaptured
    val actualWidth = cap.widthDp
    val actualHeight = cap.heightDp
    val visualCapture = (if (hasAnyCustom) null else defaultCaptured) ?: captured
    val frameAspect = visualCapture?.let {
        it.width.toFloat() / it.height
    } ?: if (actualWidth != null && actualHeight != null && actualHeight > 0f) {
        actualWidth / actualHeight
    } else {
        uiKind.fallbackAspectRatio
    }
    val frameWidth = if (actualWidth != null) minOf(actualWidth, 300f).dp else 300.dp
    val frameHeight = frameWidth / frameAspect
    return frameWidth to frameHeight
}

@Composable
private fun BackgroundPreviewCard(
    target: SidebarTarget,
    controller: AppController,
    cardColors: top.yukonga.miuix.kmp.basic.CardColors,
    landscape: Boolean,
    onLandscapeChange: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val previewPagerState = rememberPagerState(
        initialPage = if (landscape) 1 else 0,
        pageCount = { 2 }
    )
    LaunchedEffect(previewPagerState.targetPage) {
        val pageLandscape = previewPagerState.targetPage == 1
        if (pageLandscape != landscape) {
            onLandscapeChange(pageLandscape)
        }
    }
    LaunchedEffect(landscape) {
        val targetPage = if (landscape) 1 else 0
        if (previewPagerState.targetPage != targetPage && !previewPagerState.isScrollInProgress) {
            previewPagerState.animateScrollToPage(targetPage)
        }
    }

    val (portraitFrameWidth, portraitFrameHeight) = computePreviewFrameSize(controller, target, landscape = false)
    val (landscapeFrameWidth, landscapeFrameHeight) = computePreviewFrameSize(controller, target, landscape = true)
    val captionReserveHeight = 26.dp
    val pageProgress = (previewPagerState.currentPage + previewPagerState.currentPageOffsetFraction)
        .coerceIn(0f, 1f)
    val animatedPagerHeight = androidx.compose.ui.unit.lerp(
        portraitFrameHeight + captionReserveHeight,
        landscapeFrameHeight + captionReserveHeight,
        pageProgress
    )
    val isSynced = controller.isSyncedToOther(target)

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
                selectedTabIndex = previewPagerState.targetPage,
                onTabSelected = { index ->
                    scope.launch { previewPagerState.animateScrollToPage(index) }
                },
                colors = TabRowDefaults.tabRowColors(
                    backgroundColor = Color(0xFF2C2C2F),
                    contentColor = Color(0xFFBFBFC6),
                    selectedBackgroundColor = Color(0xFF48484C),
                    selectedContentColor = Color.White
                )
            )
            Spacer(Modifier.height(8.dp))
            HorizontalPager(
                state = previewPagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(animatedPagerHeight),
                verticalAlignment = Alignment.Top
            ) { page ->
                val targetLandscape = page == 1
                val uiKind = BackgroundKind.of(target, targetLandscape)
                val bgKind = controller.effectiveBackgroundKind(uiKind)
                val useDefault = controller.useDefaultFor(bgKind)
                val targetOpacity = controller.opacityFor(bgKind)
                val targetGallery = controller.galleryFor(bgKind)
                val activeGalleryItem = controller.activeGalleryItemFor(bgKind)
                val targetSlideshowEnabled = controller.slideshowEnabledFor(bgKind)
                val targetSlideshowOrder = controller.slideshowOrderFor(bgKind)
                val videoFile = controller.videoFileFor(bgKind)
                val videoPoster = controller.videoPosterFor(bgKind)
                val videoCrop = controller.videoCropFor(bgKind)
                val isVideo = !useDefault &&
                    controller.videoEnabledFor(bgKind) &&
                    controller.hasVideoFor(bgKind) &&
                    videoFile != null &&
                    videoFile.isFile
                val activeImagePreview = activeGalleryItem?.preview
                val hasCustomImage = !useDefault && !isVideo && targetGallery.isNotEmpty() && activeImagePreview != null
                val hasAnyCustom = isVideo || hasCustomImage
                val cap = controller.capturedFor(uiKind)
                val captured = cap.captured
                val defaultCaptured = cap.defaultCaptured
                val actualWidth = cap.widthDp
                val actualHeight = cap.heightDp
                val fullDefault = if (hasAnyCustom) null else defaultCaptured
                val visualCapture = fullDefault ?: captured
                val frameWidth = if (targetLandscape) landscapeFrameWidth else portraitFrameWidth
                val frameHeight = if (targetLandscape) landscapeFrameHeight else portraitFrameHeight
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
                        if (isVideo && videoFile != null) {
                            LoopingVideoPreview(
                                videoFile = videoFile,
                                poster = videoPoster,
                                opacity = targetOpacity,
                                cropRect = videoCrop,
                                revision = controller.backgroundRevision,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (hasCustomImage) {
                            Image(
                                bitmap = activeImagePreview.asImageBitmap(),
                                contentDescription = tr("自定义背景效果预览", "Custom background preview"),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(targetOpacity),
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
                            val boxNameZh = if (target == SidebarTarget.VIDEO) "视频工具箱" else "游戏工具箱"
                            val boxNameEn = if (target == SidebarTarget.VIDEO) "Video Toolbox" else "Game Toolbox"
                            Text(
                                text = tr(
                                    "尚未抓取真实界面\n打开一次${boxNameZh}后自动生成",
                                    "No real UI captured yet\nIt will be generated after opening the $boxNameEn once"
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
                    val syncTag = if (isSynced) {
                        if (target == SidebarTarget.GAME) {
                            tr("同步视频侧边栏 · ", "Synced from Video · ")
                        } else {
                            tr("同步游戏侧边栏 · ", "Synced from Game · ")
                        }
                    } else {
                        ""
                    }
                    val backgroundText = when {
                        isVideo -> tr("自定义视频背景", "Custom video background")
                        hasCustomImage && targetSlideshowEnabled -> {
                            val orderShort = if (targetSlideshowOrder == SlideshowOrder.RANDOM) {
                                tr("随机", "Random")
                            } else {
                                tr("顺序", "Sequential")
                            }
                            tr(
                                "相册轮播（${targetGallery.size}张·$orderShort）",
                                "Slideshow (${targetGallery.size} · $orderShort)"
                            )
                        }
                        hasCustomImage -> tr(
                            "自定义图片（${targetGallery.size}张）",
                            "Custom image (${targetGallery.size})"
                        )
                        defaultCaptured != null -> tr("真实默认背景", "Real default background")
                        else -> tr("默认背景", "Default background")
                    }
                    Text(
                        text = "$syncTag$sizeText · " +
                            "$backgroundText · " +
                            tr(
                                "不透明度 ${(targetOpacity * 100).roundToInt()}%",
                                "Opacity ${(targetOpacity * 100).roundToInt()}%"
                            ),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
    updateManager: UpdateManager,
    onOpenLicenses: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val copyrightYear = remember { java.time.Year.now().value }
    val updateState = updateManager.uiState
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
            tr("发现新版本 v${state.release.version}", "New version v${state.release.version} available")
    }
    val availableUpdate = updateState as? UpdateUiState.Available
    val isReadyToInstall = (updateManager.dialogState as? UpdateDialogState.ReadyToInstall)
        ?.apkFile?.isFile == true
    val requestUpdateCheck: () -> Unit = {
        updateManager.checkFromAboutPage()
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
                        onClick = { updateManager.openAvailableDialog() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColorsPrimary()
                    ) {
                        Text(
                            if (isReadyToInstall) {
                                tr("立即安装 v${availableUpdate.release.version}", "Install v${availableUpdate.release.version}")
                            } else {
                                tr("立即更新 v${availableUpdate.release.version}", "Update to v${availableUpdate.release.version}")
                            }
                        )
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
