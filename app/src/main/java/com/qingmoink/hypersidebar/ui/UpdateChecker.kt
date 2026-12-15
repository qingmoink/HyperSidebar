package com.qingmoink.hypersidebar.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

internal sealed class UpdateCheckResult {
    data class Available(val version: String, val releaseUrl: String) : UpdateCheckResult()
    object UpToDate : UpdateCheckResult()
    object NoRelease : UpdateCheckResult()
}

private const val LATEST_RELEASE_URL =
    "https://github.com/qingmoink/HyperSidebar/releases/latest"

internal suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult =
    withContext(Dispatchers.IO) {
        val connection = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("Accept", "text/html,application/xhtml+xml")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 12) HyperSidebar/$currentVersion"
            )
        }
        try {
            when (val code = connection.responseCode) {
                404 -> UpdateCheckResult.NoRelease
                in 200..299 -> {
                    connection.inputStream.bufferedReader().use { it.readText() }
                    val releaseUrl = connection.url.toString()
                    val encodedTag = releaseUrl.substringAfter("/releases/tag/", "")
                        .substringBefore('?')
                        .substringBefore('#')
                    if (encodedTag.isBlank()) return@withContext UpdateCheckResult.NoRelease
                    val latest = URLDecoder.decode(
                        encodedTag,
                        StandardCharsets.UTF_8.name()
                    ).trim().removePrefix("v")
                    if (latest.isBlank() || versionParts(latest).isEmpty()) {
                        throw IOException("Invalid release response")
                    }
                    if (compareVersions(latest, currentVersion) > 0) {
                        UpdateCheckResult.Available(latest, releaseUrl)
                    } else {
                        UpdateCheckResult.UpToDate
                    }
                }
                else -> throw IOException("HTTP $code")
            }
        } finally {
            connection.disconnect()
        }
    }

private fun versionParts(version: String): List<Int> =
    version.trim()
        .removePrefix("v")
        .substringBefore("-")
        .substringBefore("+")
        .split('.')
        .mapNotNull { it.toIntOrNull() }

private fun compareVersions(a: String, b: String): Int {
    val left = versionParts(a)
    val right = versionParts(b)
    for (index in 0 until maxOf(left.size, right.size)) {
        val x = left.getOrElse(index) { 0 }
        val y = right.getOrElse(index) { 0 }
        if (x != y) return x.compareTo(y)
    }
    return 0
}
