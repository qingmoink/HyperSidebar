package com.qingmoink.hypersidebar.ui

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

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
        setContent {
            CompositionLocalProvider(LocalAppEnglish provides english) {
                PerfMiuixTheme(themeMode) {
                    CropScreen(uri, kind, aspectRatio, realSizeLabel) { path ->
                        setResult(
                            Activity.RESULT_OK,
                            Intent().putExtra(EXTRA_PATH, path)
                        )
                        finish()
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_KIND = "crop_kind"
        const val EXTRA_ASPECT = "crop_aspect"
        const val EXTRA_REAL_SIZE = "crop_real_size"
        const val EXTRA_PATH = "crop_path"
    }
}

@Composable
private fun CropScreen(
    uri: Uri,
    kind: BackgroundKind,
    aspectRatio: Float,
    realSizeLabel: String?,
    onDone: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var frameSize by remember { mutableStateOf(IntSize.Zero) }
    var saving by remember { mutableStateOf(false) }
    val outputSize = remember(aspectRatio) { cropSizeFor(aspectRatio) }

    LaunchedEffect(uri) {
        try {
            bitmap = withContext(Dispatchers.IO) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = maxOf(info.size.width, info.size.height)
                    var sample = 1
                    while (longest / sample > 2048) sample *= 2
                    if (sample > 1) decoder.setTargetSampleSize(sample)
                }
            }
        } catch (t: Throwable) {
            error = localized(
                context,
                "读取图片失败：${t.message ?: "未知错误"}",
                "Failed to read image: ${t.message ?: "Unknown error"}"
            )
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
                enabled = image != null && !saving,
                onClick = {
                    val bmp = bitmap
                    if (!saving && bmp != null &&
                        frameSize.width > 0 && frameSize.height > 0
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
                                onDone(path)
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
            text = tr(
                "${kind.label(false)}侧边栏 · " +
                    (realSizeLabel?.let { "真实 $it · " } ?: "未抓取真实尺寸 · ") +
                    "输出 ${outputSize.width} × ${outputSize.height}",
                "${kind.label(true)} sidebar · " +
                    (realSizeLabel?.let { "Real $it · " } ?: "Real size not captured · ") +
                    "Output ${outputSize.width} × ${outputSize.height}"
            ),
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
                } else if (error == null) {
                    Text(
                        text = tr("正在读取图片…", "Loading image…"),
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
