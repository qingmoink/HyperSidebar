package com.qingmoink.hypersidebar

import android.os.SystemClock
import java.io.File
import java.math.BigInteger

internal data class FanState(
    val rpm: Int?,
    val targetLevel: Int?
)

internal data class GpuState(
    val percent: Double,
    val source: String
)

/**
 * Data sources verified during the HyperGameTools reverse engineering:
 *
 * GPU: /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage (or gpubusy busy/total)
 * Fan: miui.util.IMiCharge.getInstance().getMiChargePath("fan_real_speed")
 */
internal object Telemetry {
    private const val KGSL = "/sys/class/kgsl/kgsl-3d0/"
    // The fan can report a residual 1-2 RPM while physically stopped. Treat
    // readings below this threshold as "fan off" so they show 无数据 instead of
    // a misleading tiny speed.
    private const val FAN_MIN_RUNNING_RPM = 100
    private val percentRegex = Regex("""[0-9]{1,3}(?:\.[0-9]{1,3})?\s*%?""")
    private val intervalRegex = Regex("""([0-9]{1,20})\s+([0-9]{1,20})""")
    private val numberRegex = Regex("""-?[0-9]+(?:\.[0-9]+)?""")

    @Volatile
    private var imiChargeInstance: Any? = null

    @Volatile
    private var imiChargeFailedAt: Long = 0L

    private data class GpuNode(val path: String, val interval: Boolean = false)

    private val gpuNodes = listOf(
        GpuNode(KGSL + "gpu_busy_percentage"),
        GpuNode(KGSL + "gpu_busy"),
        GpuNode(KGSL + "gpu_load"),
        GpuNode(KGSL + "devfreq/gpu/load"),
        GpuNode(KGSL + "devfreq/gpu/utilization"),
        GpuNode(KGSL + "devfreq/gpu/utilisation"),
        GpuNode("/sys/kernel/gpu/gpu_busy"),
        GpuNode("/sys/kernel/gpu/gpu_utilization"),
        GpuNode("/sys/class/misc/mali0/device/utilization"),
        GpuNode("/sys/class/misc/mali0/device/utilisation"),
        GpuNode("/sys/kernel/debug/gpu/gpu_utilization")
    )
    private val intervalNodes = listOf(
        GpuNode(KGSL + "gpubusy", interval = true),
        GpuNode(KGSL + "gpu_busy", interval = true),
        GpuNode("/sys/kernel/gpu/gpu_busy", interval = true)
    )

    /**
     * Some Qualcomm kernels expose gpu_busy_percentage but leave it at 0 while
     * gpubusy (busy/total) still moves, and vice versa. Read every known node
     * and prefer a valid non-zero value over a zero from the first node.
     */
    fun readGpuSample(): GpuState? {
        var zeroSample: GpuState? = null
        for (node in gpuNodes) {
            val raw = runCatching { File(node.path).readText() }.getOrNull() ?: continue
            val value: Double? = if (node.interval) parseInterval(raw) else parsePercent(raw)
            if (value == null) continue
            val sample = GpuState(value, node.path)
            if (value > 0.0) return sample
            if (zeroSample == null) zeroSample = sample
        }
        readDevfreqGpuLoad()?.let { sample ->
            if (sample.percent > 0.0) return sample
            if (zeroSample == null) zeroSample = sample
        }
        for (node in intervalNodes) {
            val raw = runCatching { File(node.path).readText() }.getOrNull() ?: continue
            val sample = parseInterval(raw)?.let { GpuState(it, node.path) } ?: continue
            if (sample.percent > 0.0) return sample
            if (zeroSample == null) zeroSample = sample
        }
        return zeroSample
    }

    /**
     * Many Adreno/Mali kernels expose a devfreq "load" attribute even when the
     * kgsl busy-percentage counter is stuck at zero. Only directories whose
     * names clearly identify a GPU are inspected so CPU/memory devfreq nodes
     * are never used.
     */
    private fun readDevfreqGpuLoad(): GpuState? {
        var zero: GpuState? = null
        val dirs = runCatching { File("/sys/class/devfreq").listFiles() }.getOrNull() ?: return null
        for (dir in dirs) {
            val name = dir.name.lowercase()
            if (!(name.contains("gpu") || name.contains("kgsl") ||
                    name.contains("adreno") || name.contains("mali") || name.contains("3d0"))
            ) continue
            for (file in listOf("load", "utilization", "utilisation")) {
                val raw = runCatching { File(dir, file).readText() }.getOrNull() ?: continue
                val value = parseDevfreqLoad(raw) ?: continue
                val sample = GpuState(value, dir.path + "/" + file)
                if (value > 0.0) return sample
                if (zero == null) zero = sample
            }
        }
        return zero
    }

    private fun parseDevfreqLoad(raw: String): Double? {
        parsePercent(raw)?.let { return it }
        // e.g. "42@533000000Hz" or "42 ticks"
        val match = Regex("""^\s*([0-9]{1,3}(?:\.[0-9]{1,3})?)""").find(raw) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        return value.takeIf { it in 0.0..100.0 }
    }

    fun readGpuPercent(): Double? {
        return readGpuSample()?.percent
    }

    fun parsePercent(raw: String?): Double? {
        val text = raw?.trim().orEmpty()
        if (!percentRegex.matches(text)) return null
        val value = text.removeSuffix("%").trim().toDoubleOrNull() ?: return null
        return value.takeIf { it in 0.0..100.0 }
    }

    private fun parseInterval(raw: String): Double? {
        val match = intervalRegex.matchEntire(raw.trim()) ?: return null
        val busy = runCatching { BigInteger(match.groupValues[1]) }.getOrNull() ?: return null
        val total = runCatching { BigInteger(match.groupValues[2]) }.getOrNull() ?: return null
        if (total.signum() <= 0 || busy > total) return null
        return busy.toDouble() / total.toDouble() * 100.0
    }

    /**
     * Returns null when the fan is off (RPM below 100) or the interface is
     * unavailable. target_level is the 0..4 speed level used for the bar.
     */
    fun readFan(): FanState? {
        val charge = imiCharge() ?: return null
        val speedRaw = readMiChargePath(charge, "fan_real_speed")
        val levelRaw = readMiChargePath(charge, "target_level")
        val rpm = parseFirstNumber(speedRaw)?.toInt()
        val level = parseFirstNumber(levelRaw)?.toInt()

        return if (rpm != null && rpm >= FAN_MIN_RUNNING_RPM) {
            FanState(rpm, level)
        } else {
            null
        }
    }

    private fun parseFirstNumber(raw: String?): Double? {
        val match = numberRegex.find(raw.orEmpty()) ?: return null
        return match.value.toDoubleOrNull()
    }

    private fun readMiChargePath(instance: Any, name: String): String? {
        return runCatching {
            val method = instance.javaClass.getMethod("getMiChargePath", String::class.java)
            method.invoke(instance, name)?.toString()
        }.getOrNull()
    }

    private fun imiCharge(): Any? {
        imiChargeInstance?.let { return it }
        val now = SystemClock.elapsedRealtime()
        if (now - imiChargeFailedAt < 10_000L) return null

        synchronized(this) {
            imiChargeInstance?.let { return it }
            if (SystemClock.elapsedRealtime() - imiChargeFailedAt < 10_000L) return null

            val instance = runCatching {
                val type = Class.forName("miui.util.IMiCharge")
                val getInstance = type.methods.firstOrNull {
                    it.name == "getInstance" && it.parameterCount == 0
                } ?: return@runCatching null
                getInstance.invoke(null)
            }.getOrNull()

            if (instance != null) {
                imiChargeInstance = instance
                return instance
            }
            imiChargeFailedAt = SystemClock.elapsedRealtime()
            return null
        }
    }
}
