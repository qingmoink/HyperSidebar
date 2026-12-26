package com.qingmoink.hypersidebar.ui

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.qingmoink.hypersidebar.ThemePrefs
import com.qingmoink.hypersidebar.VideoCropRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

class CropActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val themeMode = AppThemePrefs.load(this)
        val language = AppLanguagePrefs.load(this)
        val english = resolveEnglish(this, language)
        val dark = when (themeMode) {
            AppThemeMode.Dark -> true
            AppThemeMode.Light -> false
            AppThemeMode.System -> {
                resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            }
        }
        enableEdgeToEdge(
            statusBarStyle = if (dark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            },
            navigationBarStyle = if (dark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT
                )
            }
        )
        val kind = runCatching {
            BackgroundKind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: BackgroundKind.PORTRAIT.name)
        }.getOrDefault(BackgroundKind.PORTRAIT)
        val aspectRatio = intent.getFloatExtra(EXTRA_ASPECT, kind.fallbackAspectRatio).let {
            if (it.isFinite() && it > 0f) it else kind.fallbackAspectRatio
        }
        val realSizeLabel = intent.getStringExtra(EXTRA_REAL_SIZE)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        val isVideo = intent.getBooleanExtra(
            EXTRA_IS_VIDEO,
            contentResolver.getType(uri)?.startsWith("video/") == true
        )
        val replaceId = intent.getStringExtra(EXTRA_REPLACE_ID)
        val sourceMediaId = intent.getLongExtra(EXTRA_SOURCE_MEDIA_ID, -1L)
        val sourceHash = intent.getStringExtra(EXTRA_SOURCE_HASH)
        val sourceSizeBytes = intent.getLongExtra(EXTRA_SOURCE_SIZE, -1L)
        val trimFirst = intent.getBooleanExtra(EXTRA_TRIM_FIRST, false)
        setContent {
            CompositionLocalProvider(LocalAppEnglish provides english) {
                PerfMiuixTheme(themeMode) {
                    var inTrimPhase by remember { mutableStateOf(isVideo && trimFirst) }
                    var preTrimmedVideoFile by remember { mutableStateOf<File?>(null) }

                    if (inTrimPhase) {
                        VideoTrimScreen(
                            uri = uri,
                            kind = kind,
                            onCancel = { finish() },
                            onReselect = {
                                setResult(RESULT_RESELECT)
                                finish()
                            },
                            onTrimmed = { trimmedFile ->
                                preTrimmedVideoFile = trimmedFile
                                inTrimPhase = false
                            }
                        )
                    } else {
                        CropScreen(
                            uri = preTrimmedVideoFile?.let { Uri.fromFile(it) } ?: uri,
                            kind = kind,
                            aspectRatio = aspectRatio,
                            realSizeLabel = realSizeLabel,
                            isVideo = isVideo,
                            saveSource = !isVideo && replaceId == null,
                            preTrimmedVideoFile = preTrimmedVideoFile,
                            onOversizeFallbackToTrim = {
                                inTrimPhase = true
                            },
                            onDoneImage = { path, sourcePath ->
                                setResult(
                                    Activity.RESULT_OK,
                                    Intent()
                                        .putExtra(EXTRA_IS_VIDEO, false)
                                        .putExtra(EXTRA_PATH, path)
                                        .putExtra(EXTRA_SOURCE_PATH, sourcePath)
                                        .putExtra(EXTRA_REPLACE_ID, replaceId)
                                        .putExtra(EXTRA_SOURCE_MEDIA_ID, sourceMediaId)
                                        .putExtra(EXTRA_SOURCE_HASH, sourceHash)
                                        .putExtra(EXTRA_SOURCE_SIZE, sourceSizeBytes)
                                )
                                finish()
                            },
                            onDoneVideo = { posterPath, videoPath, cropRect ->
                                setResult(
                                    Activity.RESULT_OK,
                                    Intent()
                                        .putExtra(EXTRA_IS_VIDEO, true)
                                        .putExtra(EXTRA_PATH, posterPath)
                                        .putExtra(EXTRA_VIDEO_PATH, videoPath)
                                        .putExtra(EXTRA_VIDEO_CROP, cropRect.encode())
                                        .putExtra(EXTRA_REPLACE_ID, replaceId)
                                )
                                finish()
                            }
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_KIND = "crop_kind"
        const val EXTRA_ASPECT = "crop_aspect"
        const val EXTRA_REAL_SIZE = "crop_real_size"
        const val EXTRA_IS_VIDEO = "crop_is_video"
        const val EXTRA_TRIM_FIRST = "crop_trim_first"
        const val EXTRA_PATH = "crop_path"
        const val EXTRA_SOURCE_PATH = "crop_source_path"
        const val EXTRA_REPLACE_ID = "crop_replace_id"
        const val EXTRA_SOURCE_MEDIA_ID = "crop_source_media_id"
        const val EXTRA_SOURCE_HASH = "crop_source_hash"
        const val EXTRA_SOURCE_SIZE = "crop_source_size"
        const val EXTRA_VIDEO_PATH = "crop_video_path"
        const val EXTRA_VIDEO_CROP = "crop_video_crop"
        const val RESULT_RESELECT = Activity.RESULT_FIRST_USER + 1
    }
}

private class VideoOversizeException : Exception()

private enum class TrimDragHandle {
    NONE,
    START,
    END,
    WINDOW
}

@Composable
private fun VideoTrimScreen(
    uri: Uri,
    kind: BackgroundKind,
    onCancel: () -> Unit,
    onReselect: () -> Unit,
    onTrimmed: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<VideoTrimInfo?>(null) }
    var filmstrip by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(0L) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var isDragging by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var trimming by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val playerHolder = remember(uri) {
        object {
            var player: MediaPlayer? = null
            var surface: Surface? = null
            var prepared: Boolean = false
            var released: Boolean = false
            var lastSeekWallMs: Long = 0L

            fun seekToMs(ms: Long, force: Boolean = false) {
                val mp = player ?: return
                if (!prepared || released) return
                val now = android.os.SystemClock.uptimeMillis()
                if (!force && now - lastSeekWallMs < 60L) return
                lastSeekWallMs = now
                runCatching {
                    mp.seekTo(ms.coerceAtLeast(0L), MediaPlayer.SEEK_CLOSEST)
                }.onFailure {
                    runCatching { mp.seekTo(ms.coerceAtLeast(0L).toInt()) }
                }
            }

            fun release() {
                if (released) return
                released = true
                prepared = false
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

    DisposableEffect(uri) {
        onDispose {
            playerHolder.release()
            filmstrip.forEach { runCatching { it.recycle() } }
        }
    }

    LaunchedEffect(uri) {
        try {
            val inspected = VideoTrimHelper.inspectVideo(context, uri)
            info = inspected
            startMs = 0L
            endMs = inspected.suggestedInitialEndMs(ThemePrefs.MAX_VIDEO_BYTES)
            playheadMs = 0L
            filmstrip = VideoTrimHelper.extractFilmstrip(
                context = context,
                uri = uri,
                durationMs = inspected.durationMs,
                count = 8
            )
        } catch (t: Throwable) {
            error = localized(
                context,
                "读取视频失败：${t.message ?: "未知错误"}",
                "Failed to load video: ${t.message ?: "Unknown error"}"
            )
        }
    }

    // Keep looping preview strictly inside [startMs, endMs]
    LaunchedEffect(startMs, endMs, isDragging, paused, info) {
        if (info == null) return@LaunchedEffect
        while (true) {
            val mp = playerHolder.player
            if (mp != null && playerHolder.prepared && !playerHolder.released) {
                if (!isDragging && !paused) {
                    val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(startMs)
                    playheadMs = pos.coerceIn(startMs, endMs)
                    if (pos < startMs - 150L || pos >= endMs - 40L) {
                        playerHolder.seekToMs(startMs, force = true)
                        playheadMs = startMs
                    }
                    if (runCatching { !mp.isPlaying }.getOrDefault(false)) {
                        runCatching { mp.start() }
                    }
                } else if (paused || isDragging) {
                    if (runCatching { mp.isPlaying }.getOrDefault(false)) {
                        runCatching { mp.pause() }
                    }
                }
            }
            delay(80L)
        }
    }

    val currentInfo = info
    val selectedDurationMs = (endMs - startMs).coerceAtLeast(0L)
    val estimatedBytes = remember(currentInfo, startMs, endMs) {
        currentInfo?.estimateTrimmedBytes(startMs, endMs) ?: 0L
    }
    val withinLimit = currentInfo != null &&
        selectedDurationMs >= 500L &&
        estimatedBytes in 1L..ThemePrefs.MAX_VIDEO_BYTES
    val overLimit = currentInfo != null && estimatedBytes > ThemePrefs.MAX_VIDEO_BYTES

    fun startTrim() {
        val meta = currentInfo ?: return
        if (trimming || !withinLimit) return
        trimming = true
        error = null
        val trimStart = startMs
        val trimEnd = endMs
        scope.launch {
            try {
                val outFile = VideoTrimHelper.trimVideoToCache(
                    context = context,
                    uri = uri,
                    kind = kind,
                    startMs = trimStart,
                    endMs = trimEnd,
                    rotationDegrees = meta.rotationDegrees
                )
                val actualSize = outFile.length()
                if (actualSize > ThemePrefs.MAX_VIDEO_BYTES) {
                    runCatching { outFile.delete() }
                    trimming = false
                    error = localized(
                        context,
                        "实际裁剪后约 ${VideoTrimHelper.formatSizeMb(actualSize)}，仍超过 50 MB 上限，请略微缩短时长",
                        "Trimmed output is ${VideoTrimHelper.formatSizeMb(actualSize)}, still over 50 MB. Please shorten the range slightly."
                    )
                } else {
                    playerHolder.release()
                    onTrimmed(outFile)
                }
            } catch (t: Throwable) {
                trimming = false
                error = localized(
                    context,
                    "视频裁剪失败：${t.message ?: "未知错误"}",
                    "Video trim failed: ${t.message ?: "Unknown error"}"
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface)
            .safeDrawingPadding()
            .padding(horizontal = 18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                text = tr("取消", "Cancel"),
                enabled = !trimming,
                onClick = onCancel
            )
            Text(
                text = tr("裁剪视频片段", "Trim video"),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
                color = MiuixTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Medium
            )
            TextButton(
                text = if (trimming) tr("裁剪中", "Trimming") else tr("下一步", "Next"),
                enabled = withinLimit && !trimming,
                onClick = { startTrim() }
            )
        }

        if (currentInfo != null) {
            Text(
                text = tr(
                    "原视频 ${VideoTrimHelper.formatSizeMb(currentInfo.fileSizeBytes)} · 时长 ${VideoTrimHelper.formatTimeMs(currentInfo.durationMs)} · 自由拖动起止滑块控制大小",
                    "Original ${VideoTrimHelper.formatSizeMb(currentInfo.fileSizeBytes)} · ${VideoTrimHelper.formatTimeMs(currentInfo.durationMs)} · Drag handles to adjust size"
                ),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                modifier = Modifier.padding(bottom = 10.dp)
            )
        } else {
            Spacer(Modifier.height(8.dp))
        }

        // Video Preview Area
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            if (currentInfo != null) {
                val aspect = (currentInfo.displayWidth.toFloat() / currentInfo.displayHeight.toFloat())
                    .coerceIn(0.35f, 2.8f)
                val maxW = maxWidth
                val maxH = maxHeight
                val boxW = if (maxH * aspect <= maxW) maxH * aspect else maxW
                val boxH = boxW / aspect

                Box(
                    modifier = Modifier
                        .size(boxW, boxH)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .clickable(enabled = !trimming) { paused = !paused }
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                isOpaque = false
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(
                                        surfaceTexture: SurfaceTexture,
                                        width: Int,
                                        height: Int
                                    ) {
                                        if (playerHolder.released) return
                                        val surface = Surface(surfaceTexture)
                                        playerHolder.surface = surface
                                        val mp = MediaPlayer()
                                        playerHolder.player = mp
                                        try {
                                            mp.setSurface(surface)
                                            mp.setDataSource(ctx, uri)
                                            mp.isLooping = false
                                            mp.setVolume(0f, 0f)
                                            mp.setOnPreparedListener { p ->
                                                if (playerHolder.released) {
                                                    runCatching { p.release() }
                                                    return@setOnPreparedListener
                                                }
                                                playerHolder.prepared = true
                                                playerHolder.seekToMs(startMs, force = true)
                                                if (!paused && !isDragging) {
                                                    runCatching { p.start() }
                                                }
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
                                    ) = Unit

                                    override fun onSurfaceTextureDestroyed(
                                        surfaceTexture: SurfaceTexture
                                    ): Boolean {
                                        playerHolder.release()
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(
                                        surfaceTexture: SurfaceTexture
                                    ) = Unit
                                }
                            }
                        }
                    )
                    if (paused) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color(0x99000000))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = tr("已暂停 · 点击继续", "Paused · Tap to play"),
                                fontSize = 12.sp,
                                color = Color.White
                            )
                        }
                    }
                }
            } else if (error == null) {
                Text(
                    text = tr("正在分析视频信息…", "Analyzing video…"),
                    color = MiuixTheme.colorScheme.onBackgroundVariant
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Real-time Trimmed Size & Duration Card
        if (currentInfo != null) {
            val sizeRatio = (estimatedBytes.toFloat() / ThemePrefs.MAX_VIDEO_BYTES.toFloat())
                .coerceIn(0f, 1f)
            val statusColor = if (overLimit) {
                MiuixTheme.colorScheme.error
            } else {
                Color(0xFF34C759)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = tr("预计裁剪后大小", "Estimated trimmed size"),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        text = "${VideoTrimHelper.formatSizeMb(estimatedBytes)} / 50.0 MB",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor
                    )
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(sizeRatio)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(statusColor)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${VideoTrimHelper.formatTimeMs(startMs)} - ${VideoTrimHelper.formatTimeMs(endMs)} · " +
                            tr(
                                "共 ${String.format(java.util.Locale.US, "%.1f", selectedDurationMs / 1000.0)}s",
                                "${String.format(java.util.Locale.US, "%.1f", selectedDurationMs / 1000.0)}s"
                            ),
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        text = when {
                            overLimit -> tr("超过 50 MB，请缩短区间", "Over 50 MB, shorten range")
                            currentInfo.hasAudioTrack -> tr("静音导出（已去除音轨）", "Muted export (no audio)")
                            else -> tr("大小符合要求", "Within size limit")
                        },
                        fontSize = 11.sp,
                        color = if (overLimit) {
                            MiuixTheme.colorScheme.error
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Interactive Free Range Filmstrip Trimmer
            VideoRangeTrimmerBar(
                durationMs = currentInfo.durationMs,
                startMs = startMs,
                endMs = endMs,
                playheadMs = playheadMs,
                overLimit = overLimit,
                enabled = !trimming,
                filmstrip = filmstrip,
                onRangeChange = { newStart, newEnd, seekTarget ->
                    startMs = newStart
                    endMs = newEnd
                    playheadMs = seekTarget
                    error = null
                    playerHolder.seekToMs(seekTarget)
                },
                onDragStateChange = { dragging ->
                    isDragging = dragging
                    if (!dragging) {
                        playerHolder.seekToMs(startMs, force = true)
                        playheadMs = startMs
                    }
                }
            )
        }

        if (error != null) {
            Text(
                text = error!!,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp)
            )
        } else {
            Text(
                text = if (trimming) {
                    tr("正在无损裁剪视频，请稍候…", "Trimming video losslessly, please wait…")
                } else {
                    tr(
                        "拖动左右滑块自由调整起止位置，拖动中间选区可整体平移",
                        "Drag left/right handles to trim freely, or drag the middle to shift"
                    )
                },
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onReselect,
                enabled = !trimming,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors()
            ) {
                Text(tr("重新选择", "Reselect"))
            }
            Button(
                onClick = { startTrim() },
                enabled = withinLimit && !trimming,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary()
            ) {
                Text(if (trimming) tr("裁剪中…", "Trimming…") else tr("裁剪", "Trim"))
            }
        }
    }
}

@Composable
private fun VideoRangeTrimmerBar(
    durationMs: Long,
    startMs: Long,
    endMs: Long,
    playheadMs: Long,
    overLimit: Boolean,
    enabled: Boolean,
    filmstrip: List<Bitmap>,
    onRangeChange: (startMs: Long, endMs: Long, seekTargetMs: Long) -> Unit,
    onDragStateChange: (Boolean) -> Unit
) {
    val minClipMs = min(500L, durationMs)
    val accentColor = if (overLimit) {
        MiuixTheme.colorScheme.error
    } else {
        MiuixTheme.colorScheme.primary
    }
    val density = LocalDensity.current
    val handleWidthPx = with(density) { 16.dp.toPx() }
    val touchSlopPx = with(density) { 28.dp.toPx() }

    var curStartMs by remember { mutableLongStateOf(startMs) }
    var curEndMs by remember { mutableLongStateOf(endMs) }
    curStartMs = startMs
    curEndMs = endMs

    var barWidthPx by remember { mutableFloatStateOf(1f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF141518))
            .onSizeChanged { barWidthPx = max(1f, it.width.toFloat()) }
            .pointerInput(durationMs, enabled) {
                if (!enabled || durationMs <= 0L) return@pointerInput
                var activeHandle = TrimDragHandle.NONE
                var windowSpanMs = 0L
                detectHorizontalDragGestures(
                    onDragStart = { downOffset ->
                        val trackW = (barWidthPx - handleWidthPx * 2f).coerceAtLeast(1f)
                        val startX = handleWidthPx + (curStartMs.toFloat() / durationMs) * trackW
                        val endX = handleWidthPx + (curEndMs.toFloat() / durationMs) * trackW
                        val distStart = abs(downOffset.x - startX)
                        val distEnd = abs(downOffset.x - endX)
                        activeHandle = when {
                            distStart <= touchSlopPx && distStart <= distEnd -> TrimDragHandle.START
                            distEnd <= touchSlopPx -> TrimDragHandle.END
                            downOffset.x in startX..endX -> {
                                windowSpanMs = (curEndMs - curStartMs).coerceAtLeast(minClipMs)
                                TrimDragHandle.WINDOW
                            }
                            downOffset.x < startX -> TrimDragHandle.START
                            else -> TrimDragHandle.END
                        }
                        onDragStateChange(true)
                    },
                    onDragEnd = {
                        activeHandle = TrimDragHandle.NONE
                        onDragStateChange(false)
                    },
                    onDragCancel = {
                        activeHandle = TrimDragHandle.NONE
                        onDragStateChange(false)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val trackW = (barWidthPx - handleWidthPx * 2f).coerceAtLeast(1f)
                        val deltaMs = ((dragAmount / trackW) * durationMs).roundToLong()
                        when (activeHandle) {
                            TrimDragHandle.START -> {
                                val nextStart = (curStartMs + deltaMs)
                                    .coerceIn(0L, (curEndMs - minClipMs).coerceAtLeast(0L))
                                if (nextStart != curStartMs) {
                                    curStartMs = nextStart
                                    onRangeChange(nextStart, curEndMs, nextStart)
                                }
                            }
                            TrimDragHandle.END -> {
                                val nextEnd = (curEndMs + deltaMs)
                                    .coerceIn((curStartMs + minClipMs).coerceAtMost(durationMs), durationMs)
                                if (nextEnd != curEndMs) {
                                    curEndMs = nextEnd
                                    onRangeChange(curStartMs, nextEnd, nextEnd)
                                }
                            }
                            TrimDragHandle.WINDOW -> {
                                val maxStart = (durationMs - windowSpanMs).coerceAtLeast(0L)
                                val nextStart = (curStartMs + deltaMs).coerceIn(0L, maxStart)
                                val nextEnd = (nextStart + windowSpanMs).coerceAtMost(durationMs)
                                if (nextStart != curStartMs || nextEnd != curEndMs) {
                                    curStartMs = nextStart
                                    curEndMs = nextEnd
                                    onRangeChange(nextStart, nextEnd, nextStart)
                                }
                            }
                            TrimDragHandle.NONE -> Unit
                        }
                    }
                )
            }
    ) {
        // Filmstrip thumbnails
        if (filmstrip.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
            ) {
                filmstrip.forEach { frame ->
                    Image(
                        bitmap = frame.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }

        // Dimmed regions + Selection Border + Handles + Playhead
        Canvas(modifier = Modifier.fillMaxSize()) {
            val hW = handleWidthPx
            val trackW = (size.width - hW * 2f).coerceAtLeast(1f)
            val startFrac = if (durationMs > 0L) (startMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            val endFrac = if (durationMs > 0L) (endMs.toFloat() / durationMs).coerceIn(startFrac, 1f) else 1f
            val playFrac = if (durationMs > 0L) (playheadMs.toFloat() / durationMs).coerceIn(startFrac, endFrac) else startFrac

            val leftX = hW + startFrac * trackW
            val rightX = hW + endFrac * trackW
            val playX = hW + playFrac * trackW
            val topPad = 4.dp.toPx()
            val frameH = size.height - topPad * 2f

            // Dimmed outside selection
            if (leftX > hW) {
                drawRect(
                    color = Color(0xA6000000),
                    topLeft = Offset(hW, topPad),
                    size = Size(leftX - hW, frameH)
                )
            }
            if (rightX < size.width - hW) {
                drawRect(
                    color = Color(0xA6000000),
                    topLeft = Offset(rightX, topPad),
                    size = Size((size.width - hW) - rightX, frameH)
                )
            }

            // Playhead line inside selection
            drawLine(
                color = Color.White.copy(alpha = 0.92f),
                start = Offset(playX, topPad + 2.dp.toPx()),
                end = Offset(playX, size.height - topPad - 2.dp.toPx()),
                strokeWidth = 2.dp.toPx()
            )

            // Top & bottom selection border lines
            val borderW = 3.dp.toPx()
            drawRect(
                color = accentColor,
                topLeft = Offset(leftX, topPad),
                size = Size((rightX - leftX).coerceAtLeast(1f), borderW)
            )
            drawRect(
                color = accentColor,
                topLeft = Offset(leftX, size.height - topPad - borderW),
                size = Size((rightX - leftX).coerceAtLeast(1f), borderW)
            )

            // Left handle pill
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(leftX - hW, topPad),
                size = Size(hW, frameH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            drawLine(
                color = Color.White,
                start = Offset(leftX - hW / 2f, size.height * 0.32f),
                end = Offset(leftX - hW / 2f, size.height * 0.68f),
                strokeWidth = 2.dp.toPx()
            )

            // Right handle pill
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(rightX, topPad),
                size = Size(hW, frameH),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            drawLine(
                color = Color.White,
                start = Offset(rightX + hW / 2f, size.height * 0.32f),
                end = Offset(rightX + hW / 2f, size.height * 0.68f),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

@Composable
private fun CropScreen(
    uri: Uri,
    kind: BackgroundKind,
    aspectRatio: Float,
    realSizeLabel: String?,
    isVideo: Boolean,
    saveSource: Boolean,
    preTrimmedVideoFile: File? = null,
    onOversizeFallbackToTrim: () -> Unit = {},
    onDoneImage: (cropPath: String, sourcePath: String?) -> Unit,
    onDoneVideo: (posterPath: String, videoPath: String, cropRect: VideoCropRect) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var tempVideoFile by remember { mutableStateOf<File?>(null) }
    var ownsTempVideoFile by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var frameSize by remember { mutableStateOf(IntSize.Zero) }
    var saving by remember { mutableStateOf(false) }
    var videoFirstFrameReady by remember { mutableStateOf(false) }
    val outputSize = remember(aspectRatio) { cropSizeFor(aspectRatio) }

    val videoHolder = remember(uri) {
        object {
            var player: MediaPlayer? = null
            var surface: Surface? = null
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

    DisposableEffect(uri) {
        onDispose {
            videoHolder.release()
            if (!completed && ownsTempVideoFile) {
                runCatching { tempVideoFile?.delete() }
            }
        }
    }

    LaunchedEffect(uri, isVideo, preTrimmedVideoFile) {
        try {
            if (isVideo) {
                val loaded = withContext(Dispatchers.IO) {
                    if (preTrimmedVideoFile != null && preTrimmedVideoFile.isFile) {
                        val poster = extractVideoPoster(preTrimmedVideoFile)
                            ?: error(
                                localized(
                                    context,
                                    "无法解析裁剪后的视频",
                                    "Unable to decode trimmed video"
                                )
                            )
                        return@withContext Triple(preTrimmedVideoFile, poster, true)
                    }
                    if (uri.scheme == "file" && uri.path != null) {
                        val existingFile = File(uri.path!!)
                        if (existingFile.isFile) {
                            val poster = extractVideoPoster(existingFile)
                                ?: error(
                                    localized(
                                        context,
                                        "无法解析该视频",
                                        "Unable to decode video"
                                    )
                                )
                            return@withContext Triple(existingFile, poster, false)
                        }
                    }
                    val declaredSize = VideoTrimHelper.queryUriFileSize(context, uri)
                    if (declaredSize > ThemePrefs.MAX_VIDEO_BYTES) {
                        throw VideoOversizeException()
                    }
                    val temp = File.createTempFile("crop_video_${kind.name.lowercase()}_", ".mp4", context.cacheDir)
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(temp).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var total = 0L
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    total += read
                                    if (total > ThemePrefs.MAX_VIDEO_BYTES) {
                                        throw VideoOversizeException()
                                    }
                                    output.write(buffer, 0, read)
                                }
                                if (total <= 0L) {
                                    error(
                                        localized(context, "视频文件为空", "Selected video file is empty")
                                    )
                                }
                            }
                        } ?: error(
                            localized(context, "无法读取所选视频文件", "Cannot read selected video file")
                        )

                        val poster = extractVideoPoster(temp)
                            ?: error(
                                localized(
                                    context,
                                    "无法解析该视频，请选择常见的 MP4/WebM 视频",
                                    "Unable to decode video; please pick a standard MP4/WebM clip"
                                )
                            )
                        Triple(temp, poster, true)
                    } catch (t: Throwable) {
                        runCatching { temp.delete() }
                        throw t
                    }
                }
                tempVideoFile = loaded.first
                bitmap = loaded.second
                ownsTempVideoFile = loaded.third
            } else {
                bitmap = withContext(Dispatchers.IO) {
                    val source = if (uri.scheme == "file" && uri.path != null) {
                        ImageDecoder.createSource(File(uri.path!!))
                    } else {
                        ImageDecoder.createSource(context.contentResolver, uri)
                    }
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val longest = maxOf(info.size.width, info.size.height)
                        var sample = 1
                        while (longest / sample > 2048) sample *= 2
                        if (sample > 1) decoder.setTargetSampleSize(sample)
                    }
                }
            }
        } catch (_: VideoOversizeException) {
            onOversizeFallbackToTrim()
        } catch (t: Throwable) {
            error = if (isVideo) {
                localized(
                    context,
                    "读取视频失败：${t.message ?: "未知错误"}",
                    "Failed to read video: ${t.message ?: "Unknown error"}"
                )
            } else {
                localized(
                    context,
                    "读取图片失败：${t.message ?: "未知错误"}",
                    "Failed to read image: ${t.message ?: "Unknown error"}"
                )
            }
        }
    }
    LaunchedEffect(bitmap, frameSize) {
        scale = 1f
        offset = Offset.Zero
    }

    val image = bitmap?.asImageBitmap()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface)
            .safeDrawingPadding()
            .padding(horizontal = 18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(text = tr("取消", "Cancel"), onClick = { (context as? Activity)?.finish() })
            Text(
                text = tr(
                    "裁切${kind.label(false)}背景",
                    "Crop ${kind.label(true)} background"
                ),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                color = MiuixTheme.colorScheme.onBackground
            )
            TextButton(
                text = if (saving) tr("保存中", "Saving") else tr("完成", "Done"),
                enabled = image != null && (!isVideo || tempVideoFile != null) && !saving,
                onClick = {
                    val bmp = bitmap
                    val videoFile = tempVideoFile
                    if (!saving && bmp != null &&
                        frameSize.width > 0 && frameSize.height > 0 &&
                        (!isVideo || videoFile != null)
                    ) {
                        saving = true
                        val savedScale = scale
                        val savedOffset = offset
                        val savedFrame = frameSize
                        val cacheDir = context.cacheDir
                        scope.launch {
                            val path = withContext(Dispatchers.IO) {
                                cropToCache(
                                    bmp,
                                    savedScale,
                                    savedOffset,
                                    savedFrame,
                                    kind,
                                    outputSize.width,
                                    outputSize.height,
                                    cacheDir
                                )
                            }
                            if (path != null) {
                                completed = true
                                if (isVideo && videoFile != null) {
                                    val cropRect = computeNormalizedCropRect(
                                        sourceWidth = bmp.width,
                                        sourceHeight = bmp.height,
                                        scale = savedScale,
                                        offset = savedOffset,
                                        frame = savedFrame
                                    )
                                    onDoneVideo(path, videoFile.absolutePath, cropRect)
                                } else {
                                    val srcPath = if (saveSource) {
                                        withContext(Dispatchers.IO) {
                                            runCatching {
                                                val sf = File.createTempFile(
                                                    "crop_src_${kind.name.lowercase()}_",
                                                    ".jpg",
                                                    cacheDir
                                                )
                                                FileOutputStream(sf).use { out ->
                                                    bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                                                }
                                                sf.absolutePath
                                            }.getOrNull()
                                        }
                                    } else {
                                        null
                                    }
                                    onDoneImage(path, srcPath)
                                }
                            } else {
                                saving = false
                                error = localized(
                                    context,
                                    "裁切保存失败",
                                    "Failed to save crop"
                                )
                            }
                        }
                    }
                }
            )
        }
        Text(
            text = if (isVideo) {
                tr(
                    "${kind.label(false)}侧边栏 · " +
                        (realSizeLabel?.let { "真实 $it" } ?: "未抓取真实尺寸"),
                    "${kind.label(true)} sidebar · " +
                        (realSizeLabel?.let { "Real $it" } ?: "Real size not captured")
                )
            } else {
                tr(
                    "${kind.label(false)}侧边栏 · " +
                        (realSizeLabel?.let { "真实 $it · " } ?: "未抓取真实尺寸 · ") +
                        "输出 ${outputSize.width} × ${outputSize.height}",
                    "${kind.label(true)} sidebar · " +
                        (realSizeLabel?.let { "Real $it · " } ?: "Real size not captured · ") +
                        "Output ${outputSize.width} × ${outputSize.height}"
                )
            },
            color = MiuixTheme.colorScheme.onBackgroundVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val horizontal = 12.dp
            val vertical = 12.dp
            val maxW = if (maxWidth > horizontal * 2) maxWidth - horizontal * 2 else maxWidth
            val maxH = if (maxHeight > vertical * 2) maxHeight - vertical * 2 else maxHeight
            val widthByHeight = maxH * aspectRatio
            val frameWidth = if (widthByHeight <= maxW) widthByHeight else maxW
            val frameHeight = frameWidth / aspectRatio

            val clipShape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .size(frameWidth, frameHeight)
                    .clip(clipShape)
                    .background(Color.Black)
                    .onSizeChanged { frameSize = it }
                    .pointerInput(bitmap, frameSize) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val bmp = bitmap ?: return@detectTransformGestures
                            val frame = frameSize
                            if (frame.width <= 0 || frame.height <= 0) return@detectTransformGestures
                            val newScale = (scale * zoom).coerceIn(1f, 8f)
                            val base = max(
                                frame.width.toFloat() / bmp.width,
                                frame.height.toFloat() / bmp.height
                            )
                            val maxOffsetX = max(
                                0f,
                                (bmp.width * base * newScale - frame.width) / 2f
                            )
                            val maxOffsetY = max(
                                0f,
                                (bmp.height * base * newScale - frame.height) / 2f
                            )
                            scale = newScale
                            offset = Offset(
                                (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                            )
                        }
                    }
            ) {
                if (image != null) {
                    if (!isVideo || !videoFirstFrameReady) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val frameW = size.width
                            val frameH = size.height
                            val base = max(
                                frameW / image.width,
                                frameH / image.height
                            ) * scale
                            val drawW = image.width * base
                            val drawH = image.height * base
                            val left = (frameW - drawW) / 2f + offset.x
                            val top = (frameH - drawH) / 2f + offset.y
                            drawImage(
                                image = image,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(image.width, image.height),
                                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                                dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt()),
                                filterQuality = FilterQuality.High
                            )
                        }
                    }
                    val videoFile = tempVideoFile
                    if (isVideo && videoFile != null && videoFile.isFile) {
                        val bmpW = image.width
                        val bmpH = image.height
                        val curScale = scale
                        val curOffset = offset
                        val curFrame = frameSize
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(if (videoFirstFrameReady) 1f else 0f),
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    isOpaque = false
                                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                        override fun onSurfaceTextureAvailable(
                                            surfaceTexture: SurfaceTexture,
                                            width: Int,
                                            height: Int
                                        ) {
                                            if (videoHolder.released) return
                                            val surface = Surface(surfaceTexture)
                                            videoHolder.surface = surface
                                            val mp = MediaPlayer()
                                            videoHolder.player = mp
                                            try {
                                                mp.setSurface(surface)
                                                mp.setDataSource(videoFile.absolutePath)
                                                mp.isLooping = true
                                                mp.setVolume(0f, 0f)
                                                mp.setOnInfoListener { _, what, _ ->
                                                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                                        videoFirstFrameReady = true
                                                    }
                                                    false
                                                }
                                                mp.setOnPreparedListener { p ->
                                                    if (videoHolder.released) {
                                                        runCatching { p.release() }
                                                        return@setOnPreparedListener
                                                    }
                                                    videoHolder.started = true
                                                    runCatching { p.start() }
                                                }
                                                mp.setOnErrorListener { _, _, _ -> true }
                                                mp.prepareAsync()
                                            } catch (_: Throwable) {
                                                videoHolder.release()
                                            }
                                        }

                                        override fun onSurfaceTextureSizeChanged(
                                            surfaceTexture: SurfaceTexture,
                                            width: Int,
                                            height: Int
                                        ) {
                                            applyInteractiveVideoTransform(
                                                textureView = this@apply,
                                                frameW = width.toFloat(),
                                                frameH = height.toFloat(),
                                                mediaW = bmpW.toFloat(),
                                                mediaH = bmpH.toFloat(),
                                                scale = curScale,
                                                offset = curOffset
                                            )
                                        }

                                        override fun onSurfaceTextureDestroyed(
                                            surfaceTexture: SurfaceTexture
                                        ): Boolean {
                                            videoHolder.release()
                                            return true
                                        }

                                        override fun onSurfaceTextureUpdated(
                                            surfaceTexture: SurfaceTexture
                                        ) {
                                            if (videoHolder.started && !videoFirstFrameReady) {
                                                videoFirstFrameReady = true
                                            }
                                        }
                                    }
                                }
                            },
                            update = { tv ->
                                val fw = (tv.width.takeIf { it > 0 } ?: curFrame.width).toFloat()
                                val fh = (tv.height.takeIf { it > 0 } ?: curFrame.height).toFloat()
                                applyInteractiveVideoTransform(
                                    textureView = tv,
                                    frameW = fw,
                                    frameH = fh,
                                    mediaW = bmpW.toFloat(),
                                    mediaH = bmpH.toFloat(),
                                    scale = curScale,
                                    offset = curOffset
                                )
                            }
                        )
                    }
                } else if (error == null) {
                    Text(
                        text = if (isVideo) {
                            tr("正在读取视频…", "Loading video…")
                        } else {
                            tr("正在读取图片…", "Loading image…")
                        },
                        color = MiuixTheme.colorScheme.onBackgroundVariant,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = error ?: tr("拖动移动 · 双指缩放", "Drag to move · Pinch to zoom"),
            color = if (error != null) {
                MiuixTheme.colorScheme.error
            } else {
                MiuixTheme.colorScheme.onBackgroundVariant
            },
            modifier = Modifier.padding(bottom = 14.dp)
        )
    }
}

private fun applyInteractiveVideoTransform(
    textureView: TextureView,
    frameW: Float,
    frameH: Float,
    mediaW: Float,
    mediaH: Float,
    scale: Float,
    offset: Offset
) {
    if (frameW <= 0f || frameH <= 0f || mediaW <= 0f || mediaH <= 0f) return
    val base = max(frameW / mediaW, frameH / mediaH) * scale
    val drawW = mediaW * base
    val drawH = mediaH * base
    val left = (frameW - drawW) / 2f + offset.x
    val top = (frameH - drawH) / 2f + offset.y
    val matrix = Matrix()
    matrix.setScale(drawW / frameW, drawH / frameH)
    matrix.postTranslate(left, top)
    textureView.setTransform(matrix)
}

private fun computeNormalizedCropRect(
    sourceWidth: Int,
    sourceHeight: Int,
    scale: Float,
    offset: Offset,
    frame: IntSize
): VideoCropRect {
    if (sourceWidth <= 0 || sourceHeight <= 0 || frame.width <= 0 || frame.height <= 0) {
        return VideoCropRect.DEFAULT
    }
    val base = max(
        frame.width.toFloat() / sourceWidth,
        frame.height.toFloat() / sourceHeight
    ) * scale
    val srcW = frame.width / base
    val srcH = frame.height / base
    val centerX = sourceWidth / 2f - offset.x / base
    val centerY = sourceHeight / 2f - offset.y / base
    val normLeft = ((centerX - srcW / 2f) / sourceWidth).coerceIn(0f, 0.99f)
    val normTop = ((centerY - srcH / 2f) / sourceHeight).coerceIn(0f, 0.99f)
    val normRight = ((centerX + srcW / 2f) / sourceWidth).coerceIn(normLeft + 0.01f, 1f)
    val normBottom = ((centerY + srcH / 2f) / sourceHeight).coerceIn(normTop + 0.01f, 1f)
    return VideoCropRect(normLeft, normTop, normRight, normBottom)
}

private fun extractVideoPoster(videoFile: File): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(videoFile.absolutePath)
        val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
        val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: retriever.frameAtTime
        if (frame == null || (hasVideo != null && !hasVideo.equals("yes", ignoreCase = true))) {
            frame?.recycle()
            return null
        }
        val maxDim = maxOf(frame.width, frame.height)
        if (maxDim > 1920) {
            val ratio = 1920f / maxDim
            val scaled = Bitmap.createScaledBitmap(
                frame,
                (frame.width * ratio).roundToInt().coerceAtLeast(1),
                (frame.height * ratio).roundToInt().coerceAtLeast(1),
                true
            )
            if (scaled !== frame) frame.recycle()
            scaled
        } else {
            frame
        }
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private fun cropToCache(
    source: Bitmap,
    scale: Float,
    offset: Offset,
    frame: IntSize,
    kind: BackgroundKind,
    targetWidth: Int,
    targetHeight: Int,
    cacheDir: File
): String? {
    if (source.width <= 0 || source.height <= 0 || frame.width <= 0 || frame.height <= 0) {
        return null
    }
    return try {
        val base = max(
            frame.width.toFloat() / source.width,
            frame.height.toFloat() / source.height
        ) * scale
        val srcW = frame.width / base
        val srcH = frame.height / base
        val centerX = source.width / 2f - offset.x / base
        val centerY = source.height / 2f - offset.y / base
        val left = (centerX - srcW / 2f).roundToInt().coerceIn(0, max(0, source.width - 1))
        val top = (centerY - srcH / 2f).roundToInt().coerceIn(0, max(0, source.height - 1))
        val width = srcW.roundToInt().coerceIn(1, source.width - left)
        val height = srcH.roundToInt().coerceIn(1, source.height - top)
        val cropped = Bitmap.createBitmap(source, left, top, width, height)
        val scaled = Bitmap.createScaledBitmap(
            cropped,
            targetWidth,
            targetHeight,
            true
        )
        val file = File.createTempFile("crop_${kind.name.lowercase()}_", ".jpg", cacheDir)
        FileOutputStream(file).use { output ->
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 94, output)) {
                return null
            }
        }
        file.absolutePath
    } catch (_: Throwable) {
        null
    }
}
