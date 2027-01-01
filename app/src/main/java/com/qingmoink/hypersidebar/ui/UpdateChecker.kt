package com.qingmoink.hypersidebar.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext

internal data class UpdateReleaseInfo(
    val version: String,
    val tagName: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val apkFileName: String?,
    val expectedSha256: String?,
    val assetSizeBytes: Long,
    val sizeLabel: String?,
    val releaseNotes: String?
)

internal sealed class UpdateCheckResult {
    data class Available(val release: UpdateReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult()
    object NoRelease : UpdateCheckResult()
}

internal sealed class UpdateDownloadEvent {
    data class Progress(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long
    ) : UpdateDownloadEvent()

    object Verifying : UpdateDownloadEvent()

    data class Verified(
        val apkFile: File,
        val actualSha256: String,
        val hashVerified: Boolean
    ) : UpdateDownloadEvent()

    data class HashMismatch(
        val expectedSha256: String,
        val actualSha256: String
    ) : UpdateDownloadEvent()

    data class Failed(val message: String) : UpdateDownloadEvent()
}

private const val GITHUB_REPO = "qingmoink/HyperSidebar"
private const val LATEST_RELEASE_URL = "https://github.com/$GITHUB_REPO/releases/latest"
private const val EXPANDED_ASSETS_URL_PREFIX =
    "https://github.com/$GITHUB_REPO/releases/expanded_assets/"
private const val API_LATEST_RELEASE_URL =
    "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
private const val UPDATES_CACHE_DIR = "updates"

private val SHA256_PREFIXED_REGEX = Regex("""sha256:([0-9a-fA-F]{64})""", RegexOption.IGNORE_CASE)
private val SHA256_PLAIN_REGEX = Regex("""\b([0-9a-fA-F]{64})\b""")
private val LI_BLOCK_REGEX = Regex("""<li\b[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
private val HREF_REGEX = Regex("""href="([^"]+)"""")
private val SIZE_LABEL_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(KB|MB|GB|Bytes)\b""", RegexOption.IGNORE_CASE)
private val MARKDOWN_BODY_START_REGEX =
    Regex("""<div\b[^>]*class="[^"]*\bmarkdown-body\b[^"]*"[^>]*>""", RegexOption.IGNORE_CASE)
private val DIV_TAG_REGEX = Regex("""</?div\b[^>]*>""", RegexOption.IGNORE_CASE)
private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

internal suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult =
    withContext(Dispatchers.IO) {
        val webResult = runCatching { fetchLatestFromWeb(currentVersion) }
        val webValue = webResult.getOrNull()
        if (webValue != null) {
            if (webValue !is UpdateCheckResult.Available) {
                return@withContext webValue
            }
            val release = webValue.release
            if (release.apkUrl != null && release.expectedSha256 != null) {
                return@withContext webValue
            }
            val apiFallback = runCatching { fetchLatestFromApi(currentVersion) }.getOrNull()
            val apiRelease = (apiFallback as? UpdateCheckResult.Available)?.release
            if (apiRelease != null && apiRelease.version == release.version) {
                return@withContext UpdateCheckResult.Available(
                    release.copy(
                        apkUrl = release.apkUrl ?: apiRelease.apkUrl,
                        apkFileName = release.apkFileName ?: apiRelease.apkFileName,
                        expectedSha256 = release.expectedSha256 ?: apiRelease.expectedSha256,
                        assetSizeBytes = if (release.assetSizeBytes > 0L) {
                            release.assetSizeBytes
                        } else {
                            apiRelease.assetSizeBytes
                        },
                        sizeLabel = release.sizeLabel ?: apiRelease.sizeLabel,
                        releaseNotes = release.releaseNotes ?: apiRelease.releaseNotes
                    )
                )
            }
            return@withContext webValue
        }

        val apiResult = runCatching { fetchLatestFromApi(currentVersion) }
        apiResult.getOrNull()?.let { return@withContext it }
        throw webResult.exceptionOrNull()
            ?: apiResult.exceptionOrNull()
            ?: IOException("Failed to check for updates")
    }

private fun fetchLatestFromWeb(currentVersion: String): UpdateCheckResult {
    val connection = openConnection(
        url = LATEST_RELEASE_URL,
        accept = "text/html,application/xhtml+xml",
        userAgent = "Mozilla/5.0 (Linux; Android 14) HyperSidebar/$currentVersion",
        connectTimeoutMs = 10_000,
        readTimeoutMs = 12_000
    )
    val finalUrl: String
    val html: String
    try {
        when (val code = connection.responseCode) {
            404 -> return UpdateCheckResult.NoRelease
            in 200..299 -> {
                html = connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use {
                    it.readText()
                }
                finalUrl = connection.url.toString()
            }
            else -> throw IOException("HTTP $code")
        }
    } finally {
        connection.disconnect()
    }

    val encodedTag = finalUrl.substringAfter("/releases/tag/", "")
        .substringBefore('?')
        .substringBefore('#')
    if (encodedTag.isBlank()) return UpdateCheckResult.NoRelease

    val tagName = URLDecoder.decode(encodedTag, StandardCharsets.UTF_8.name()).trim()
    val latest = normalizeVersion(tagName)
    if (latest.isBlank() || versionParts(latest).isEmpty()) {
        throw IOException("Invalid release response")
    }
    if (compareVersions(latest, currentVersion) <= 0) {
        return UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestVersion = latest)
    }

    val releaseNotes = extractReleaseNotesFromHtml(html)
    val parsedAssets = runCatching {
        fetchExpandedAssets(tagName, currentVersion)
    }.getOrNull()

    val expectedHash = parsedAssets?.expectedSha256
        ?: extractSha256FromText(releaseNotes)

    return UpdateCheckResult.Available(
        UpdateReleaseInfo(
            version = latest,
            tagName = tagName,
            releaseUrl = finalUrl,
            apkUrl = parsedAssets?.apkUrl,
            apkFileName = parsedAssets?.apkFileName,
            expectedSha256 = expectedHash,
            assetSizeBytes = parsedAssets?.assetSizeBytes ?: -1L,
            sizeLabel = parsedAssets?.sizeLabel,
            releaseNotes = releaseNotes
        )
    )
}

private data class ParsedReleaseAssets(
    val apkUrl: String?,
    val apkFileName: String?,
    val expectedSha256: String?,
    val assetSizeBytes: Long,
    val sizeLabel: String?
)

private fun fetchExpandedAssets(tagName: String, currentVersion: String): ParsedReleaseAssets {
    val encoded = URLEncoder.encode(tagName, StandardCharsets.UTF_8.name()).replace("+", "%20")
    val url = "$EXPANDED_ASSETS_URL_PREFIX$encoded"
    val connection = openConnection(
        url = url,
        accept = "text/html,application/xhtml+xml",
        userAgent = "Mozilla/5.0 (Linux; Android 14) HyperSidebar/$currentVersion",
        connectTimeoutMs = 10_000,
        readTimeoutMs = 12_000
    )
    val html = try {
        if (connection.responseCode !in 200..299) {
            throw IOException("HTTP ${connection.responseCode}")
        }
        connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } finally {
        connection.disconnect()
    }

    data class AssetCandidate(
        val url: String,
        val fileName: String,
        val sha256: String?,
        val sizeBytes: Long,
        val sizeLabel: String?
    )

    val apkCandidates = mutableListOf<AssetCandidate>()
    var sidecarHashUrl: String? = null

    for (match in LI_BLOCK_REGEX.findAll(html)) {
        val block = match.groupValues[1]
        val href = HREF_REGEX.find(block)?.groupValues?.getOrNull(1) ?: continue
        if (!href.contains("/releases/download/")) continue
        val fullUrl = if (href.startsWith("http")) href else "https://github.com$href"
        val rawName = href.substringAfterLast('/').substringBefore('?')
        val fileName = URLDecoder.decode(rawName, StandardCharsets.UTF_8.name())
        val lower = fileName.lowercase(Locale.US)

        if (lower.endsWith(".apk")) {
            val inlineSha = SHA256_PREFIXED_REGEX.find(block)
                ?.groupValues?.getOrNull(1)
                ?.lowercase(Locale.US)
            val sizeMatch = SIZE_LABEL_REGEX.find(block)
            val sizeLabel = sizeMatch?.value
            val sizeBytes = sizeMatch?.let { parseSizeLabelToBytes(it.groupValues[1], it.groupValues[2]) }
                ?: -1L
            apkCandidates += AssetCandidate(
                url = fullUrl,
                fileName = fileName,
                sha256 = inlineSha,
                sizeBytes = sizeBytes,
                sizeLabel = sizeLabel
            )
        } else if (
            sidecarHashUrl == null &&
            (lower.endsWith(".sha256") || lower.endsWith(".sha256sum") || lower.contains("sha256"))
        ) {
            sidecarHashUrl = fullUrl
        }
    }

    val chosen = apkCandidates.firstOrNull { !it.fileName.contains("debug", ignoreCase = true) }
        ?: apkCandidates.firstOrNull()

    val sha256 = chosen?.sha256 ?: sidecarHashUrl?.let { hashUrl ->
        runCatching { fetchSidecarSha256(hashUrl, chosen?.fileName, currentVersion) }.getOrNull()
    }

    return ParsedReleaseAssets(
        apkUrl = chosen?.url,
        apkFileName = chosen?.fileName,
        expectedSha256 = sha256,
        assetSizeBytes = chosen?.sizeBytes ?: -1L,
        sizeLabel = chosen?.sizeLabel
    )
}

private fun fetchSidecarSha256(
    hashUrl: String,
    apkFileName: String?,
    currentVersion: String
): String? {
    val connection = openFollowingRedirects(
        initialUrl = hashUrl,
        accept = "text/plain,*/*",
        userAgent = "HyperSidebar/$currentVersion",
        connectTimeoutMs = 10_000,
        readTimeoutMs = 10_000
    )
    val content = try {
        if (connection.responseCode !in 200..299) return null
        connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } finally {
        connection.disconnect()
    }
    if (!apkFileName.isNullOrBlank()) {
        val matchingLine = content.lineSequence().firstOrNull { it.contains(apkFileName, ignoreCase = true) }
        if (matchingLine != null) {
            SHA256_PLAIN_REGEX.find(matchingLine)?.groupValues?.getOrNull(1)?.let {
                return it.lowercase(Locale.US)
            }
        }
    }
    return SHA256_PLAIN_REGEX.find(content)?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
}

private fun fetchLatestFromApi(currentVersion: String): UpdateCheckResult {
    val connection = openConnection(
        url = API_LATEST_RELEASE_URL,
        accept = "application/vnd.github+json",
        userAgent = "HyperSidebar/$currentVersion",
        connectTimeoutMs = 10_000,
        readTimeoutMs = 12_000
    )
    val bodyText = try {
        when (val code = connection.responseCode) {
            404 -> return UpdateCheckResult.NoRelease
            in 200..299 -> connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use {
                it.readText()
            }
            else -> throw IOException("GitHub API HTTP $code")
        }
    } finally {
        connection.disconnect()
    }

    val json = JSONObject(bodyText)
    val tagName = json.optString("tag_name").trim()
    val releaseUrl = json.optString("html_url").trim().ifBlank { LATEST_RELEASE_URL }
    val latest = normalizeVersion(tagName)
    if (latest.isBlank() || versionParts(latest).isEmpty()) {
        throw IOException("Invalid GitHub API release tag")
    }
    if (compareVersions(latest, currentVersion) <= 0) {
        return UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestVersion = latest)
    }

    val notes = json.optString("body").trim().takeIf { it.isNotBlank() }
    val assets = json.optJSONArray("assets")
    var apkUrl: String? = null
    var apkFileName: String? = null
    var expectedSha256: String? = null
    var assetSize = -1L
    var sidecarUrl: String? = null

    if (assets != null) {
        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val dlUrl = item.optString("browser_download_url").trim()
            if (name.isBlank() || dlUrl.isBlank()) continue
            val lower = name.lowercase(Locale.US)
            if (lower.endsWith(".apk")) {
                val isDebug = lower.contains("debug")
                if (apkUrl == null || (!isDebug && apkFileName?.contains("debug", ignoreCase = true) == true)) {
                    apkUrl = dlUrl
                    apkFileName = name
                    assetSize = item.optLong("size", -1L)
                    val digest = item.optString("digest").trim()
                    expectedSha256 = SHA256_PREFIXED_REGEX.find(digest)
                        ?.groupValues?.getOrNull(1)
                        ?.lowercase(Locale.US)
                }
            } else if (
                sidecarUrl == null &&
                (lower.endsWith(".sha256") || lower.endsWith(".sha256sum") || lower.contains("sha256"))
            ) {
                sidecarUrl = dlUrl
            }
        }
    }

    if (expectedSha256 == null && sidecarUrl != null) {
        expectedSha256 = runCatching {
            fetchSidecarSha256(sidecarUrl, apkFileName, currentVersion)
        }.getOrNull()
    }
    if (expectedSha256 == null) {
        expectedSha256 = extractSha256FromText(notes)
    }

    return UpdateCheckResult.Available(
        UpdateReleaseInfo(
            version = latest,
            tagName = tagName,
            releaseUrl = releaseUrl,
            apkUrl = apkUrl,
            apkFileName = apkFileName,
            expectedSha256 = expectedSha256,
            assetSizeBytes = assetSize,
            sizeLabel = assetSize.takeIf { it > 0L }?.let(::formatBytes),
            releaseNotes = notes
        )
    )
}

internal suspend fun downloadAndVerifyUpdate(
    context: Context,
    release: UpdateReleaseInfo,
    onEvent: suspend (UpdateDownloadEvent) -> Unit
) = withContext(Dispatchers.IO) {
    val apkUrl = release.apkUrl
    if (apkUrl.isNullOrBlank()) {
        onEvent(UpdateDownloadEvent.Failed("未找到 APK 安装包下载链接"))
        return@withContext
    }

    val updatesDir = File(context.cacheDir, UPDATES_CACHE_DIR).apply { mkdirs() }
    val safeName = sanitizeApkFileName(
        release.apkFileName ?: "HyperSidebar-${release.version}.apk"
    )
    val targetFile = File(updatesDir, safeName)
    val partFile = File(updatesDir, "$safeName.part")

    // Reuse already-downloaded APK if its SHA-256 already matches the official release hash
    val expectedHash = release.expectedSha256?.lowercase(Locale.US)
    if (targetFile.isFile && targetFile.length() > 0L && expectedHash != null) {
        onEvent(UpdateDownloadEvent.Verifying)
        val cachedSha = runCatching { computeFileSha256(targetFile) }.getOrNull()
        if (cachedSha != null &&
            cachedSha.equals(expectedHash, ignoreCase = true) &&
            isValidPackageArchive(context, targetFile)
        ) {
            onEvent(
                UpdateDownloadEvent.Verified(
                    apkFile = targetFile,
                    actualSha256 = cachedSha,
                    hashVerified = true
                )
            )
            return@withContext
        }
        targetFile.delete()
    }

    // Clean stale update files before downloading
    updatesDir.listFiles()?.forEach { file ->
        if (file.name != safeName && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
            file.delete()
        }
    }
    if (partFile.exists()) partFile.delete()

    var connection: HttpURLConnection? = null
    try {
        connection = openFollowingRedirects(
            initialUrl = apkUrl,
            accept = "*/*",
            userAgent = "HyperSidebar/${release.version}",
            connectTimeoutMs = 15_000,
            readTimeoutMs = 30_000
        )
        val responseCode = connection.responseCode
        if (responseCode !in 200..299) {
            throw IOException("HTTP $responseCode")
        }

        val contentLength = connection.contentLengthLong
        val totalBytes = if (contentLength > 0L) contentLength else release.assetSizeBytes
        onEvent(
            UpdateDownloadEvent.Progress(
                downloadedBytes = 0L,
                totalBytes = totalBytes,
                speedBytesPerSec = 0L
            )
        )

        var downloaded = 0L
        val buffer = ByteArray(16 * 1024)
        var lastEmitTime = System.currentTimeMillis()
        var lastSpeedTime = lastEmitTime
        var lastSpeedBytes = 0L
        var smoothedSpeed = 0L

        connection.inputStream.use { input ->
            FileOutputStream(partFile).use { output ->
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    downloaded += read

                    val now = System.currentTimeMillis()
                    val speedElapsed = now - lastSpeedTime
                    if (speedElapsed >= 300L) {
                        val instantSpeed = ((downloaded - lastSpeedBytes) * 1000L) / speedElapsed
                        smoothedSpeed = if (smoothedSpeed == 0L) {
                            instantSpeed
                        } else {
                            (smoothedSpeed * 6 + instantSpeed * 4) / 10
                        }
                        lastSpeedTime = now
                        lastSpeedBytes = downloaded
                    }
                    if (now - lastEmitTime >= 80L) {
                        lastEmitTime = now
                        onEvent(
                            UpdateDownloadEvent.Progress(
                                downloadedBytes = downloaded,
                                totalBytes = totalBytes,
                                speedBytesPerSec = smoothedSpeed
                            )
                        )
                    }
                }
                output.flush()
            }
        }

        if (downloaded <= 0L) {
            throw IOException("Empty download")
        }
        if (contentLength > 0L && downloaded != contentLength) {
            throw IOException("Incomplete download ($downloaded / $contentLength)")
        }

        onEvent(
            UpdateDownloadEvent.Progress(
                downloadedBytes = downloaded,
                totalBytes = if (totalBytes > 0L) totalBytes else downloaded,
                speedBytesPerSec = smoothedSpeed
            )
        )

        if (targetFile.exists()) targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }

        coroutineContext.ensureActive()
        onEvent(UpdateDownloadEvent.Verifying)

        val actualSha256 = computeFileSha256(targetFile)
        if (expectedHash != null && !actualSha256.equals(expectedHash, ignoreCase = true)) {
            targetFile.delete()
            onEvent(
                UpdateDownloadEvent.HashMismatch(
                    expectedSha256 = expectedHash,
                    actualSha256 = actualSha256
                )
            )
            return@withContext
        }

        if (!isValidPackageArchive(context, targetFile)) {
            targetFile.delete()
            onEvent(UpdateDownloadEvent.Failed("安装包结构异常或包名不匹配"))
            return@withContext
        }

        onEvent(
            UpdateDownloadEvent.Verified(
                apkFile = targetFile,
                actualSha256 = actualSha256,
                hashVerified = expectedHash != null
            )
        )
    } catch (ce: CancellationException) {
        partFile.delete()
        throw ce
    } catch (t: Throwable) {
        partFile.delete()
        onEvent(UpdateDownloadEvent.Failed(t.message ?: t.javaClass.simpleName))
    } finally {
        connection?.disconnect()
    }
}

internal fun canInstallPackages(context: Context): Boolean =
    context.packageManager.canRequestPackageInstalls()

internal fun createInstallApkIntent(context: Context, apkFile: File): Intent {
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        apkFile
    )
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

internal fun createUnknownAppSourcesIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}")
    )

internal fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "--"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

internal fun shortSha256(hash: String): String {
    val clean = hash.trim().lowercase(Locale.US)
    return if (clean.length > 20) "${clean.take(12)}…${clean.takeLast(8)}" else clean
}

private fun computeFileSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(16 * 1024)
    FileInputStream(file).use { input ->
        while (true) {
            val read = input.read(buf)
            if (read == -1) break
            digest.update(buf, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
}

private fun isValidPackageArchive(context: Context, apkFile: File): Boolean {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageArchiveInfo(
            apkFile.absolutePath,
            android.content.pm.PackageManager.PackageInfoFlags.of(0)
        )
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
    } ?: return false
    return info.packageName == context.packageName
}

private fun sanitizeApkFileName(name: String): String {
    val cleaned = name.replace(Regex("""[^a-zA-Z0-9._-]"""), "_").trim('_')
    return if (cleaned.lowercase(Locale.US).endsWith(".apk")) cleaned else "$cleaned.apk"
}

private fun openConnection(
    url: String,
    accept: String,
    userAgent: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int
): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        requestMethod = "GET"
        instanceFollowRedirects = true
        useCaches = false
        setRequestProperty("Accept", accept)
        setRequestProperty("User-Agent", userAgent)
    }

private fun openFollowingRedirects(
    initialUrl: String,
    accept: String,
    userAgent: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    maxRedirects: Int = 10
): HttpURLConnection {
    var currentUrl = initialUrl
    repeat(maxRedirects) {
        val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            requestMethod = "GET"
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", accept)
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("User-Agent", userAgent)
        }
        val code = conn.responseCode
        if (code == HttpURLConnection.HTTP_MOVED_PERM ||
            code == HttpURLConnection.HTTP_MOVED_TEMP ||
            code == HttpURLConnection.HTTP_SEE_OTHER ||
            code == 307 ||
            code == 308
        ) {
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (location.isNullOrBlank()) {
                throw IOException("Redirect without Location (HTTP $code)")
            }
            currentUrl = URL(URL(currentUrl), location).toString()
        } else {
            return conn
        }
    }
    throw IOException("Too many redirects")
}

private fun extractReleaseNotesFromHtml(html: String): String? {
    val startMatch = MARKDOWN_BODY_START_REGEX.find(html) ?: return null
    val contentStart = startMatch.range.last + 1
    var depth = 1
    var endIndex = -1
    for (tag in DIV_TAG_REGEX.findAll(html, contentStart)) {
        if (tag.value.startsWith("</", ignoreCase = true)) {
            depth--
            if (depth == 0) {
                endIndex = tag.range.first
                break
            }
        } else {
            depth++
        }
    }
    if (endIndex <= contentStart) return null
    val rawHtml = html.substring(contentStart, endIndex)
    val text = rawHtml
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""</(?:p|h[1-6]|div)>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE), "• ")
        .replace(Regex("""</li>""", RegexOption.IGNORE_CASE), "\n")
        .replace(HTML_TAG_REGEX, "")
        .let(::decodeHtmlEntities)
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
    return text.takeIf { it.isNotBlank() }
}

private fun decodeHtmlEntities(input: String): String =
    input
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")

private fun extractSha256FromText(text: String?): String? {
    if (text.isNullOrBlank()) return null
    SHA256_PREFIXED_REGEX.find(text)?.groupValues?.getOrNull(1)?.let {
        return it.lowercase(Locale.US)
    }
    return null
}

private fun parseSizeLabelToBytes(numberStr: String, unit: String): Long {
    val value = numberStr.toDoubleOrNull() ?: return -1L
    val multiplier = when (unit.uppercase(Locale.US)) {
        "BYTES" -> 1.0
        "KB" -> 1024.0
        "MB" -> 1024.0 * 1024.0
        "GB" -> 1024.0 * 1024.0 * 1024.0
        else -> return -1L
    }
    return (value * multiplier).toLong()
}

private fun normalizeVersion(tag: String): String =
    tag.trim().removePrefix("v").removePrefix("V")

private fun versionParts(version: String): List<Int> =
    normalizeVersion(version)
        .substringBefore("-")
        .substringBefore("+")
        .split('.')
        .mapNotNull { it.toIntOrNull() }

private fun preReleaseTag(version: String): String? =
    normalizeVersion(version)
        .substringBefore("+")
        .substringAfter("-", "")
        .trim()
        .takeIf { it.isNotEmpty() }

private fun compareVersions(a: String, b: String): Int {
    val left = versionParts(a)
    val right = versionParts(b)
    for (index in 0 until maxOf(left.size, right.size)) {
        val x = left.getOrElse(index) { 0 }
        val y = right.getOrElse(index) { 0 }
        if (x != y) return x.compareTo(y)
    }
    val leftPre = preReleaseTag(a)
    val rightPre = preReleaseTag(b)
    return when {
        leftPre == null && rightPre == null -> 0
        leftPre == null && rightPre != null -> 1
        leftPre != null && rightPre == null -> -1
        else -> leftPre!!.compareTo(rightPre!!, ignoreCase = true)
    }
}
