package com.qingmoink.hypersidebar

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * On-demand Root GPU utilization reader hosted inside the companion app process
 * (`PreviewProvider`), used strictly as a fallback when `com.miui.securitycenter`
 * cannot read any non-root GPU node (e.g. MediaTek MT6991 / Android 17 where
 * SELinux blocks `system_app` from `/sys/module/ged`, `/sys/kernel/ged`,
 * `/proc/ged`, and `/proc/gpufreqv2`).
 *
 * Design goals:
 * - Zero background overhead: a single persistent `su` shell is opened only while
 *   GPU polls are actively arriving and is automatically closed after 6 seconds
 *   of inactivity (when the game sidebar closes).
 * - Zero per-poll process forks: once a single-line node is locked, reads use
 *   shell built-in `read -r` + `printf` over the open pipe (< 1 ms).
 * - Never spams Root prompts: if `su` is unavailable, denied, or times out,
 *   marks itself unavailable for a cooldown window and returns a concise
 *   diagnostic string.
 */
internal object RootGpuReader {
    private const val TAG = "HGT-RootGpu"
    private const val IDLE_CLOSE_MS = 6_000L
    private const val PROBE_TIMEOUT_MS = 2_500L
    private const val READ_TIMEOUT_MS = 1_200L
    private const val DENY_COOLDOWN_MS = 5 * 60_000L

    private enum class ParseKind {
        PERCENT,
        MULTI_COLUMN,
        INTERVAL,
        STATUS_TEXT
    }

    private data class Candidate(
        val path: String,
        val kind: ParseKind,
        val multiLine: Boolean = false
    )

    private val candidates = listOf(
        // MediaTek Dimensity (MT689x / MT698x / MT6991) GED & gpufreqv2
        Candidate("/sys/kernel/ged/hal/gpu_utilization", ParseKind.MULTI_COLUMN),
        Candidate("/sys/module/ged/parameters/gpu_loading", ParseKind.PERCENT),
        Candidate("/proc/ged/hal/gpu_utilization", ParseKind.MULTI_COLUMN),
        Candidate("/sys/kernel/debug/ged/hal/gpu_utilization", ParseKind.MULTI_COLUMN),
        Candidate("/proc/gpufreqv2/loading", ParseKind.MULTI_COLUMN),
        Candidate("/proc/gpufreqv2/gpufreq_status", ParseKind.STATUS_TEXT, multiLine = true),
        Candidate("/proc/mali/utilization", ParseKind.MULTI_COLUMN),
        // Locked-down Qualcomm / Mali fallbacks
        Candidate("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage", ParseKind.PERCENT),
        Candidate("/sys/class/kgsl/kgsl-3d0/gpubusy", ParseKind.INTERVAL),
        Candidate("/sys/kernel/gpu/gpu_busy", ParseKind.PERCENT),
        Candidate("/sys/class/misc/mali0/device/utilization", ParseKind.MULTI_COLUMN)
    )

    private val lock = Any()
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "HGT-RootGpuIO").apply { isDaemon = true }
    }
    private val idleScheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "HGT-RootGpuIdle").apply { isDaemon = true }
    }

    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private var idleTask: ScheduledFuture<*>? = null
    private var seq: Long = 0L

    @Volatile
    private var lockedCandidate: Candidate? = null

    @Volatile
    private var cooldownUntilMs: Long = 0L

    @Volatile
    private var permanentNoNode: Boolean = false

    @Volatile
    private var lastDiag: String? = null

    fun readGpuBundle(): Bundle {
        synchronized(lock) {
            val now = SystemClock.elapsedRealtime()
            if (permanentNoNode) {
                return failureBundle(lastDiag ?: "root:no_node", permanent = true)
            }
            if (now < cooldownUntilMs) {
                return failureBundle(lastDiag ?: "root:denied_cooldown", permanent = true)
            }

            if (!ensureShellLocked()) {
                cooldownUntilMs = now + DENY_COOLDOWN_MS
                return failureBundle(lastDiag ?: "root:shell_failed", permanent = true)
            }

            scheduleIdleCloseLocked()

            lockedCandidate?.let { locked ->
                val raw = readPathLocked(locked, READ_TIMEOUT_MS)
                if (raw != null) {
                    val value = parseValue(locked.kind, raw)
                    if (value != null) {
                        return successBundle(value, locked.path)
                    }
                }
                // Re-probe once if locked node disappeared or shell reset
                lockedCandidate = null
            }

            var zeroMatch: Pair<Candidate, Double>? = null
            val notes = ArrayList<String>()
            for (cand in candidates) {
                val raw = readPathLocked(cand, PROBE_TIMEOUT_MS) ?: continue
                val value = parseValue(cand.kind, raw)
                if (value == null) {
                    notes.add("${cand.path}:unparsed='${raw.trim().take(36)}'")
                    continue
                }
                if (value > 0.0) {
                    lockedCandidate = cand
                    lastDiag = "ok:${cand.path}=$value"
                    return successBundle(value, cand.path)
                }
                if (zeroMatch == null) {
                    zeroMatch = cand to value
                }
            }

            if (zeroMatch != null) {
                // Keep probing next tick until non-zero, or lock after idle
                lastDiag = "ok_zero:${zeroMatch.first.path}=0"
                return successBundle(zeroMatch.second, zeroMatch.first.path)
            }

            // No known candidate matched even with root: collect one-shot root snapshot
            val rootSnapshot = collectRootDiagnosticLocked()
            val diag = buildString {
                append("root:no_node")
                if (notes.isNotEmpty()) append(" | notes=").append(notes.take(8).joinToString("; "))
                if (rootSnapshot.isNotEmpty()) append("\n").append(rootSnapshot)
            }
            lastDiag = diag
            permanentNoNode = true
            closeShellLocked()
            return failureBundle(diag, permanent = true)
        }
    }

    private fun ensureShellLocked(): Boolean {
        val current = process
        if (current != null && runCatching { current.isAlive }.getOrDefault(false) && writer != null && reader != null) {
            return true
        }
        closeShellLocked()
        return try {
            val proc = ProcessBuilder("su")
                .redirectErrorStream(true)
                .start()
            val w = BufferedWriter(OutputStreamWriter(proc.outputStream))
            val r = BufferedReader(InputStreamReader(proc.inputStream))
            process = proc
            writer = w
            reader = r

            val idOut = execCommandLocked("id -u", PROBE_TIMEOUT_MS)
            if (idOut == null) {
                lastDiag = "root:timeout_or_denied"
                closeShellLocked()
                false
            } else if (idOut.trim() != "0") {
                lastDiag = "root:non_root_uid=${idOut.trim().take(24)}"
                closeShellLocked()
                false
            } else {
                true
            }
        } catch (t: Throwable) {
            lastDiag = "root:spawn_err:${t.javaClass.simpleName}"
            closeShellLocked()
            false
        }
    }

    private fun readPathLocked(candidate: Candidate, timeoutMs: Long): String? {
        val escaped = candidate.path.replace("'", "'\\''")
        val cmd = if (candidate.multiLine) {
            "if [ -r '$escaped' ]; then echo '__HGT_OK__'; cat '$escaped' 2>/dev/null; else echo '__HGT_MISS__'; fi"
        } else {
            "if read -r _v < '$escaped' 2>/dev/null; then printf '__HGT_OK__\\n%s\\n' \"\$_v\"; else echo '__HGT_MISS__'; fi"
        }
        val out = execCommandLocked(cmd, timeoutMs) ?: return null
        val lines = out.lines()
        val okIdx = lines.indexOfFirst { it == "__HGT_OK__" }
        if (okIdx < 0) return null
        return lines.drop(okIdx + 1).joinToString("\n").trim()
    }

    private fun collectRootDiagnosticLocked(): String {
        val cmd = """
            for d in /sys/module/ged/parameters /sys/kernel/ged/hal /proc/ged/hal /proc/gpufreqv2 /proc/gpufreq /sys/devices/platform/gpufreq-wrapper; do
              if [ -d "${'$'}d" ]; then
                printf 'rootDir:%s=' "${'$'}d"
                ls "${'$'}d" 2>/dev/null | head -n 20 | tr '\n' ','
                printf '\n'
              fi
            done
            if [ -r /proc/gpufreqv2/gpufreq_status ]; then
              echo 'gpufreq_status:'
              head -n 20 /proc/gpufreqv2/gpufreq_status 2>/dev/null
            fi
        """.trimIndent()
        return execCommandLocked(cmd, PROBE_TIMEOUT_MS)?.trim()?.take(1500).orEmpty()
    }

    private fun execCommandLocked(command: String, timeoutMs: Long): String? {
        val w = writer ?: return null
        val r = reader ?: return null
        val marker = "__HGT_END_${++seq}__"
        return try {
            val future = ioExecutor.submit(Callable {
                w.write(command)
                w.write("\necho ")
                w.write(marker)
                w.write("\n")
                w.flush()
                val sb = StringBuilder()
                while (true) {
                    val line = r.readLine() ?: return@Callable null
                    if (line == marker) break
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(line)
                }
                sb.toString()
            })
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            Log.w(TAG, "Root GPU shell command timed out")
            closeShellLocked()
            null
        } catch (t: Throwable) {
            Log.w(TAG, "Root GPU shell command failed", t)
            closeShellLocked()
            null
        }
    }

    private fun scheduleIdleCloseLocked() {
        idleTask?.cancel(false)
        idleTask = idleScheduler.schedule(
            {
                synchronized(lock) {
                    closeShellLocked()
                }
            },
            IDLE_CLOSE_MS,
            TimeUnit.MILLISECONDS
        )
    }

    private fun closeShellLocked() {
        idleTask?.cancel(false)
        idleTask = null
        val w = writer
        val r = reader
        val p = process
        writer = null
        reader = null
        process = null
        runCatching {
            w?.write("exit\n")
            w?.flush()
            w?.close()
        }
        runCatching { r?.close() }
        runCatching { p?.destroy() }
    }

    private fun parseValue(kind: ParseKind, raw: String): Double? {
        return when (kind) {
            ParseKind.PERCENT -> Telemetry.parsePercent(raw)
            ParseKind.MULTI_COLUMN -> Telemetry.parseMultiColumnGpuLoad(raw)
            ParseKind.INTERVAL -> Telemetry.parseIntervalGpuLoad(raw)
            ParseKind.STATUS_TEXT -> Telemetry.parseGpuFreqStatusLoad(raw)
        }
    }

    private fun successBundle(percent: Double, source: String): Bundle = Bundle().apply {
        putBoolean(PreviewProvider.EXTRA_GPU_OK, true)
        putDouble(PreviewProvider.EXTRA_GPU_PERCENT, percent)
        putString(PreviewProvider.EXTRA_GPU_SOURCE, source)
    }

    private fun failureBundle(diag: String, permanent: Boolean): Bundle = Bundle().apply {
        putBoolean(PreviewProvider.EXTRA_GPU_OK, false)
        putBoolean(PreviewProvider.EXTRA_GPU_PERMANENT_FAIL, permanent)
        putString(PreviewProvider.EXTRA_GPU_DIAG, diag)
    }

    /**
     * Applies Qualcomm GPP / GFRC properties as root when Joyose's own
     * `SystemProperties.set()` is blocked by SELinux or lacks cloud `gfrc_config`.
     * Strictly whitelisted to fixed `vendor.gpp.*` keys and values only.
     */
    fun applyGpuFrcProperties(enable: Boolean, rawPlatform: String): Bundle {
        synchronized(lock) {
            val platform = rawPlatform.trim().lowercase()
            val isSun = platform == "sun"
            val interpProp = if (isSun) {
                ThemePrefs.PROP_GAME_GPP_SUN_INTERP
            } else {
                ThemePrefs.PROP_GAME_GPP_GFRC_INTERP
            }
            val upscaleProp = if (isSun) {
                ThemePrefs.PROP_GAME_GPP_SUN_UPSCALE
            } else {
                ThemePrefs.PROP_GAME_GPP_GFRC_UPSCALE
            }
            val interpVal = if (enable) "1" else "0"
            val enableVal = if (enable) "0x22" else "0x21"

            if (!ensureShellLocked()) {
                return Bundle().apply {
                    putBoolean(PreviewProvider.EXTRA_FRC_OK, false)
                    putString(PreviewProvider.EXTRA_FRC_DIAG, lastDiag ?: "root:shell_failed")
                }
            }
            scheduleIdleCloseLocked()
            val cmd = buildString {
                append("setprop ").append(interpProp).append(' ').append(interpVal).append('\n')
                append("setprop ").append(upscaleProp).append(" 0\n")
                append("setprop ").append(ThemePrefs.PROP_GAME_GPP_FRC_ENABLE).append(' ').append(enableVal).append('\n')
                append("printf 'STATE:%s|%s\\n' \"$(getprop ").append(ThemePrefs.PROP_GAME_GPP_FRC_ENABLE)
                append(")\" \"$(getprop init.svc.vendor.gppservice)\"")
            }
            val out = execCommandLocked(cmd, PROBE_TIMEOUT_MS)
            val stateLine = out?.lines()?.firstOrNull { it.startsWith("STATE:") }
            val ok = stateLine != null && stateLine.contains(enableVal, ignoreCase = true)
            return Bundle().apply {
                putBoolean(PreviewProvider.EXTRA_FRC_OK, ok)
                putString(
                    PreviewProvider.EXTRA_FRC_DIAG,
                    stateLine ?: (out?.trim()?.take(80) ?: "root:timeout")
                )
            }
        }
    }
}
