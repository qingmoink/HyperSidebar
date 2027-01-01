package com.qingmoink.hypersidebar.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingmoink.hypersidebar.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import java.io.File
import kotlin.math.roundToInt

internal sealed class UpdateUiState {
    object Idle : UpdateUiState()
    object Checking : UpdateUiState()
    object UpToDate : UpdateUiState()
    object NoRelease : UpdateUiState()
    object Failed : UpdateUiState()
    data class Available(val release: UpdateReleaseInfo) : UpdateUiState()
}

internal sealed class UpdateDialogState {
    data class Available(val release: UpdateReleaseInfo) : UpdateDialogState()
    data class Downloading(
        val release: UpdateReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : UpdateDialogState()

    data class Verifying(val release: UpdateReleaseInfo) : UpdateDialogState()
    data class ReadyToInstall(
        val release: UpdateReleaseInfo,
        val apkFile: File,
        val actualSha256: String,
        val hashVerified: Boolean,
        val needsInstallPermission: Boolean
    ) : UpdateDialogState()

    data class HashMismatch(
        val release: UpdateReleaseInfo,
        val expectedSha256: String,
        val actualSha256: String
    ) : UpdateDialogState()

    data class DownloadFailed(
        val release: UpdateReleaseInfo,
        val message: String?
    ) : UpdateDialogState()
}

private object UpdateAutoCheckGuard {
    var hasAutoCheckedThisProcess: Boolean = false
}

@Stable
internal class UpdateManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val launchUnknownSourcesSettings: () -> Unit
) {
    var uiState by mutableStateOf<UpdateUiState>(UpdateUiState.Idle)
        private set

    var showDialog by mutableStateOf(false)
        private set

    var dialogState by mutableStateOf<UpdateDialogState?>(null)
        private set

    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var pendingInstallAfterPermission: File? = null

    val isDownloadingOrVerifying: Boolean
        get() = dialogState is UpdateDialogState.Downloading ||
            dialogState is UpdateDialogState.Verifying

    fun checkOnStartupIfNeeded() {
        if (UpdateAutoCheckGuard.hasAutoCheckedThisProcess) return
        UpdateAutoCheckGuard.hasAutoCheckedThisProcess = true
        scope.launch {
            delay(650L)
            checkForUpdates()
        }
    }

    fun checkFromAboutPage() {
        if (isDownloadingOrVerifying) {
            showDialog = true
            return
        }
        if (uiState is UpdateUiState.Checking && checkJob?.isActive == true) {
            return
        }
        checkForUpdates()
    }

    fun openAvailableDialog() {
        val ready = dialogState as? UpdateDialogState.ReadyToInstall
        if (ready != null && ready.apkFile.isFile) {
            dialogState = ready.copy(needsInstallPermission = !canInstallPackages(context))
            showDialog = true
            return
        }
        if (isDownloadingOrVerifying) {
            showDialog = true
            return
        }
        val available = uiState as? UpdateUiState.Available
        if (available != null) {
            dialogState = UpdateDialogState.Available(available.release)
            showDialog = true
        } else {
            checkFromAboutPage()
        }
    }

    fun dismissDialog() {
        if (isDownloadingOrVerifying) return
        showDialog = false
    }

    fun startDownload(release: UpdateReleaseInfo) {
        downloadJob?.cancel()
        dialogState = UpdateDialogState.Downloading(
            release = release,
            downloadedBytes = 0L,
            totalBytes = release.assetSizeBytes,
            speedBytesPerSec = 0L
        )
        showDialog = true
        downloadJob = scope.launch {
            try {
                downloadAndVerifyUpdate(context, release) { event ->
                    withContext(Dispatchers.Main.immediate) {
                        handleDownloadEvent(release, event)
                    }
                }
            } catch (_: CancellationException) {
                dialogState = UpdateDialogState.Available(release)
            } finally {
                downloadJob = null
            }
        }
    }

    fun cancelDownload() {
        val current = dialogState
        downloadJob?.cancel()
        downloadJob = null
        val release = when (current) {
            is UpdateDialogState.Downloading -> current.release
            is UpdateDialogState.Verifying -> current.release
            else -> (uiState as? UpdateUiState.Available)?.release
        }
        if (release != null) {
            dialogState = UpdateDialogState.Available(release)
        } else {
            showDialog = false
        }
    }

    fun installOrRequestPermission(apkFile: File) {
        if (!apkFile.isFile) {
            val release = (dialogState as? UpdateDialogState.ReadyToInstall)?.release
                ?: (uiState as? UpdateUiState.Available)?.release
            if (release != null) {
                startDownload(release)
            }
            return
        }
        if (!canInstallPackages(context)) {
            pendingInstallAfterPermission = apkFile
            val current = dialogState as? UpdateDialogState.ReadyToInstall
            if (current != null) {
                dialogState = current.copy(needsInstallPermission = true)
            }
            launchUnknownSourcesSettings()
            return
        }
        pendingInstallAfterPermission = null
        val current = dialogState as? UpdateDialogState.ReadyToInstall
        if (current != null && current.needsInstallPermission) {
            dialogState = current.copy(needsInstallPermission = false)
        }
        runCatching {
            context.startActivity(createInstallApkIntent(context, apkFile))
        }
    }

    fun onUnknownSourcesResult() {
        val file = pendingInstallAfterPermission ?: return
        val canInstall = canInstallPackages(context)
        val current = dialogState as? UpdateDialogState.ReadyToInstall
        if (current != null) {
            dialogState = current.copy(needsInstallPermission = !canInstall)
        }
        if (canInstall && file.isFile) {
            pendingInstallAfterPermission = null
            runCatching {
                context.startActivity(createInstallApkIntent(context, file))
            }
        }
    }

    private fun checkForUpdates() {
        if (isDownloadingOrVerifying) return
        checkJob?.cancel()
        uiState = UpdateUiState.Checking
        checkJob = scope.launch {
            try {
                when (val result = checkForUpdate(BuildConfig.VERSION_NAME)) {
                    is UpdateCheckResult.Available -> {
                        uiState = UpdateUiState.Available(result.release)
                        dialogState = UpdateDialogState.Available(result.release)
                        showDialog = true
                    }
                    is UpdateCheckResult.UpToDate -> {
                        uiState = UpdateUiState.UpToDate
                    }
                    UpdateCheckResult.NoRelease -> {
                        uiState = UpdateUiState.NoRelease
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                uiState = UpdateUiState.Failed
            }
        }
    }

    private fun handleDownloadEvent(release: UpdateReleaseInfo, event: UpdateDownloadEvent) {
        when (event) {
            is UpdateDownloadEvent.Progress -> {
                if (downloadJob?.isActive != true) return
                dialogState = UpdateDialogState.Downloading(
                    release = release,
                    downloadedBytes = event.downloadedBytes,
                    totalBytes = event.totalBytes,
                    speedBytesPerSec = event.speedBytesPerSec
                )
            }
            UpdateDownloadEvent.Verifying -> {
                dialogState = UpdateDialogState.Verifying(release)
            }
            is UpdateDownloadEvent.Verified -> {
                val needsPermission = !canInstallPackages(context)
                dialogState = UpdateDialogState.ReadyToInstall(
                    release = release,
                    apkFile = event.apkFile,
                    actualSha256 = event.actualSha256,
                    hashVerified = event.hashVerified,
                    needsInstallPermission = needsPermission
                )
                if (event.hashVerified && !needsPermission) {
                    runCatching {
                        context.startActivity(createInstallApkIntent(context, event.apkFile))
                    }
                }
            }
            is UpdateDownloadEvent.HashMismatch -> {
                dialogState = UpdateDialogState.HashMismatch(
                    release = release,
                    expectedSha256 = event.expectedSha256,
                    actualSha256 = event.actualSha256
                )
            }
            is UpdateDownloadEvent.Failed -> {
                dialogState = UpdateDialogState.DownloadFailed(
                    release = release,
                    message = event.message
                )
            }
        }
    }
}

@Composable
internal fun rememberUpdateManager(): UpdateManager {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var managerRef by remember { mutableStateOf<UpdateManager?>(null) }
    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        managerRef?.onUnknownSourcesResult()
    }
    val manager = remember(context, scope) {
        UpdateManager(
            context = context,
            scope = scope,
            launchUnknownSourcesSettings = {
                runCatching {
                    unknownSourcesLauncher.launch(createUnknownAppSourcesIntent(context))
                }
            }
        )
    }
    managerRef = manager
    LaunchedEffect(manager) {
        manager.checkOnStartupIfNeeded()
    }
    return manager
}

@Composable
internal fun UpdateDialogHost(manager: UpdateManager) {
    val uriHandler = LocalUriHandler.current
    val state = manager.dialogState ?: return
    val title = when (state) {
        is UpdateDialogState.Available -> tr(
            "发现新版本 v${state.release.version}",
            "Update available · v${state.release.version}"
        )
        is UpdateDialogState.Downloading -> tr(
            "正在下载 v${state.release.version}",
            "Downloading v${state.release.version}"
        )
        is UpdateDialogState.Verifying -> tr("正在校验安装包", "Verifying package")
        is UpdateDialogState.ReadyToInstall -> if (state.hashVerified) {
            tr("校验通过，准备安装", "Verified & ready to install")
        } else {
            tr("下载完成", "Download complete")
        }
        is UpdateDialogState.HashMismatch -> tr("哈希校验失败", "Hash verification failed")
        is UpdateDialogState.DownloadFailed -> tr("下载失败", "Download failed")
    }
    val summary = when (state) {
        is UpdateDialogState.Available -> {
            val sizePart = state.release.sizeLabel?.let { " · $it" } ?: ""
            tr(
                "当前 v${BuildConfig.VERSION_NAME} → 最新 v${state.release.version}$sizePart",
                "v${BuildConfig.VERSION_NAME} → v${state.release.version}$sizePart"
            )
        }
        is UpdateDialogState.Downloading -> tr(
            "正在从 GitHub 拉取最新安装包…",
            "Downloading the latest APK package from GitHub…"
        )
        is UpdateDialogState.Verifying -> tr(
            "正在计算并核对安装包 SHA-256 哈希…",
            "Computing and verifying package SHA-256 hash…"
        )
        is UpdateDialogState.ReadyToInstall -> if (state.needsInstallPermission) {
            tr(
                "请先允许 HyperSidebar 安装未知应用，授权后将自动调起安装。",
                "Allow HyperSidebar to install unknown apps; installation will continue automatically."
            )
        } else if (state.hashVerified) {
            tr(
                "v${state.release.version} 安装包完整性校验通过，可直接安装。",
                "v${state.release.version} package integrity verified and ready to install."
            )
        } else {
            tr(
                "未能获取到官方 SHA-256 哈希，请确认来源后继续安装。",
                "Official SHA-256 hash was unavailable. Verify the source before installing."
            )
        }
        is UpdateDialogState.HashMismatch -> tr(
            "安装包 SHA-256 哈希与官方发布不一致，已自动删除损坏文件，请重新下载。",
            "The downloaded APK SHA-256 does not match the official release and has been deleted."
        )
        is UpdateDialogState.DownloadFailed -> {
            val detail = state.message?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
            tr(
                "安装包下载中断$detail，请重试或前往浏览器下载。",
                "Package download failed$detail. Retry or open the release page in browser."
            )
        }
    }

    WindowDialog(
        show = manager.showDialog,
        title = title,
        summary = summary,
        onDismissRequest = { manager.dismissDialog() }
    ) {
        when (state) {
            is UpdateDialogState.Available -> {
                val release = state.release
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (!release.releaseNotes.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = release.releaseNotes,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (!release.expectedSha256.isNullOrBlank()) {
                        Text(
                            text = "SHA-256: ${shortSha256(release.expectedSha256)}",
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        Spacer(Modifier.height(12.dp))
                    } else {
                        Spacer(Modifier.height(6.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { manager.dismissDialog() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors()
                        ) {
                            Text(tr("稍后再说", "Later"))
                        }
                        if (!release.apkUrl.isNullOrBlank()) {
                            Button(
                                onClick = { manager.startDownload(release) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColorsPrimary()
                            ) {
                                Text(tr("立即更新", "Update now"))
                            }
                        } else {
                            Button(
                                onClick = {
                                    manager.dismissDialog()
                                    uriHandler.openUri(release.releaseUrl)
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColorsPrimary()
                            ) {
                                Text(tr("前往发布页", "Open release"))
                            }
                        }
                    }
                    if (!release.apkUrl.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = tr("在浏览器中查看发布页", "Open release page in browser"),
                            fontSize = 12.5.sp,
                            color = MiuixTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    manager.dismissDialog()
                                    uriHandler.openUri(release.releaseUrl)
                                }
                                .padding(vertical = 6.dp)
                        )
                    }
                }
            }

            is UpdateDialogState.Downloading -> {
                val fraction = if (state.totalBytes > 0L) {
                    (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    null
                }
                val percentText = fraction?.let { "${(it * 100f).roundToInt()}%" } ?: "…"
                val sizeProgressText = buildString {
                    append(formatBytes(state.downloadedBytes))
                    if (state.totalBytes > 0L) {
                        append(" / ")
                        append(formatBytes(state.totalBytes))
                    }
                    if (state.speedBytesPerSec > 0L) {
                        append(" · ")
                        append(formatBytes(state.speedBytesPerSec))
                        append("/s")
                    }
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = percentText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.primary
                        )
                        Text(
                            text = sizeProgressText,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    UpdateLinearProgressBar(progress = fraction)
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { manager.cancelDownload() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors()
                    ) {
                        Text(tr("取消下载", "Cancel download"))
                    }
                }
            }

            is UpdateDialogState.Verifying -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    UpdateLinearProgressBar(progress = null)
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { manager.cancelDownload() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors()
                    ) {
                        Text(tr("取消", "Cancel"))
                    }
                }
            }

            is UpdateDialogState.ReadyToInstall -> {
                val badgeColor = if (state.hashVerified) {
                    Color(0xFF2E9E5B)
                } else {
                    Color(0xFFD98A00)
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(badgeColor.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (state.hashVerified) {
                                Icons.Outlined.CheckCircle
                            } else {
                                Icons.Outlined.Warning
                            },
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.hashVerified) {
                                    tr("SHA-256 哈希校验通过", "SHA-256 verified")
                                } else {
                                    tr("未获取到官方哈希", "Official hash unavailable")
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = badgeColor
                            )
                            Text(
                                text = shortSha256(state.actualSha256),
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = { manager.dismissDialog() },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors()
                        ) {
                            Text(tr("稍后安装", "Later"))
                        }
                        Button(
                            onClick = { manager.installOrRequestPermission(state.apkFile) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColorsPrimary()
                        ) {
                            Text(
                                if (state.needsInstallPermission) {
                                    tr("前往授权", "Grant access")
                                } else {
                                    tr("立即安装", "Install now")
                                }
                            )
                        }
                    }
                }
            }

            is UpdateDialogState.HashMismatch -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFE53935).copy(alpha = 0.12f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = tr(
                                "官方：${shortSha256(state.expectedSha256)}",
                                "Expected: ${shortSha256(state.expectedSha256)}"
                            ),
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                        Text(
                            text = tr(
                                "实际：${shortSha256(state.actualSha256)}",
                                "Actual:   ${shortSha256(state.actualSha256)}"
                            ),
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFE53935)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Button(
                            onClick = {
                                manager.dismissDialog()
                                uriHandler.openUri(state.release.releaseUrl)
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors()
                        ) {
                            Text(tr("浏览器打开", "Browser"))
                        }
                        Button(
                            onClick = { manager.startDownload(state.release) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColorsPrimary()
                        ) {
                            Text(tr("重新下载", "Retry"))
                        }
                    }
                }
            }

            is UpdateDialogState.DownloadFailed -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            manager.dismissDialog()
                            uriHandler.openUri(state.release.releaseUrl)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors()
                    ) {
                        Text(tr("浏览器打开", "Browser"))
                    }
                    Button(
                        onClick = { manager.startDownload(state.release) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColorsPrimary()
                    ) {
                        Text(tr("重试", "Retry"))
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateLinearProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier
) {
    val trackColor = MiuixTheme.colorScheme.secondaryContainer
    val activeColor = MiuixTheme.colorScheme.primary
    if (progress != null) {
        val animated by animateFloatAsState(
            targetValue = progress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 140),
            label = "updateDownloadProgress"
        )
        Canvas(
            modifier = modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(color = trackColor, cornerRadius = radius)
            val fillWidth = (size.width * animated).coerceAtLeast(
                if (animated > 0f) size.height else 0f
            )
            if (fillWidth > 0f) {
                drawRoundRect(
                    color = activeColor,
                    size = Size(fillWidth, size.height),
                    cornerRadius = radius
                )
            }
        }
    } else {
        val transition = rememberInfiniteTransition(label = "updateIndeterminate")
        val sweep by transition.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1150, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "updateIndeterminateSweep"
        )
        Canvas(
            modifier = modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(color = trackColor, cornerRadius = radius)
            val segWidth = size.width * 0.34f
            val left = (size.width * sweep).coerceIn(0f, size.width)
            val right = (size.width * sweep + segWidth).coerceIn(0f, size.width)
            if (right > left) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(left, 0f),
                    size = Size(right - left, size.height),
                    cornerRadius = radius
                )
            }
        }
    }
}
