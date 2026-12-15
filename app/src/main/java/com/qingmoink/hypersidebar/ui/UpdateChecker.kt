package com.qingmoink.hypersidebar.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal sealed class UpdateCheckResult {
    data class Available(val version: String, val releaseUrl: String) : UpdateCheckResult()
    object UpToDate : UpdateCheckResult()
    object NoRelease : UpdateCheckResult()
}

private const val RELEASES_API =
    "https://api.github.com/repos/qingmoink/HyperSidebar/releases/latest"

internal suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult =
    withContext(Dispatchers.IO) {
        val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "HyperSidebar/$currentVersion")
        }
        try {
            when (val code = connection.responseCode) {
                404 -> UpdateCheckResult.NoRelease
                in 200..299 -> {
                    val json = JSONObject(
                        connection.inputStream.bufferedReader().use { it.readText() }
                    )
                    val latest = json.optString("tag_name").trim().removePrefix("v")
                    val releaseUrl = json.optString("html_url").trim()
                    if (
                        latest.isBlank() ||
                        releaseUrl.isBlank() ||
                        versionParts(latest).isEmpty()
                    ) {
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
