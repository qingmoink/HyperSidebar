package com.qingmoink.hypersidebar

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal enum class LogEntryLevel(
    val code: String,
    val label: String,
    val priority: Int
) {
    DEBUG("D", "Debug", 1),
    INFO("I", "Info", 2),
    WARN("W", "Warn", 3),
    ERROR("E", "Error", 4),
    CRASH("C", "Crash", 5);

    companion object {
        fun parse(raw: String?): LogEntryLevel {
            val token = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.code.equals(token, ignoreCase = true) ||
                    it.label.equals(token, ignoreCase = true)
            } ?: INFO
        }
    }
}

internal enum class LogChannel(val fileName: String) {
    APP("app_logs.jsonl"),
    XPOSED("xposed_logs.jsonl")
}

internal data class LogEntry(
    val timestampMs: Long,
    val level: LogEntryLevel,
    val tag: String,
    val message: String
) {
    fun formatTimestamp(): String {
        val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
        return fmt.format(Date(timestampMs))
    }

    fun formatExportLine(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        return "${fmt.format(Date(timestampMs))} [${level.code}/${tag}] $message"
    }

    fun toJsonLine(): String {
        return JSONObject()
            .put("ts", timestampMs)
            .put("lv", level.code)
            .put("tag", tag)
            .put("msg", message)
            .toString()
    }

    companion object {
        fun fromJsonLine(line: String): LogEntry? {
            if (line.isBlank()) return null
            return try {
                val obj = JSONObject(line)
                LogEntry(
                    timestampMs = obj.optLong("ts", 0L),
                    level = LogEntryLevel.parse(obj.optString("lv", "I")),
                    tag = obj.optString("tag", "General").ifBlank { "General" },
                    message = obj.optString("msg", "")
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * Dual-channel structured logger supporting both the companion app process
 * (written directly to filesDir/logs/app_logs.jsonl) and the hooked
 * com.miui.securitycenter process (batched asynchronously over PreviewProvider
 * into filesDir/logs/xposed_logs.jsonl without requiring root or storage perms).
 */
internal object ModuleLogger {
    private const val LOG_DIR = "logs"
    private const val MAX_FILE_BYTES = 1024L * 1024L // 1 MB per channel
    private const val MAX_RETAINED_LINES = 1500
    private const val XPOSED_FLUSH_DELAY_MS = 1200L
    private const val MAX_PENDING_XPOSED_ENTRIES = 250

    private val fileLock = Any()
    private val xposedQueueLock = Any()
    private val pendingXposedLines = ArrayList<String>()
    private var flushTask: ScheduledFuture<*>? = null
    private val ioExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "hgt-logger").apply { isDaemon = true }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var xposedContext: Context? = null

    @Volatile
    var outputLevel: LogOutputLevel = LogOutputLevel.DEFAULT

    @Volatile
    private var crashHandlerInstalled: Boolean = false

    fun initApp(context: Context) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
        val local = appCtx.getSharedPreferences(PreviewProvider.CONFIG_PREFS, Context.MODE_PRIVATE)
        outputLevel = LogOutputLevel.parse(local.getString(ThemePrefs.KEY_LOG_LEVEL, null))
        installAppCrashHandler()
    }

    fun bindXposedContext(context: Context?) {
        val appCtx = context?.applicationContext ?: context ?: return
        val hadContext = xposedContext != null
        xposedContext = appCtx
        if (!hadContext) {
            synchronized(xposedQueueLock) {
                if (pendingXposedLines.isNotEmpty() && flushTask == null) {
                    flushTask = ioExecutor.schedule(
                        { flushXposedQueue() },
                        XPOSED_FLUSH_DELAY_MS,
                        TimeUnit.MILLISECONDS
                    )
                }
            }
        }
    }

    private fun installAppCrashHandler() {
        if (crashHandlerInstalled) return
        synchronized(this) {
            if (crashHandlerInstalled) return
            crashHandlerInstalled = true
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val stack = Log.getStackTraceString(throwable)
                    val msg = "App Crash, thread=${thread.name}\n$stack"
                    val entry = LogEntry(
                        timestampMs = System.currentTimeMillis(),
                        level = LogEntryLevel.CRASH,
                        tag = "Crash",
                        message = msg.trimEnd()
                    )
                    appContext?.let { ctx ->
                        appendLinesDirect(ctx, LogChannel.APP, listOf(entry.toJsonLine()))
                    }
                }
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    fun shouldEmit(level: LogEntryLevel): Boolean {
        if (level == LogEntryLevel.CRASH) return true
        val threshold = outputLevel
        if (threshold == LogOutputLevel.OFF) return false
        return level.priority >= threshold.priority
    }

    fun app(
        level: LogEntryLevel,
        tag: String,
        message: String,
        throwable: Throwable? = null
    ) {
        val fullMsg = formatMessage(message, throwable)
        logToLogcat("HyperSidebar-$tag", level, fullMsg)
        if (!shouldEmit(level)) return
        val ctx = appContext ?: return
        val line = LogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = fullMsg
        ).toJsonLine()
        ioExecutor.execute {
            appendLinesDirect(ctx, LogChannel.APP, listOf(line))
        }
    }

    fun xposed(
        level: LogEntryLevel,
        tag: String,
        message: String,
        throwable: Throwable? = null,
        context: Context? = null
    ) {
        if (context != null) bindXposedContext(context)
        val fullMsg = formatMessage(message, throwable)
        logToLogcat(ThemeEntry.TAG, level, "[$tag] $fullMsg")
        if (!shouldEmit(level)) return
        val line = LogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = fullMsg
        ).toJsonLine()
        val immediate = level == LogEntryLevel.ERROR || level == LogEntryLevel.CRASH
        synchronized(xposedQueueLock) {
            if (pendingXposedLines.size >= MAX_PENDING_XPOSED_ENTRIES) {
                pendingXposedLines.removeAt(0)
            }
            pendingXposedLines.add(line)
            if (immediate) {
                flushTask?.cancel(false)
                flushTask = null
                ioExecutor.execute { flushXposedQueue() }
            } else if (flushTask == null) {
                flushTask = ioExecutor.schedule(
                    { flushXposedQueue() },
                    XPOSED_FLUSH_DELAY_MS,
                    TimeUnit.MILLISECONDS
                )
            }
        }
    }

    fun flushXposedNow() {
        ioExecutor.execute { flushXposedQueue() }
    }

    private fun flushXposedQueue() {
        val ctx = xposedContext ?: run {
            synchronized(xposedQueueLock) {
                flushTask = null
            }
            return
        }
        val batch: ArrayList<String>
        synchronized(xposedQueueLock) {
            flushTask = null
            if (pendingXposedLines.isEmpty()) return
            batch = ArrayList(pendingXposedLines)
            pendingXposedLines.clear()
        }
        try {
            val extras = Bundle().apply {
                putStringArrayList(PreviewProvider.EXTRA_LOG_LINES, batch)
            }
            ctx.contentResolver.call(
                PreviewProvider.CONTENT_URI,
                PreviewProvider.METHOD_APPEND_XPOSED_LOGS,
                null,
                extras
            )
        } catch (_: Throwable) {
            // Companion app or provider unavailable; silently drop to keep host clean.
        }
    }

    fun appendLinesDirect(context: Context, channel: LogChannel, lines: List<String>) {
        if (lines.isEmpty()) return
        synchronized(fileLock) {
            try {
                val file = logFile(context, channel)
                file.parentFile?.mkdirs()
                FileOutputStream(file, true).bufferedWriter(Charsets.UTF_8).use { writer ->
                    for (line in lines) {
                        writer.write(line)
                        writer.newLine()
                    }
                }
                if (file.length() > MAX_FILE_BYTES) {
                    trimLogFileLocked(file)
                }
            } catch (_: Throwable) {
                // Ignore storage write errors so logging never breaks functionality.
            }
        }
    }

    fun readEntries(context: Context, channel: LogChannel): List<LogEntry> {
        synchronized(fileLock) {
            val file = logFile(context, channel)
            if (!file.isFile) return emptyList()
            val list = ArrayList<LogEntry>()
            try {
                file.bufferedReader(Charsets.UTF_8).useLines { seq ->
                    for (line in seq) {
                        LogEntry.fromJsonLine(line)?.let { list.add(it) }
                    }
                }
            } catch (_: Throwable) {
                return emptyList()
            }
            list.reverse() // newest first
            return list
        }
    }

    fun clearChannel(context: Context, channel: LogChannel) {
        synchronized(fileLock) {
            runCatching { logFile(context, channel).delete() }
        }
    }

    fun buildExportText(
        context: Context,
        channel: LogChannel,
        entries: List<LogEntry>
    ): String {
        val sb = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sb.appendLine("=== HyperSidebar Diagnostic Log ===")
        sb.appendLine("Channel: ${if (channel == LogChannel.APP) "App" else "Xposed"}")
        sb.appendLine("Exported: $now")
        sb.appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        sb.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        sb.appendLine("SoC: ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL} / ${Build.HARDWARE}")
        sb.appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        sb.appendLine("Log Level: ${outputLevel.labelName()}")
        sb.appendLine("Entries: ${entries.size}")
        sb.appendLine("===================================")
        sb.appendLine()
        // Export chronologically (oldest -> newest) for easy reading.
        for (entry in entries.asReversed()) {
            sb.appendLine(entry.formatExportLine())
        }
        return sb.toString()
    }

    fun writeShareableLogZip(context: Context): File {
        val dir = File(context.cacheDir, LOG_DIR).apply { mkdirs() }
        // Prune old temporary archives so cache does not grow unbounded.
        val cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(12)
        dir.listFiles()?.forEach { old ->
            if (old.isFile && old.lastModified() < cutoff) {
                runCatching { old.delete() }
            }
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val out = File(dir, "HyperSidebar_logs_$stamp.zip")
        FileOutputStream(out).use { fos ->
            writeLogsZipToStream(context, fos)
        }
        return out
    }

    fun writeLogsZipToStream(context: Context, outputStream: OutputStream) {
        val appEntries = readEntries(context, LogChannel.APP)
        val xposedEntries = readEntries(context, LogChannel.XPOSED)
        val deviceInfo = buildDeviceInfoHeader(appEntries.size, xposedEntries.size)

        ZipOutputStream(outputStream.buffered()).use { zos ->
            zos.putNextEntry(ZipEntry("device_info.txt"))
            zos.write(deviceInfo.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("app_logs.log"))
            zos.write(buildExportText(context, LogChannel.APP, appEntries).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("xposed_logs.log"))
            zos.write(buildExportText(context, LogChannel.XPOSED, xposedEntries).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }

    fun buildGitHubIssueBody(
        context: Context,
        description: String,
        includeLogs: Boolean,
        maxLogChars: Int = 2600
    ): String {
        val securityCenterVersion = runCatching {
            val info = context.packageManager.getPackageInfo("com.miui.securitycenter", 0)
            info.versionName.orEmpty().ifBlank { "unknown" }
        }.getOrDefault("unknown")

        val sb = StringBuilder()
        sb.appendLine("### 问题描述 / Description")
        val trimmedDesc = description.trim()
        if (trimmedDesc.isNotEmpty()) {
            sb.appendLine(trimmedDesc)
        } else {
            sb.appendLine("<!-- 请简要描述复现步骤或异常现象 -->")
        }
        sb.appendLine()
        sb.appendLine("### 设备环境 / Environment")
        sb.appendLine("- **HyperSidebar**: `${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})`")
        sb.appendLine("- **Device**: `${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})`")
        sb.appendLine("- **SoC**: `${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL} / ${Build.HARDWARE}`")
        sb.appendLine("- **Android**: `${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})`")
        sb.appendLine("- **SecurityCenter**: `$securityCenterVersion`")
        sb.appendLine("- **Log Level**: `${outputLevel.labelName()}`")

        if (includeLogs) {
            val xposedEntries = readEntries(context, LogChannel.XPOSED)
            val appEntries = readEntries(context, LogChannel.APP)
            val combined = buildPrioritizedIssueLogSnippet(xposedEntries, appEntries, maxLogChars)
            sb.appendLine()
            sb.appendLine("### 诊断日志摘要 / Diagnostic Logs")
            sb.appendLine("<details>")
            sb.appendLine("<summary>展开日志 (Xposed: ${xposedEntries.size}, App: ${appEntries.size})</summary>")
            sb.appendLine()
            sb.appendLine("```text")
            if (combined.isNotEmpty()) {
                sb.appendLine(combined)
            } else {
                sb.appendLine("(暂无日志记录，可在设置 → 故障排查中开启一般日志并复现一次后导出完整 .zip 附在下方)")
            }
            sb.appendLine("```")
            sb.appendLine("</details>")
        }
        return sb.toString().trimEnd()
    }

    private fun buildPrioritizedIssueLogSnippet(
        xposedEntries: List<LogEntry>,
        appEntries: List<LogEntry>,
        maxChars: Int
    ): String {
        val tagged = ArrayList<Pair<String, LogEntry>>(xposedEntries.size + appEntries.size)
        for (e in xposedEntries) tagged.add("Xposed" to e)
        for (e in appEntries) tagged.add("App" to e)
        if (tagged.isEmpty()) return ""

        // Prioritize crashes/errors/warnings (which hold GPU/Fan/Thermal/Battery/CPU snapshots),
        // then fill remaining budget with newest info/debug entries.
        val critical = tagged.filter { it.second.level.priority >= LogEntryLevel.WARN.priority }
            .sortedByDescending { it.second.timestampMs }
        val normal = tagged.filter { it.second.level.priority < LogEntryLevel.WARN.priority }
            .sortedByDescending { it.second.timestampMs }

        val selected = ArrayList<String>()
        var used = 0
        fun appendAll(source: List<Pair<String, LogEntry>>) {
            for ((ch, entry) in source) {
                val line = "[$ch] ${entry.formatExportLine()}"
                val clipped = if (line.length > 650) line.take(647) + "..." else line
                if (used + clipped.length + 1 > maxChars) {
                    if (selected.isEmpty()) {
                        selected.add(clipped.take(maxChars))
                    }
                    return
                }
                selected.add(clipped)
                used += clipped.length + 1
            }
        }
        appendAll(critical)
        appendAll(normal)
        return selected.joinToString("\n")
    }

    private fun buildDeviceInfoHeader(appCount: Int, xposedCount: Int): String {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return buildString {
            appendLine("=== HyperSidebar Diagnostic Bundle ===")
            appendLine("Exported: $now")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("Brand/Board: ${Build.BRAND} / ${Build.BOARD}")
            appendLine("SoC: ${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL} / ${Build.HARDWARE}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Build: ${Build.DISPLAY}")
            appendLine("Log Level: ${outputLevel.labelName()}")
            appendLine("App Log Entries: $appCount")
            appendLine("Xposed Log Entries: $xposedCount")
            appendLine("======================================")
        }
    }

    private fun trimLogFileLocked(file: File) {
        try {
            val all = file.readLines(Charsets.UTF_8)
            val kept = if (all.size > MAX_RETAINED_LINES) {
                all.takeLast(MAX_RETAINED_LINES)
            } else {
                all
            }
            file.writeText(kept.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        } catch (_: Throwable) {
            // Ignore trim errors.
        }
    }

    private fun logFile(context: Context, channel: LogChannel): File {
        return File(File(context.filesDir, LOG_DIR), channel.fileName)
    }

    private fun formatMessage(message: String, throwable: Throwable?): String {
        return if (throwable == null) {
            message
        } else {
            val trace = Log.getStackTraceString(throwable).trimEnd()
            if (message.isBlank()) trace else "$message\n$trace"
        }
    }

    private fun logToLogcat(tag: String, level: LogEntryLevel, msg: String) {
        when (level) {
            LogEntryLevel.DEBUG -> Log.d(tag, msg)
            LogEntryLevel.INFO -> Log.i(tag, msg)
            LogEntryLevel.WARN -> Log.w(tag, msg)
            LogEntryLevel.ERROR, LogEntryLevel.CRASH -> Log.e(tag, msg)
        }
    }

    private fun LogOutputLevel.labelName(): String = when (this) {
        LogOutputLevel.NORMAL -> "Normal"
        LogOutputLevel.OFF -> "Disabled"
    }
}
