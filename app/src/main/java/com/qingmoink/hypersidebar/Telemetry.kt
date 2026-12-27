package com.qingmoink.hypersidebar

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.lang.reflect.Method
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class FanState(
    val rpm: Int?,
    val targetLevel: Int?,
    val source: String? = null
)

internal data class GpuState(
    val percent: Double,
    val source: String
)

internal data class BatteryTelemetry(
    val tempCelsius: Double?,
    val chargePowerWatts: Double?,
    val signedPowerWatts: Double? = null
)

internal data class CpuCoreUsage(
    val coreIndex: Int,
    val percent: Double?
)

/**
 * Data sources verified during the HyperGameTools reverse engineering:
 *
 * GPU: /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage (or gpubusy busy/total)
 * Fan: miui.util.IMiCharge.getInstance().getMiChargePath("fan_real_speed")
 *      with one-time sysfs fallback discovery and permanent no-op on fanless devices.
 */
internal object Telemetry {
    private const val KGSL = "/sys/class/kgsl/kgsl-3d0/"
    // The fan can report a residual 1-2 RPM while physically stopped. Treat
    // readings below this threshold as "fan off" so they show 无数据 instead of
    // a misleading tiny speed.
    private const val FAN_MIN_RUNNING_RPM = 100
    private const val FAN_MAX_SANE_RPM = 50_000
    private const val FAN_LEVEL_MIN = 0
    private const val FAN_LEVEL_MAX = 4
    private const val FAN_PROBE_MAX_ATTEMPTS = 3
    private const val FAN_PROBE_RETRY_DELAY_MS = 2_000L
    // Xiaomi built-in cooling fan optical tachometer sensor (sip1328 back sync stream).
    // Used as an on-demand fallback when kernel real_speed returns invalid sentinel (e.g. 2)
    // while the fan is running.
    private const val XIAOMI_FAN_SYNC_SENSOR_TYPE = 33_171_234
    private const val XIAOMI_FAN_SYNC_SENSOR_STRING_TYPE = "xiaomi.sensor.back_sync"
    private const val XIAOMI_MCD_SERVICE = "miui.whetstone.mcd"
    private const val XIAOMI_MCD_TX_GPU_USAGE = 10
    private const val FAN_SENSOR_SAMPLING_PERIOD_US = 200_000
    private const val FAN_SENSOR_FIRST_SAMPLE_WAIT_MS = 350L
    private const val FAN_SENSOR_STALE_MS = 3_000L
    private const val FAN_SENSOR_DROPOUT_GRACE_MS = 1_600L
    private const val FAN_SENSOR_IDLE_TIMEOUT_MS = 3_500L
    private val percentRegex = Regex("""[0-9]{1,3}(?:\.[0-9]{1,3})?\s*%?""")
    private val intervalRegex = Regex("""([0-9]{1,20})\s+([0-9]{1,20})""")
    private val numberRegex = Regex("""-?[0-9]+(?:\.[0-9]+)?""")
    private val devfreqLoadRegex = Regex("""^\s*([0-9]{1,3}(?:\.[0-9]{1,3})?)""")
    private val gpufreqStatusLoadRegex = Regex("""(?i)(?:gpu[-_\s]*)?loading\s*[:=]\s*([0-9]{1,3}(?:\.[0-9]{1,3})?)\s*%?""")

    private sealed class FanSource {
        data class ImiCharge(val instance: Any, val getPathMethod: Method) : FanSource()
        data class Sysfs(val rpmFile: File, val levelFile: File?, val pwmDutyFile: File?) : FanSource()
        data object None : FanSource()
    }

    private data class GpuNode(
        val path: String,
        val interval: Boolean = false,
        val devfreq: Boolean = false,
        val multiColumn: Boolean = false,
        val statusText: Boolean = false
    )

    @Volatile
    private var fanSource: FanSource? = null

    @Volatile
    private var fanProbeAttempts: Int = 0

    @Volatile
    private var fanLastProbeAt: Long = 0L

    @Volatile
    private var imiAltSpeedUnsupported: Boolean = false

    @Volatile
    private var imiFallbackSysfsProbed: Boolean = false

    @Volatile
    private var imiFallbackSysfs: FanSource.Sysfs? = null

    @Volatile
    private var loggedZeroRpmWhileActive: Boolean = false

    private val fanSensorLock = Any()
    @Volatile
    private var fanSensorProbed: Boolean = false
    @Volatile
    private var fanSensorManager: SensorManager? = null
    @Volatile
    private var fanSensor: Sensor? = null
    @Volatile
    private var fanSensorRegistered: Boolean = false
    @Volatile
    private var lastFanSensorRpm: Int = 0
    @Volatile
    private var lastFanSensorEventAt: Long = 0L
    @Volatile
    private var lastFanSensorValidRpm: Int = 0
    @Volatile
    private var lastFanSensorValidAt: Long = 0L
    @Volatile
    private var pendingFanSensorLatch: CountDownLatch? = null
    @Volatile
    private var loggedFanSensorActive: Boolean = false
    private val fanSensorHandler by lazy { Handler(Looper.getMainLooper()) }
    private val fanSensorIdleUnregister = Runnable { releaseFanSensor() }
    private val fanSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val raw = event?.values?.firstOrNull() ?: return
            val now = SystemClock.elapsedRealtime()
            val rpm = (if (raw.isFinite() && raw >= 0f) raw.roundToInt() else 0)
                .coerceIn(0, FAN_MAX_SANE_RPM)
            lastFanSensorRpm = rpm
            lastFanSensorEventAt = now
            if (rpm >= FAN_MIN_RUNNING_RPM) {
                lastFanSensorValidRpm = rpm
                lastFanSensorValidAt = now
                pendingFanSensorLatch?.let { latch ->
                    pendingFanSensorLatch = null
                    latch.countDown()
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    @Volatile
    private var cachedGpuNode: GpuNode? = null

    @Volatile
    private var useMcdGpu: Boolean = false

    @Volatile
    private var mcdGpuUnavailable: Boolean = false

    @Volatile
    private var mcdBinder: IBinder? = null

    @Volatile
    private var mcdLastDiag: String? = null

    @Volatile
    private var useRootGpu: Boolean = false

    @Volatile
    private var rootGpuUnavailable: Boolean = false

    @Volatile
    private var rootGpuLastDiag: String? = null

    @Volatile
    private var gpuSysfsUnavailable: Boolean = false

    @Volatile
    private var loggedGpuProbeSummary: Boolean = false

    @Volatile
    private var socThermalFiles: List<File>? = null

    @Volatile
    private var batteryThermalFile: File? = null

    @Volatile
    private var batteryThermalProbed: Boolean = false

    @Volatile
    private var loggedBatteryTempFailure: Boolean = false

    @Volatile
    private var loggedBatteryPowerFailure: Boolean = false

    @Volatile
    private var loggedCpuFallbackDiag: Boolean = false

    @Volatile
    private var loggedPingFailure: Boolean = false

    @Volatile
    private var cachedCoreCount: Int = 0

    private data class CoreStatSample(val total: Long, val idle: Long)
    private val coreStatLock = Any()
    private var prevCoreStats: Map<Int, CoreStatSample> = emptyMap()
    private var prevCoreStatsAt: Long = 0L
    private val coreStatLineRegex = Regex("""^cpu(\d+)\s+(.+)$""")

    private val gpuNodes = listOf(
        // Qualcomm Adreno (KGSL)
        GpuNode(KGSL + "gpu_busy_percentage"),
        GpuNode(KGSL + "gpu_busy"),
        GpuNode(KGSL + "gpu_load"),
        GpuNode(KGSL + "devfreq/gpu/load"),
        GpuNode(KGSL + "devfreq/gpu/utilization"),
        GpuNode(KGSL + "devfreq/gpu/utilisation"),
        // MediaTek Dimensity (GED / Mali / Immortalis)
        GpuNode("/sys/module/ged/parameters/gpu_loading"),
        GpuNode("/sys/kernel/ged/hal/gpu_utilization", multiColumn = true),
        GpuNode("/sys/kernel/debug/ged/hal/gpu_utilization", multiColumn = true),
        GpuNode("/proc/ged/hal/gpu_utilization", multiColumn = true),
        GpuNode("/proc/gpufreqv2/loading", multiColumn = true),
        GpuNode("/proc/gpufreqv2/gpufreq_status", statusText = true),
        GpuNode("/proc/mali/utilization", multiColumn = true),
        GpuNode("/sys/devices/platform/13000000.mali/utilization", devfreq = true),
        GpuNode("/sys/devices/platform/13000000.mali/gpu_utilization", devfreq = true),
        // Generic / Exynos / ARM Mali
        GpuNode("/sys/kernel/gpu/gpu_busy"),
        GpuNode("/sys/kernel/gpu/gpu_utilization"),
        GpuNode("/sys/class/misc/mali0/device/utilization", devfreq = true),
        GpuNode("/sys/class/misc/mali0/device/utilisation", devfreq = true),
        GpuNode("/sys/class/misc/mali0/device/gpu_utilization", multiColumn = true),
        GpuNode("/sys/class/misc/mali0/device/gpu_loading", multiColumn = true),
        GpuNode("/sys/class/misc/mali0/device/dvfs_utilization", multiColumn = true),
        GpuNode("/sys/kernel/debug/gpu/gpu_utilization", multiColumn = true)
    )
    private val intervalNodes = listOf(
        GpuNode(KGSL + "gpubusy", interval = true),
        GpuNode(KGSL + "gpu_busy", interval = true),
        GpuNode("/sys/kernel/gpu/gpu_busy", interval = true)
    )

    private val fanRpmNodes = listOf(
        "/sys/devices/platform/soc/soc:xiaomi_fan/real_speed",
        "/sys/devices/platform/odm/odm:xiaomi_fan/real_speed",
        "/sys/devices/platform/soc/soc:xiaomi_fan/fan_speed",
        "/sys/devices/platform/odm/odm:xiaomi_fan/fan_speed",
        "/sys/class/xm_power/hw_monitor/pwm_fan/real_speed",
        "/sys/class/xm_power/hw_monitor/pwm_fan/fan_real_speed",
        "/sys/class/xm_power/hw_monitor/pwm_fan/fan_speed",
        "/sys/class/xm_power/hw_monitor/pwm_fan/speed",
        "/sys/class/qcom-battery/fan_real_speed",
        "/sys/class/qcom-battery/fan_speed",
        "/sys/class/qcom-battery/fan_rpm",
        "/sys/class/xm_fan/fan_real_speed",
        "/sys/class/xm_fan/fan_speed",
        "/sys/class/xm_fan/rpm",
        "/sys/class/mi_fan/fan_real_speed",
        "/sys/class/mi_fan/fan_speed",
        "/sys/class/mi_fan/rpm",
        "/sys/class/fan/fan_real_speed",
        "/sys/class/fan/fan_speed",
        "/sys/class/fan/fan_rpm",
        "/sys/class/fan/rpm",
        "/sys/class/fan/fan_speed_count",
        "/sys/class/fan/cur_speed",
        "/sys/class/power_supply/battery/fan_real_speed",
        "/sys/class/power_supply/battery/fan_speed",
        "/sys/class/mi_thermal/fan_real_speed",
        "/sys/class/thermal/thermal_message/fan_real_speed",
        "/sys/class/thermal/thermal_message/fan_speed",
        "/sys/kernel/fan/fan_real_speed",
        "/sys/kernel/fan/fan_speed",
        "/sys/kernel/fan/fan_speed_count",
        "/sys/kernel/fan/rpm"
    )

    private val fanLevelNodes = listOf(
        "/sys/devices/platform/soc/soc:xiaomi_fan/target_level",
        "/sys/devices/platform/odm/odm:xiaomi_fan/target_level",
        "/sys/class/xm_power/hw_monitor/pwm_fan/target_level",
        "/sys/class/xm_power/hw_monitor/pwm_fan/fan_level",
        "/sys/class/qcom-battery/target_level",
        "/sys/class/xm_fan/target_level",
        "/sys/class/mi_fan/target_level",
        "/sys/class/fan/target_level",
        "/sys/class/fan/fan_level",
        "/sys/class/fan/fan_speed_level",
        "/sys/class/power_supply/battery/target_level",
        "/sys/class/thermal/thermal_message/target_level",
        "/sys/kernel/fan/target_level",
        "/sys/kernel/fan/fan_speed_level"
    )

    private val fanRpmFileNames = listOf(
        "fan_real_speed",
        "real_speed",
        "fan_speed",
        "fan_speed_count",
        "fan_rpm",
        "rpm",
        "cur_speed",
        "speed",
        "fan1_input",
        "fan_input"
    )

    private val fanPwmDutyNodes = listOf(
        "/sys/devices/platform/soc/soc:xiaomi_fan/pwm_duty",
        "/sys/devices/platform/odm/odm:xiaomi_fan/pwm_duty",
        "/sys/class/xm_power/hw_monitor/pwm_fan/pwm_duty"
    )

    private val fanLevelFileNames = listOf(
        "target_level",
        "fan_level",
        "fan_speed_level",
        "level",
        "cur_state"
    )

    /**
     * Some Qualcomm kernels expose gpu_busy_percentage but leave it at 0 while
     * gpubusy (busy/total) still moves, and vice versa. Once a node reports a
     * non-zero value, cache it so subsequent polls only read that single file.
     */
    fun readGpuSample(context: Context? = null): GpuState? {
        if (useRootGpu) {
            if (context != null) {
                readGpuViaRootProvider(context)?.let { return it }
            }
            useRootGpu = false
        }

        if (!gpuSysfsUnavailable) {
            if (useMcdGpu) {
                readMcdGpuUsage()?.let { return it }
                useMcdGpu = false
            }

            cachedGpuNode?.let { cached ->
                readGpuNode(cached)?.let { return it }
                cachedGpuNode = null
            }

            var zeroSample: GpuState? = null
            val diagNotes = if (!loggedGpuProbeSummary) ArrayList<String>() else null
            for (node in gpuNodes) {
                val sample = readGpuNode(node, diagNotes) ?: continue
                if (sample.percent > 0.0) {
                    cachedGpuNode = node
                    logGpuProbeOutcome(sample, diagNotes)
                    return sample
                }
                if (zeroSample == null) zeroSample = sample
            }
            readDevfreqGpuLoad(diagNotes)?.let { (node, sample) ->
                if (sample.percent > 0.0) {
                    cachedGpuNode = node
                    logGpuProbeOutcome(sample, diagNotes)
                    return sample
                }
                if (zeroSample == null) zeroSample = sample
            }
            readPlatformGpuLoad(diagNotes)?.let { (node, sample) ->
                if (sample.percent > 0.0) {
                    cachedGpuNode = node
                    logGpuProbeOutcome(sample, diagNotes)
                    return sample
                }
                if (zeroSample == null) zeroSample = sample
            }
            for (node in intervalNodes) {
                val sample = readGpuNode(node, diagNotes) ?: continue
                if (sample.percent > 0.0) {
                    cachedGpuNode = node
                    logGpuProbeOutcome(sample, diagNotes)
                    return sample
                }
                if (zeroSample == null) zeroSample = sample
            }
            // Fallback to Xiaomi's privileged native daemon (miui.whetstone.mcd transact 10),
            // matching SecurityCenter's GPUUtils.
            readMcdGpuUsage(diagNotes)?.let { sample ->
                if (sample.percent > 0.0) {
                    useMcdGpu = true
                    logGpuProbeOutcome(sample, diagNotes)
                    return sample
                }
                if (zeroSample == null) zeroSample = sample
            }
            if (zeroSample != null) {
                logGpuProbeOutcome(zeroSample, diagNotes)
                return zeroSample
            }
            gpuSysfsUnavailable = true
            // All non-root sources failed (e.g. MediaTek MT6991 SELinux denial on /sys/kernel/ged & /proc/gpufreqv2).
            // Fall back to the companion app's on-demand Root GPU helper if available.
            if (context != null && !rootGpuUnavailable) {
                readGpuViaRootProvider(context, diagNotes)?.let { sample ->
                    useRootGpu = true
                    logGpuProbeOutcome(sample, diagNotes)
                    return sample
                }
            }
            logGpuProbeOutcome(null, diagNotes)
            return null
        }

        if (context != null && !rootGpuUnavailable) {
            readGpuViaRootProvider(context)?.let { sample ->
                useRootGpu = true
                return sample
            }
        }
        return null
    }

    /**
     * Queries HyperSidebar's companion `PreviewProvider` for on-demand Root GPU
     * utilization when `system_app` SELinux denies all direct GPU nodes.
     */
    private fun readGpuViaRootProvider(
        context: Context,
        diagNotes: MutableList<String>? = null
    ): GpuState? {
        if (rootGpuUnavailable) return null
        return try {
            val reply = context.contentResolver.call(
                PreviewProvider.CONTENT_URI,
                PreviewProvider.METHOD_READ_GPU_ROOT,
                null,
                null
            )
            if (reply == null) {
                rootGpuLastDiag = "provider_null"
                diagNotes?.add("rootGpu:provider_null")
                rootGpuUnavailable = true
                return null
            }
            if (reply.getBoolean(PreviewProvider.EXTRA_GPU_OK, false)) {
                val pct = reply.getDouble(PreviewProvider.EXTRA_GPU_PERCENT, -1.0)
                val src = reply.getString(PreviewProvider.EXTRA_GPU_SOURCE).orEmpty()
                if (pct in 0.0..100.0) {
                    rootGpuLastDiag = "ok:$src=$pct"
                    diagNotes?.add("rootGpu:$src=$pct")
                    return GpuState(pct, "root:$src")
                }
            }
            val diag = reply.getString(PreviewProvider.EXTRA_GPU_DIAG).orEmpty()
            rootGpuLastDiag = diag.ifBlank { "root_failed" }
            diagNotes?.add("rootGpu:${rootGpuLastDiag!!.lineSequence().firstOrNull().orEmpty()}")
            if (reply.getBoolean(PreviewProvider.EXTRA_GPU_PERMANENT_FAIL, true)) {
                rootGpuUnavailable = true
            }
            null
        } catch (t: Throwable) {
            rootGpuLastDiag = "ipc_err:${t.javaClass.simpleName}:${t.message?.take(48)}"
            diagNotes?.add("rootGpu:$rootGpuLastDiag")
            rootGpuUnavailable = true
            null
        }
    }

    /**
     * Queries Xiaomi's native `miui.whetstone.mcd` daemon via Binder transact(10),
     * the same IPC channel used by SecurityCenter's `GPUUtils`.
     */
    private fun readMcdGpuUsage(diagNotes: MutableList<String>? = null): GpuState? {
        if (mcdGpuUnavailable) return null
        val binder = resolveMcdBinder(diagNotes) ?: run {
            mcdGpuUnavailable = true
            return null
        }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(XIAOMI_MCD_SERVICE)
            val ok = binder.transact(XIAOMI_MCD_TX_GPU_USAGE, data, reply, 0)
            if (!ok) {
                mcdLastDiag = "transact_false"
                diagNotes?.add("mcd:transact_false")
                mcdGpuUnavailable = true
                return null
            }
            reply.readException()
            val value = reply.readInt()
            mcdLastDiag = "ret=$value"
            if (value in 0..100) {
                diagNotes?.add("mcd=$value")
                GpuState(value.toDouble(), "binder:$XIAOMI_MCD_SERVICE")
            } else {
                diagNotes?.add("mcd:ret=$value")
                mcdGpuUnavailable = true
                null
            }
        } catch (t: Throwable) {
            mcdLastDiag = "err:${t.javaClass.simpleName}:${t.message?.take(48)}"
            diagNotes?.add("mcd:$mcdLastDiag")
            mcdBinder = null
            mcdGpuUnavailable = true
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun resolveMcdBinder(diagNotes: MutableList<String>?): IBinder? {
        mcdBinder?.takeIf { runCatching { it.isBinderAlive }.getOrDefault(false) }?.let { return it }
        return try {
            val sm = Class.forName("android.os.ServiceManager")
            val checkService = sm.getDeclaredMethod("checkService", String::class.java)
            val binder = checkService.invoke(null, XIAOMI_MCD_SERVICE) as? IBinder
            if (binder == null) {
                mcdLastDiag = "service_null"
                diagNotes?.add("mcd:service_null")
            }
            mcdBinder = binder
            binder
        } catch (t: Throwable) {
            mcdLastDiag = "lookup_err:${t.javaClass.simpleName}"
            diagNotes?.add("mcd:$mcdLastDiag")
            null
        }
    }

    private fun logGpuProbeOutcome(selected: GpuState?, diagNotes: List<String>?) {
        if (loggedGpuProbeSummary) return
        loggedGpuProbeSummary = true
        val details = diagNotes?.take(12)?.joinToString("; ").orEmpty()
        if (selected != null) {
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "GPU",
                "GPU source probed: selected=${selected.source} value=${selected.percent}" +
                    if (details.isNotEmpty()) " | notes=$details" else ""
            )
        } else {
            val snapshot = collectGpuFailureSnapshot()
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "GPU",
                buildString {
                    append("No readable GPU source found")
                    if (details.isNotEmpty()) append("\nprobed: $details")
                    if (snapshot.isNotEmpty()) append("\n$snapshot")
                }
            )
        }
    }

    /**
     * Runs once only when all known GPU sysfs/binder sources fail. Lists candidate
     * kernel directories/files so unfamiliar SoCs (e.g. MediaTek Dimensity)
     * can be diagnosed directly from an exported Xposed log.
     */
    private fun collectGpuFailureSnapshot(): String {
        val parts = ArrayList<String>()
        val gpuNameHint = Regex("gpu|mali|mfg|kgsl|adreno|ged|pvr|g3d", RegexOption.IGNORE_CASE)
        val noiseAttrs = setOf(
            "driver", "driver_override", "modalias", "of_node", "power",
            "subsystem", "uevent", "waiting_for_supplier"
        )

        mcdLastDiag?.let { parts.add("mcd=$it") }
        rootGpuLastDiag?.let { parts.add("rootGpu=$it") }

        val devfreqDirs = runCatching {
            File("/sys/class/devfreq").listFiles()?.sortedBy { it.name }
        }.getOrNull()
        if (!devfreqDirs.isNullOrEmpty()) {
            parts.add("devfreq=${devfreqDirs.take(24).joinToString(",") { it.name }}")
            val devfreqDetail = ArrayList<String>()
            for (dir in devfreqDirs) {
                if (!gpuNameHint.containsMatchIn(dir.name)) continue
                val attrs = runCatching {
                    dir.listFiles()?.map { it.name }?.filterNot { it in noiseAttrs }?.sorted()?.take(20)
                }.getOrNull()
                devfreqDetail.add(
                    if (attrs != null) "${dir.name}=[${attrs.joinToString(",")}]"
                    else "${dir.name}=unreadable"
                )
                val devSub = File(dir, "device")
                val devSubAttrs = runCatching {
                    devSub.listFiles()
                        ?.map { it.name }
                        ?.filterNot { it in noiseAttrs || it.startsWith("supplier:") || it.startsWith("consumer:") }
                        ?.sorted()
                        ?.take(20)
                }.getOrNull()
                if (!devSubAttrs.isNullOrEmpty()) {
                    devfreqDetail.add("${dir.name}/device=[${devSubAttrs.joinToString(",")}]")
                }
            }
            if (devfreqDetail.isNotEmpty()) {
                parts.add("devfreqGpu=${devfreqDetail.joinToString("; ")}")
            }
        } else {
            parts.add("devfreq=unreadable_or_empty")
        }

        val platformMatches = ArrayList<String>()
        for (parent in listOf("/sys/devices/platform", "/sys/devices/platform/soc")) {
            val dirs = runCatching { File(parent).listFiles()?.sortedBy { it.name } }.getOrNull() ?: continue
            for (dir in dirs) {
                if (!gpuNameHint.containsMatchIn(dir.name)) continue
                val childAttrs = runCatching {
                    dir.listFiles()
                        ?.map { it.name }
                        ?.filterNot { it in noiseAttrs || it.startsWith("supplier:") || it.startsWith("consumer:") }
                        ?.sorted()
                        ?.take(12)
                }.getOrNull().orEmpty()
                val label = if (childAttrs.isNotEmpty()) {
                    "${dir.path}[${childAttrs.joinToString(",")}]"
                } else {
                    dir.path
                }
                platformMatches.add(label)
                if (platformMatches.size >= 16) break
            }
            if (platformMatches.size >= 16) break
        }
        if (platformMatches.isNotEmpty()) {
            parts.add("platformGpu=${platformMatches.joinToString("; ")}")
        }

        val gedDirs = listOf(
            "/sys/module/ged",
            "/sys/module/ged/parameters",
            "/sys/kernel/ged",
            "/sys/kernel/ged/hal",
            "/proc/ged",
            "/proc/ged/hal",
            "/proc/gpufreqv2",
            "/proc/gpufreq",
            "/proc/mali",
            "/sys/kernel/gpu"
        )
        val gedSnapshot = ArrayList<String>()
        for (dirPath in gedDirs) {
            val dir = File(dirPath)
            if (!runCatching { dir.exists() }.getOrDefault(false)) continue
            val children = runCatching {
                dir.listFiles()?.map { it.name }?.sorted()?.take(16)
            }.getOrNull()
            gedSnapshot.add(
                if (children != null) "$dirPath=[${children.joinToString(",")}]"
                else "$dirPath=exists_unreadable"
            )
        }
        if (gedSnapshot.isNotEmpty()) {
            parts.add("gedOrProc=${gedSnapshot.joinToString("; ")}")
        }

        val miscGpu = runCatching {
            File("/sys/class/misc").listFiles()
                ?.map { it.name }
                ?.filter { gpuNameHint.containsMatchIn(it) }
                ?.sorted()
                ?.take(8)
        }.getOrNull().orEmpty()
        if (miscGpu.isNotEmpty()) {
            val miscDetails = miscGpu.map { name ->
                val devAttrs = runCatching {
                    File("/sys/class/misc/$name/device").listFiles()
                        ?.map { it.name }
                        ?.filterNot { it in noiseAttrs || it.startsWith("supplier:") || it.startsWith("consumer:") }
                        ?.sorted()
                        ?.take(16)
                }.getOrNull()
                if (!devAttrs.isNullOrEmpty()) "$name/device=[${devAttrs.joinToString(",")}]" else name
            }
            parts.add("misc=${miscDetails.joinToString("; ")}")
        }

        return parts.joinToString("\n")
    }

    private fun readGpuNode(node: GpuNode, diagNotes: MutableList<String>? = null): GpuState? {
        val file = File(node.path)
        val raw = readFileTextIfExists(file)
        if (raw == null) {
            if (diagNotes != null && runCatching { file.exists() }.getOrDefault(false)) {
                diagNotes.add("${node.path}:unreadable")
            }
            return null
        }
        val value = when {
            node.interval -> parseInterval(raw)
            node.statusText -> parseGpuFreqStatusLoad(raw)
            node.multiColumn -> parseMultiColumnGpuLoad(raw)
            node.devfreq -> parseDevfreqLoad(raw)
            else -> parsePercent(raw)
        }
        if (value == null) {
            diagNotes?.add("${node.path}:unparsed='${raw.trim().take(32)}'")
            return null
        }
        diagNotes?.add("${node.path}=$value")
        return GpuState(value, node.path)
    }

    /**
     * Many Adreno/Mali/MediaTek kernels expose a devfreq load attribute even
     * when primary counters are absent or stuck at zero. Matches Qualcomm
     * (kgsl/adreno/3d0), ARM Mali (mali), and MediaTek (mfg/gpufreq) blocks.
     */
    private fun readDevfreqGpuLoad(diagNotes: MutableList<String>? = null): Pair<GpuNode, GpuState>? {
        var zero: Pair<GpuNode, GpuState>? = null
        val dirs = runCatching { File("/sys/class/devfreq").listFiles() }.getOrNull() ?: return null
        val directFiles = listOf("load", "utilization", "utilisation", "gpu_loading", "gpu_utilization", "gpu_busy", "busy")
        val deviceFiles = listOf("utilization", "utilisation", "gpu_utilization", "gpu_loading", "gpu_busy", "load", "dvfs_utilization")
        for (dir in dirs) {
            val name = dir.name.lowercase()
            if (!(name.contains("gpu") || name.contains("kgsl") ||
                    name.contains("adreno") || name.contains("mali") ||
                    name.contains("3d0") || name.contains("mfg"))
            ) continue
            for (file in directFiles) {
                val path = dir.path + "/" + file
                val node = GpuNode(path, devfreq = true)
                val sample = readGpuNode(node, diagNotes) ?: continue
                val pair = node to sample
                if (sample.percent > 0.0) return pair
                if (zero == null) zero = pair
            }
            for (file in deviceFiles) {
                val path = dir.path + "/device/" + file
                val node = GpuNode(path, multiColumn = true)
                val sample = readGpuNode(node, diagNotes) ?: continue
                val pair = node to sample
                if (sample.percent > 0.0) return pair
                if (zero == null) zero = pair
            }
        }
        return zero
    }

    /**
     * Scans MediaTek/ARM platform GPU directories (e.g. /sys/devices/platform/13000000.mali,
     * /sys/devices/platform/48000000.mali, or /sys/devices/platform/soc/*mali*/*mfg*) once during discovery.
     */
    private fun readPlatformGpuLoad(diagNotes: MutableList<String>? = null): Pair<GpuNode, GpuState>? {
        var zero: Pair<GpuNode, GpuState>? = null
        val attrFiles = listOf(
            "utilization", "utilisation", "gpu_utilization",
            "gpu_loading", "gpu_busy", "load", "loading", "dvfs_utilization"
        )
        for (parent in listOf("/sys/devices/platform", "/sys/devices/platform/soc")) {
            val dirs = runCatching { File(parent).listFiles() }.getOrNull() ?: continue
            for (dir in dirs) {
                if (!dir.isDirectory) continue
                val name = dir.name.lowercase()
                if (!(name.contains("mali") || name.contains("mfg") || name.contains("gpufreq"))) {
                    continue
                }
                for (file in attrFiles) {
                    val path = dir.path + "/" + file
                    val node = GpuNode(path, multiColumn = true)
                    val sample = readGpuNode(node, diagNotes) ?: continue
                    val pair = node to sample
                    if (sample.percent > 0.0) return pair
                    if (zero == null) zero = pair
                }
            }
        }
        return zero
    }

    /**
     * Parses MediaTek `/proc/gpufreqv2/gpufreq_status` multi-line text for GPU loading.
     */
    internal fun parseGpuFreqStatusLoad(raw: String): Double? {
        val match = gpufreqStatusLoadRegex.find(raw) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        return value.takeIf { it in 0.0..100.0 }
    }

    /**
     * Parses MediaTek GED / Mali multi-column utilization strings such as:
     * - "42 15 43" (Loading Block Idle -> 42%)
     * - "gpu/cljs0/cljs1=42/42/0" (-> 42%)
     * - "42@800000000Hz" or "42%" (-> 42%)
     */
    internal fun parseMultiColumnGpuLoad(raw: String): Double? {
        parseDevfreqLoad(raw)?.let { return it }
        val trimmed = raw.trim()
        val afterEq = trimmed.substringAfter('=', trimmed).trim()
        val match = devfreqLoadRegex.find(afterEq) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        return value.takeIf { it in 0.0..100.0 }
    }

    private fun parseDevfreqLoad(raw: String): Double? {
        parsePercent(raw)?.let { return it }
        // e.g. "42@533000000Hz" or "42 ticks"
        val match = devfreqLoadRegex.find(raw) ?: return null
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

    internal fun parseIntervalGpuLoad(raw: String): Double? = parseInterval(raw)

    private fun parseInterval(raw: String): Double? {
        val match = intervalRegex.matchEntire(raw.trim()) ?: return null
        val busy = runCatching { BigInteger(match.groupValues[1]) }.getOrNull() ?: return null
        val total = runCatching { BigInteger(match.groupValues[2]) }.getOrNull() ?: return null
        if (total.signum() <= 0 || busy > total) return null
        return busy.toDouble() / total.toDouble() * 100.0
    }

    /**
     * Reads fan telemetry from the locked hardware source.
     *
     * The source is probed once per process:
     * 1. Xiaomi's IMiCharge service (cached reflection Method);
     * 2. Sysfs fan/hwmon/cooling_device nodes (one-time fallback discovery);
     * 3. On-demand Xiaomi optical tachometer sensor (`xiaomi.sensor.back_sync`, type 33171234)
     *    ONLY when sysfs/IMiCharge returns an invalid/low reading while the fan is active,
     *    with automatic idle unregistration so there is zero background overhead;
     * 4. Permanently disabled on devices without fan hardware or optical sensor,
     *    incurring zero IPC, reflection, or file I/O on subsequent polls.
     */
    fun readFan(context: Context? = null): FanState? {
        return when (val source = resolveFanSource(context)) {
            null -> null
            FanSource.None -> readFanFromOpticalSensorIfAvailable(context, targetLevel = null)
            is FanSource.ImiCharge -> readFanFromImiChargeWithFallback(source, context)
            is FanSource.Sysfs -> {
                val rawText = readFileTextIfExists(source.rpmFile)
                val rpm = parseRunningFanRpm(rawText)
                val level = source.levelFile?.let { parseFanLevel(readFileTextIfExists(it)) }
                if (rpm != null) {
                    releaseFanSensor()
                    return FanState(rpm = rpm, targetLevel = level, source = source.rpmFile.path)
                }
                val pwmDuty = source.pwmDutyFile?.let { parseNonNegativeInt(readFileTextIfExists(it)) }
                val rawValue = parseNonNegativeFanRpm(rawText)
                if (shouldQueryOpticalFanSensor(level, pwmDuty, rawValue)) {
                    readFanFromOpticalSensorIfAvailable(context, level)?.let { return it }
                } else {
                    releaseFanSensor()
                }
                null
            }
        }
    }

    /**
     * Immediately unregisters the on-demand optical fan tachometer sensor listener
     * when fan telemetry is no longer being displayed or recorded.
     */
    fun releaseFanSensor() {
        if (!fanSensorRegistered) return
        synchronized(fanSensorLock) {
            if (!fanSensorRegistered) return
            fanSensorHandler.removeCallbacks(fanSensorIdleUnregister)
            runCatching { fanSensorManager?.unregisterListener(fanSensorListener) }
            fanSensorRegistered = false
            pendingFanSensorLatch?.countDown()
            pendingFanSensorLatch = null
            lastFanSensorRpm = 0
            lastFanSensorEventAt = 0L
            lastFanSensorValidRpm = 0
            lastFanSensorValidAt = 0L
        }
    }

    private fun readFanFromImiChargeWithFallback(
        source: FanSource.ImiCharge,
        context: Context?
    ): FanState? {
        val speedRaw = invokeMiChargePath(source, "fan_real_speed")
        parseRunningFanRpm(speedRaw)?.let { rpm ->
            releaseFanSensor()
            val level = parseFanLevel(invokeMiChargePath(source, "target_level"))
            return FanState(rpm = rpm, targetLevel = level, source = "IMiCharge:fan_real_speed")
        }

        // Some Xiaomi kernels/HALs report 0 or 2 on pwm_fan/real_speed while another key
        // ("fan_speed") or platform sysfs node (e.g. soc:xiaomi_fan/real_speed) has
        // the live tachometer value. Probe those fallbacks lazily with zero churn.
        var altRaw: String? = null
        if (!imiAltSpeedUnsupported) {
            altRaw = invokeMiChargePath(source, "fan_speed")
            parseRunningFanRpm(altRaw)?.let { rpm ->
                releaseFanSensor()
                val level = parseFanLevel(invokeMiChargePath(source, "target_level"))
                return FanState(rpm = rpm, targetLevel = level, source = "IMiCharge:fan_speed")
            }
            if (parseNonNegativeFanRpm(altRaw) == null) {
                imiAltSpeedUnsupported = true
            }
        }

        val sysfsFallback = resolveImiSysfsFallback()
        var sysfsRaw: String? = null
        if (sysfsFallback != null) {
            sysfsRaw = readFileTextIfExists(sysfsFallback.rpmFile)
            parseRunningFanRpm(sysfsRaw)?.let { rpm ->
                releaseFanSensor()
                val level = sysfsFallback.levelFile?.let { parseFanLevel(readFileTextIfExists(it)) }
                    ?: parseFanLevel(invokeMiChargePath(source, "target_level"))
                return FanState(rpm = rpm, targetLevel = level, source = sysfsFallback.rpmFile.path)
            }
        }

        val level = sysfsFallback?.levelFile?.let { parseFanLevel(readFileTextIfExists(it)) }
            ?: parseFanLevel(invokeMiChargePath(source, "target_level"))
        val pwmDuty = sysfsFallback?.pwmDutyFile?.let { parseNonNegativeInt(readFileTextIfExists(it)) }
        val rawValue = parseNonNegativeFanRpm(speedRaw) ?: parseNonNegativeFanRpm(sysfsRaw)

        if (shouldQueryOpticalFanSensor(level, pwmDuty, rawValue)) {
            readFanFromOpticalSensorIfAvailable(context, level)?.let { return it }
        } else {
            releaseFanSensor()
        }

        if (!loggedZeroRpmWhileActive && level != null && level > 0) {
            loggedZeroRpmWhileActive = true
            val snapshot = collectFanFailureSnapshot(context)
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "Fan",
                buildString {
                    append("Fan RPM<100 while target_level=$level: fan_real_speed='${speedRaw?.trim()}' ")
                    append("fan_speed='${altRaw?.trim()}' sysfs=${sysfsFallback?.rpmFile?.path ?: "none"} ")
                    append("sysfsVal='${sysfsRaw?.trim()}' pwmDuty=$pwmDuty sensorAvailable=${fanSensor != null}")
                    if (snapshot.isNotEmpty()) append("\n$snapshot")
                },
                context = context
            )
        }
        return null
    }

    private fun shouldQueryOpticalFanSensor(
        targetLevel: Int?,
        pwmDuty: Int?,
        rawSpeedValue: Int?
    ): Boolean {
        if (targetLevel != null && targetLevel > 0) return true
        if (pwmDuty != null && pwmDuty > 0) return true
        // When both target_level and pwm_duty explicitly report 0, the fan is off —
        // skip activating the optical sensor to avoid unnecessary sensor power.
        if (targetLevel == 0 && pwmDuty == 0) return false
        // Some Xiaomi drivers emit sentinel 2 on real_speed while tachometer sync is inactive.
        return rawSpeedValue == 2 || (targetLevel == null && pwmDuty == null)
    }

    private fun readFanFromOpticalSensorIfAvailable(
        context: Context?,
        targetLevel: Int?
    ): FanState? {
        val sensor = resolveOpticalFanSensor(context) ?: return null
        val manager = fanSensorManager ?: return null

        var waitLatch: CountDownLatch? = null
        synchronized(fanSensorLock) {
            if (!fanSensorRegistered) {
                val latch = CountDownLatch(1)
                pendingFanSensorLatch = latch
                val ok = runCatching {
                    manager.registerListener(
                        fanSensorListener,
                        sensor,
                        FAN_SENSOR_SAMPLING_PERIOD_US,
                        fanSensorHandler
                    )
                }.getOrDefault(false)
                if (!ok) {
                    pendingFanSensorLatch = null
                    return null
                }
                fanSensorRegistered = true
                waitLatch = latch
            }
            fanSensorHandler.removeCallbacks(fanSensorIdleUnregister)
            fanSensorHandler.postDelayed(fanSensorIdleUnregister, FAN_SENSOR_IDLE_TIMEOUT_MS)
        }

        // On cold registration (background poller thread), wait briefly for the first
        // optical sample (~100-200ms) so the sidebar displays RPM immediately on open.
        if (waitLatch != null && Looper.myLooper() != Looper.getMainLooper()) {
            runCatching {
                waitLatch.await(FAN_SENSOR_FIRST_SAMPLE_WAIT_MS, TimeUnit.MILLISECONDS)
            }
        }

        val now = SystemClock.elapsedRealtime()
        val eventAt = lastFanSensorEventAt
        val liveRpm = if (eventAt > 0L && now - eventAt <= FAN_SENSOR_STALE_MS) {
            lastFanSensorRpm
        } else {
            0
        }
        val rpm = when {
            liveRpm in FAN_MIN_RUNNING_RPM..FAN_MAX_SANE_RPM -> liveRpm
            // Bridge brief single-frame optical sensor 0.0 misses while the fan is still active.
            (targetLevel == null || targetLevel > 0) &&
                lastFanSensorValidAt > 0L &&
                now - lastFanSensorValidAt <= FAN_SENSOR_DROPOUT_GRACE_MS &&
                lastFanSensorValidRpm in FAN_MIN_RUNNING_RPM..FAN_MAX_SANE_RPM -> lastFanSensorValidRpm
            else -> return null
        }

        if (!loggedFanSensorActive) {
            loggedFanSensorActive = true
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "Fan",
                "Fan optical sensor active: ${sensor.name} (${sensor.stringType}, rpm=$rpm)",
                context = context
            )
        }
        return FanState(
            rpm = rpm,
            targetLevel = targetLevel,
            source = "Sensor:$XIAOMI_FAN_SYNC_SENSOR_STRING_TYPE"
        )
    }

    private fun resolveOpticalFanSensor(context: Context?): Sensor? {
        if (fanSensorProbed) return fanSensor
        val ctx = context ?: return null
        synchronized(fanSensorLock) {
            if (fanSensorProbed) return fanSensor
            fanSensorProbed = true
            val appCtx = ctx.applicationContext ?: ctx
            val manager = runCatching {
                appCtx.getSystemService(SensorManager::class.java)
            }.getOrNull() ?: return null
            val found = runCatching {
                val allSensors = manager.getSensorList(Sensor.TYPE_ALL)
                allSensors.firstOrNull {
                    it.stringType == XIAOMI_FAN_SYNC_SENSOR_STRING_TYPE
                } ?: manager.getDefaultSensor(XIAOMI_FAN_SYNC_SENSOR_TYPE)?.takeIf { candidate ->
                    // Vendor sensor type IDs (e.g. 33171234) are reused across Xiaomi models:
                    // on fanless devices like Xiaomi M154FF (madrid), 33171234 is
                    // `xiaomi.sensor.phone_attitude`, NOT a fan tachometer.
                    val st = candidate.stringType.orEmpty().lowercase()
                    val nm = candidate.name.orEmpty().lowercase()
                    st == XIAOMI_FAN_SYNC_SENSOR_STRING_TYPE ||
                        "back_sync" in st || "back_sync" in nm ||
                        "sip1328" in nm || "fan" in st || "fan" in nm
                }
            }.getOrNull()
            if (found != null) {
                fanSensorManager = manager
                fanSensor = found
                ModuleLogger.xposed(
                    LogEntryLevel.INFO,
                    "Fan",
                    "Fan optical sensor discovered: ${found.name} (type=${found.type}, stringType=${found.stringType})",
                    context = appCtx
                )
            }
            return found
        }
    }

    private fun resolveImiSysfsFallback(): FanSource.Sysfs? {
        if (imiFallbackSysfsProbed) return imiFallbackSysfs
        synchronized(this) {
            if (imiFallbackSysfsProbed) return imiFallbackSysfs
            imiFallbackSysfsProbed = true
            imiFallbackSysfs = probeSysfsFanSource()
            return imiFallbackSysfs
        }
    }

    private fun resolveFanSource(context: Context? = null): FanSource? {
        fanSource?.let { return it }
        val now = SystemClock.elapsedRealtime()
        if (fanProbeAttempts > 0 && now - fanLastProbeAt < FAN_PROBE_RETRY_DELAY_MS) {
            return null
        }

        synchronized(this) {
            fanSource?.let { return it }
            val lockedNow = SystemClock.elapsedRealtime()
            if (fanProbeAttempts > 0 && lockedNow - fanLastProbeAt < FAN_PROBE_RETRY_DELAY_MS) {
                return null
            }

            fanProbeAttempts += 1
            fanLastProbeAt = lockedNow

            val (imiSource, imiClassMissing) = probeImiChargeFanSource()
            if (imiSource != null) {
                fanSource = imiSource
                return imiSource
            }

            // On non-Xiaomi ROMs where IMiCharge doesn't exist, or after the
            // brief cold-start retry budget is exhausted, run a single sysfs
            // discovery pass and then lock the final result (Sysfs or None).
            if (imiClassMissing || fanProbeAttempts >= FAN_PROBE_MAX_ATTEMPTS) {
                val resolved = probeSysfsFanSource() ?: FanSource.None.also {
                    val snapshot = collectFanFailureSnapshot(context)
                    ModuleLogger.xposed(
                        LogEntryLevel.WARN,
                        "Fan",
                        buildString {
                            append("No fan IMiCharge/sysfs source detected (imiMissing=$imiClassMissing, attempts=$fanProbeAttempts)")
                            if (snapshot.isNotEmpty()) append("\n$snapshot")
                        },
                        context = context
                    )
                }
                fanSource = resolved
                return resolved
            }

            return null
        }
    }

    /**
     * Runs once only when fan probing finds no valid RPM source. Lists candidate
     * fan/pwm/hwmon paths and relevant Xiaomi/sync/hall sensors for remote diagnosis.
     */
    private fun collectFanFailureSnapshot(context: Context?): String {
        val parts = ArrayList<String>()
        val fanHint = Regex("fan|pwm|tach|xm_power|qcom-battery", RegexOption.IGNORE_CASE)
        val sysMatches = ArrayList<String>()
        for (root in listOf("/sys/class", "/sys/devices/platform/soc", "/sys/devices/platform/odm")) {
            val entries = runCatching { File(root).listFiles() }.getOrNull() ?: continue
            for (entry in entries) {
                if (!fanHint.containsMatchIn(entry.name)) continue
                val attrs = runCatching {
                    entry.listFiles()?.map { it.name }?.sorted()?.take(10)
                }.getOrNull().orEmpty()
                sysMatches.add(
                    if (attrs.isNotEmpty()) "${entry.path}[${attrs.joinToString(",")}]"
                    else entry.path
                )
                if (sysMatches.size >= 10) break
            }
            if (sysMatches.size >= 10) break
        }
        if (sysMatches.isNotEmpty()) {
            parts.add("fanSysfs=${sysMatches.joinToString("; ")}")
        }

        val ctx = context?.applicationContext ?: context
        if (ctx != null) {
            val sensorHint = Regex("fan|sync|hall|rpm|tach|back|motor|xiaomi", RegexOption.IGNORE_CASE)
            val sensors = runCatching {
                val sm = ctx.getSystemService(SensorManager::class.java)
                sm?.getSensorList(Sensor.TYPE_ALL)
                    ?.filter {
                        sensorHint.containsMatchIn(it.name.orEmpty()) ||
                            sensorHint.containsMatchIn(it.stringType.orEmpty())
                    }
                    ?.take(16)
                    ?.map { "${it.name}(type=${it.type},str=${it.stringType})" }
            }.getOrNull().orEmpty()
            if (sensors.isNotEmpty()) {
                parts.add("fanSensors=${sensors.joinToString("; ")}")
            }
        }
        return parts.joinToString("\n")
    }

    private fun probeImiChargeFanSource(): Pair<FanSource.ImiCharge?, Boolean> {
        val candidate = try {
            val type = Class.forName("miui.util.IMiCharge")
            val getInstance = type.methods.firstOrNull {
                it.name == "getInstance" && it.parameterCount == 0
            } ?: run {
                Log.w(ThemeEntry.TAG, "IMiCharge.getInstance() not found; probing sysfs once")
                return null to true
            }
            val instance = getInstance.invoke(null) ?: run {
                Log.w(ThemeEntry.TAG, "IMiCharge.getInstance() returned null (attempt=$fanProbeAttempts)")
                return null to false
            }
            val getPathMethod = instance.javaClass.getMethod("getMiChargePath", String::class.java)
            FanSource.ImiCharge(instance, getPathMethod)
        } catch (t: ClassNotFoundException) {
            Log.i(ThemeEntry.TAG, "IMiCharge class absent; probing sysfs once")
            return null to true
        } catch (t: NoSuchMethodException) {
            Log.w(ThemeEntry.TAG, "IMiCharge.getMiChargePath missing; probing sysfs once")
            return null to true
        } catch (t: Throwable) {
            Log.w(
                ThemeEntry.TAG,
                "IMiCharge probe failed (${t.javaClass.simpleName}: ${t.message}, attempt=$fanProbeAttempts)"
            )
            return null to false
        }

        val speedRaw = invokeMiChargePath(candidate, "fan_real_speed")
        if (parseNonNegativeFanRpm(speedRaw) != null) {
            Log.i(ThemeEntry.TAG, "Fan source locked: IMiCharge (probe=${speedRaw?.trim()})")
            return candidate to false
        }

        val altRaw = invokeMiChargePath(candidate, "fan_speed")
        if (parseNonNegativeFanRpm(altRaw) != null) {
            Log.i(ThemeEntry.TAG, "Fan source locked: IMiCharge:fan_speed (probe=${altRaw?.trim()})")
            return candidate to false
        }

        Log.i(
            ThemeEntry.TAG,
            "IMiCharge fan_real_speed/fan_speed empty/unsupported (probe=${speedRaw?.trim()}, attempt=$fanProbeAttempts)"
        )
        return null to false
    }

    private fun probeSysfsFanSource(): FanSource.Sysfs? {
        var firstReadableNode: File? = null
        var firstReadableRpm = 0

        for (path in fanRpmNodes) {
            val file = File(path)
            val rpm = parseNonNegativeFanRpm(readFileTextIfExists(file)) ?: continue
            if (rpm >= FAN_MIN_RUNNING_RPM) {
                return lockSysfsFanSource(file, rpm)
            }
            if (firstReadableNode == null) {
                firstReadableNode = file
                firstReadableRpm = rpm
            }
        }

        for (file in scanFanSysfsRpmFiles()) {
            val rpm = parseNonNegativeFanRpm(readFileTextIfExists(file)) ?: continue
            if (rpm >= FAN_MIN_RUNNING_RPM) {
                return lockSysfsFanSource(file, rpm)
            }
            if (firstReadableNode == null) {
                firstReadableNode = file
                firstReadableRpm = rpm
            }
        }

        return firstReadableNode?.let { lockSysfsFanSource(it, firstReadableRpm) }
    }

    private fun lockSysfsFanSource(rpmFile: File, probeRpm: Int): FanSource.Sysfs {
        val levelFile = findSysfsFanLevelFile(rpmFile)
        val pwmDutyFile = findSysfsFanPwmDutyFile(rpmFile)
        Log.i(
            ThemeEntry.TAG,
            "Fan source locked: sysfs rpm=${rpmFile.path} (probe=$probeRpm) " +
                "level=${levelFile?.path ?: "none"} pwm=${pwmDutyFile?.path ?: "none"}"
        )
        return FanSource.Sysfs(rpmFile, levelFile, pwmDutyFile)
    }

    private fun findSysfsFanPwmDutyFile(rpmFile: File): File? {
        rpmFile.parentFile?.let { parent ->
            val sibling = File(parent, "pwm_duty")
            if (parseNonNegativeInt(readFileTextIfExists(sibling)) != null) {
                return sibling
            }
        }
        for (path in fanPwmDutyNodes) {
            val file = File(path)
            if (parseNonNegativeInt(readFileTextIfExists(file)) != null) {
                return file
            }
        }
        return null
    }

    private fun findSysfsFanLevelFile(rpmFile: File): File? {
        val parent = rpmFile.parentFile
        if (parent != null) {
            for (name in fanLevelFileNames) {
                val file = File(parent, name)
                if (parseFanLevel(readFileTextIfExists(file)) != null) {
                    return file
                }
            }
        }
        for (path in fanLevelNodes) {
            val file = File(path)
            if (parseFanLevel(readFileTextIfExists(file)) != null) {
                return file
            }
        }
        return null
    }

    private fun scanFanSysfsRpmFiles(): List<File> {
        val found = LinkedHashSet<File>()

        // 1. Standard Linux hwmon tachometer nodes: /sys/class/hwmon/hwmon*/fan*_input
        runCatching { File("/sys/class/hwmon").listFiles() }.getOrNull()?.forEach { hwmon ->
            runCatching { hwmon.listFiles() }.getOrNull()?.forEach { child ->
                val name = child.name.lowercase()
                if (child.isFile && name.startsWith("fan") && name.endsWith("_input")) {
                    found.add(child)
                }
            }
        }

        // 2. Xiaomi platform & xm_power fan directories (soc:xiaomi_fan, odm:xiaomi_fan, pwm_fan)
        for (parentPath in listOf(
            "/sys/devices/platform/soc",
            "/sys/devices/platform/odm",
            "/sys/class/xm_power/hw_monitor"
        )) {
            runCatching { File(parentPath).listFiles() }.getOrNull()?.forEach { sub ->
                val subName = sub.name.lowercase()
                if (sub.isDirectory && (subName.contains("fan") || subName.contains("cooler"))) {
                    collectFanFilesInDir(sub, found)
                }
            }
        }

        // 3. Vendor sysfs classes whose directory name identifies a fan or cooler
        runCatching { File("/sys/class").listFiles() }.getOrNull()?.forEach { classDir ->
            val clsName = classDir.name.lowercase()
            if (!(clsName.contains("fan") || clsName.contains("cooler"))) return@forEach
            collectFanFilesInDir(classDir, found)
            runCatching { classDir.listFiles() }.getOrNull()?.forEach { sub ->
                if (sub.isDirectory) {
                    collectFanFilesInDir(sub, found)
                }
            }
        }

        // 4. Thermal cooling_device* whose type mentions fan
        runCatching { File("/sys/class/thermal").listFiles() }.getOrNull()?.forEach { dir ->
            if (!dir.name.startsWith("cooling_device")) return@forEach
            val type = readFileTextIfExists(File(dir, "type"))?.trim()?.lowercase() ?: return@forEach
            if (type.contains("fan")) {
                collectFanFilesInDir(dir, found)
            }
        }

        return found.toList()
    }

    private fun collectFanFilesInDir(dir: File, out: MutableSet<File>) {
        for (name in fanRpmFileNames) {
            val candidate = File(dir, name)
            if (runCatching { candidate.isFile && candidate.canRead() }.getOrDefault(false)) {
                out.add(candidate)
            }
        }
    }

    private fun readFileTextIfExists(file: File): String? {
        if (!runCatching { file.isFile }.getOrDefault(false)) return null
        return runCatching { file.readText() }.getOrNull()
    }

    private fun invokeMiChargePath(source: FanSource.ImiCharge, name: String): String? {
        return runCatching {
            source.getPathMethod.invoke(source.instance, name)?.toString()
        }.getOrNull()
    }

    private fun parseNonNegativeFanRpm(raw: String?): Int? {
        val value = parseFirstNumber(raw)?.toInt() ?: return null
        return value.takeIf { it in 0..FAN_MAX_SANE_RPM }
    }

    private fun parseRunningFanRpm(raw: String?): Int? {
        val value = parseFirstNumber(raw)?.toInt() ?: return null
        return value.takeIf { it in FAN_MIN_RUNNING_RPM..FAN_MAX_SANE_RPM }
    }

    private fun parseFanLevel(raw: String?): Int? {
        val value = parseFirstNumber(raw)?.toInt() ?: return null
        return value.takeIf { it in FAN_LEVEL_MIN..FAN_LEVEL_MAX }
    }

    private fun parseNonNegativeInt(raw: String?): Int? {
        val value = parseFirstNumber(raw)?.toInt() ?: return null
        return value.takeIf { it >= 0 }
    }

    private fun parseFirstNumber(raw: String?): Double? {
        val match = numberRegex.find(raw.orEmpty()) ?: return null
        return match.value.toDoubleOrNull()
    }

    /**
     * Reads peak SoC / CPU die temperature in Celsius from cached thermal_zone
     * nodes discovered once per process. Excludes non-temperature zones like
     * Qualcomm's `socd` (state-of-charge drop) and PMIC/BCL/battery sensors.
     */
    fun readSocTempCelsius(): Double? {
        val files = resolveSocThermalFiles()
        if (files.isEmpty()) return null
        var maxTemp: Double? = null
        for (file in files) {
            val temp = parseThermalCelsius(readFileTextIfExists(file)) ?: continue
            if (maxTemp == null || temp > maxTemp) {
                maxTemp = temp
            }
        }
        return maxTemp
    }

    private fun resolveSocThermalFiles(): List<File> {
        socThermalFiles?.let { return it }
        synchronized(this) {
            socThermalFiles?.let { return it }
            val primary = ArrayList<File>()
            val primaryTypes = ArrayList<String>()
            val secondary = ArrayList<File>()
            val secondaryTypes = ArrayList<String>()
            val allZoneNotes = ArrayList<String>()
            val dirs = runCatching { File("/sys/class/thermal").listFiles() }.getOrNull()
            dirs?.forEach { dir ->
                if (!dir.name.startsWith("thermal_zone")) return@forEach
                val type = readFileTextIfExists(File(dir, "type"))?.trim()?.lowercase()
                if (type == null) {
                    if (allZoneNotes.size < 36) allZoneNotes.add("${dir.name}:type_unreadable")
                    return@forEach
                }
                val tempFile = File(dir, "temp")
                val rawTemp = readFileTextIfExists(tempFile)?.trim()
                val parsed = parseThermalCelsius(rawTemp)
                if (allZoneNotes.size < 36) {
                    allZoneNotes.add("$type=${rawTemp ?: "unreadable"}")
                }
                if (isExcludedSocThermalType(type)) return@forEach
                if (parsed == null) return@forEach

                when {
                    isPrimarySocThermalType(type) -> {
                        primary.add(tempFile)
                        primaryTypes.add(type)
                    }
                    isSecondarySocThermalType(type) -> {
                        secondary.add(tempFile)
                        secondaryTypes.add(type)
                    }
                }
            }
            val chosen = if (primary.isNotEmpty()) primary else secondary
            val chosenTypes = if (primary.isNotEmpty()) primaryTypes else secondaryTypes
            socThermalFiles = chosen
            if (chosen.isNotEmpty()) {
                ModuleLogger.xposed(
                    LogEntryLevel.INFO,
                    "Thermal",
                    "SoC thermal zones locked: count=${chosen.size} types=[${chosenTypes.take(10).joinToString(",")}]"
                )
            } else {
                ModuleLogger.xposed(
                    LogEntryLevel.WARN,
                    "Thermal",
                    buildString {
                        append("No readable SoC thermal zones found (dirReadable=${dirs != null})")
                        if (allZoneNotes.isNotEmpty()) {
                            append("\nzones: ${allZoneNotes.joinToString("; ")}")
                        }
                    }
                )
            }
            return chosen
        }
    }

    private fun isExcludedSocThermalType(type: String): Boolean {
        if (type == "socd" || type.startsWith("socd")) return true
        val blocked = listOf(
            "bcl", "vbat", "ibat", "batt", "pmic", "pm8", "pmr", "pmih",
            "usb", "chg", "charger", "skin", "board", "shell", "quiet",
            "xo", "modem", "mdm", "wifi", "cam", "flash", "display",
            "conn", "pa_therm", "ddr", "memory", "aoss", "nsp", "video"
        )
        return blocked.any { type.contains(it) }
    }

    private fun isPrimarySocThermalType(type: String): Boolean {
        return type.startsWith("cpuss-") ||
            type.startsWith("cpu-") ||
            type == "soc_thermal" ||
            type == "soc-thermal" ||
            type == "soc_max" ||
            type == "mtktscpu" ||
            type.startsWith("mtkts_cpu") ||
            type.startsWith("cpu_big") ||
            type.startsWith("cpu_mid") ||
            type.startsWith("cpu_little") ||
            type.startsWith("cpubig") ||
            type.contains("cpu_cluster") ||
            type.contains("big_cluster") ||
            type.contains("prime_cluster")
    }

    private fun isSecondarySocThermalType(type: String): Boolean {
        return type == "cpu_therm" ||
            type == "ap_ntc" ||
            type.startsWith("gpuss-") ||
            type.startsWith("tsens_tz_sensor") ||
            type.contains("cpu")
    }

    /**
     * Reads battery temperature (°C), charging-only power (W), and signed
     * charge/discharge power (+W charging, -W discharging) using Android's
     * standard sticky battery broadcast + BatteryManager API, with a cached
     * thermal_zone fallback for battery temperature.
     */
    fun readBatteryTelemetry(
        context: Context,
        needTemp: Boolean,
        needPower: Boolean,
        needSignedPower: Boolean = false
    ): BatteryTelemetry {
        if (!needTemp && !needPower && !needSignedPower) return BatteryTelemetry(null, null, null)

        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val tempCelsius = if (needTemp) {
            val extraTemp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?: Int.MIN_VALUE
            val fromBroadcast = if (extraTemp != Int.MIN_VALUE && extraTemp in -200..1000) {
                extraTemp / 10.0
            } else {
                null
            }
            val resolved = fromBroadcast ?: readFallbackBatteryTempCelsius()
            if (resolved == null && !loggedBatteryTempFailure) {
                loggedBatteryTempFailure = true
                val psDirs = runCatching {
                    File("/sys/class/power_supply").listFiles()?.map { it.name }?.sorted()?.take(16)
                }.getOrNull()?.joinToString(",") ?: "unreadable"
                ModuleLogger.xposed(
                    LogEntryLevel.WARN,
                    "Battery",
                    "Battery temp unavailable: intentNull=${intent == null}, extraTemp=$extraTemp, " +
                        "fallbackFile=${batteryThermalFile?.path ?: "none"}, power_supply=[$psDirs]",
                    context = context
                )
            }
            resolved
        } else {
            null
        }

        val powerSample = if (needPower || needSignedPower) {
            readBatteryPowerSample(context, intent)
        } else {
            null
        }
        val chargePowerWatts = if (needPower) powerSample?.chargeOnlyWatts else null
        val signedPowerWatts = if (needSignedPower) powerSample?.signedWatts else null

        return BatteryTelemetry(tempCelsius, chargePowerWatts, signedPowerWatts)
    }

    private data class PowerSample(
        val chargeOnlyWatts: Double?,
        val signedWatts: Double?
    )

    private fun readFallbackBatteryTempCelsius(): Double? {
        if (!batteryThermalProbed) {
            synchronized(this) {
                if (!batteryThermalProbed) {
                    batteryThermalProbed = true
                    val dirs = runCatching { File("/sys/class/thermal").listFiles() }.getOrNull()
                    batteryThermalFile = dirs?.firstOrNull { dir ->
                        dir.name.startsWith("thermal_zone") &&
                            readFileTextIfExists(File(dir, "type"))?.trim()
                                .equals("battery", ignoreCase = true)
                    }?.let { File(it, "temp") }
                        ?: File("/sys/class/power_supply/battery/temp").takeIf {
                            readFileTextIfExists(it) != null
                        }
                }
            }
        }
        val file = batteryThermalFile ?: return null
        return parseThermalCelsius(readFileTextIfExists(file))
    }

    private fun readBatteryPowerSample(context: Context, batteryIntent: Intent?): PowerSample? {
        val intent = batteryIntent ?: return null
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = plugged != 0 && (
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            )

        val rawVoltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val voltageV = when {
            rawVoltage > 100_000 -> rawVoltage / 1_000_000.0
            rawVoltage > 0 -> rawVoltage / 1_000.0
            else -> {
                logBatteryPowerFailureOnce(context, plugged, status, rawVoltage, Long.MIN_VALUE, Long.MIN_VALUE, "invalid_voltage")
                return null
            }
        }

        val bm = context.getSystemService(BatteryManager::class.java)
        var currentKnown = false
        var rawNow = Long.MIN_VALUE
        var rawAvg = Long.MIN_VALUE
        val currentUa = bm?.let {
            rawNow = it.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (rawNow != Long.MIN_VALUE && rawNow != 0L) {
                currentKnown = true
                rawNow
            } else {
                rawAvg = it.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
                if (rawAvg != Long.MIN_VALUE && rawAvg != 0L) {
                    currentKnown = true
                    rawAvg
                } else if (rawNow == 0L || rawAvg == 0L) {
                    currentKnown = true
                    0L
                } else {
                    Long.MIN_VALUE
                }
            }
        } ?: Long.MIN_VALUE

        if (!currentKnown || currentUa == Long.MIN_VALUE) {
            logBatteryPowerFailureOnce(context, plugged, status, rawVoltage, rawNow, rawAvg, "current_unavailable")
            val fullZero = if (charging && status == BatteryManager.BATTERY_STATUS_FULL) 0.0 else null
            return PowerSample(chargeOnlyWatts = fullZero, signedWatts = fullZero)
        }

        val currentA = abs(currentUa) / 1_000_000.0
        val magnitudeW = (voltageV * currentA).takeIf { it in 0.0..300.0 } ?: run {
            logBatteryPowerFailureOnce(context, plugged, status, rawVoltage, rawNow, rawAvg, "power_out_of_range(${voltageV * currentA}W)")
            return null
        }
        val chargeOnly = if (charging) magnitudeW else null
        val signed = when {
            magnitudeW < 0.05 -> 0.0
            charging -> magnitudeW
            else -> -magnitudeW
        }
        return PowerSample(chargeOnlyWatts = chargeOnly, signedWatts = signed)
    }

    private fun logBatteryPowerFailureOnce(
        context: Context,
        plugged: Int,
        status: Int,
        rawVoltage: Int,
        rawNow: Long,
        rawAvg: Long,
        reason: String
    ) {
        if (loggedBatteryPowerFailure) return
        loggedBatteryPowerFailure = true
        val sysVoltage = readFileTextIfExists(File("/sys/class/power_supply/battery/voltage_now"))?.trim()
        val sysCurrent = readFileTextIfExists(File("/sys/class/power_supply/battery/current_now"))?.trim()
        val sysAvg = readFileTextIfExists(File("/sys/class/power_supply/battery/current_avg"))?.trim()
        ModuleLogger.xposed(
            LogEntryLevel.WARN,
            "Battery",
            "Battery power unavailable ($reason): plugged=$plugged status=$status rawVoltage=$rawVoltage " +
                "bmNow=$rawNow bmAvg=$rawAvg | sysfs voltage_now='${sysVoltage ?: "unreadable"}' " +
                "current_now='${sysCurrent ?: "unreadable"}' current_avg='${sysAvg ?: "unreadable"}'",
            context = context
        )
    }

    private fun parseThermalCelsius(raw: String?): Double? {
        val value = parseFirstNumber(raw) ?: return null
        val celsius = when {
            value >= 1_000.0 -> value / 1_000.0
            value > 130.0 -> value / 10.0
            else -> value
        }
        return celsius.takeIf { it in 1.0..130.0 }
    }

    private const val MAX_SUPPORTED_CPU_CORES = 16
    private val cpuDirNameRegex = Regex("""^cpu(\d+)$""")

    /**
     * Returns total physical/present CPU core count (cached once per process,
     * and dynamically expanded if /proc/stat later reports a higher core ID).
     */
    fun cpuCoreCount(): Int {
        val cached = cachedCoreCount
        if (cached > 0) return cached
        val fromPresent = parseCpuPresentCount(
            readFileTextIfExists(File("/sys/devices/system/cpu/present"))
        ) ?: 0
        val fromPossible = parseCpuPresentCount(
            readFileTextIfExists(File("/sys/devices/system/cpu/possible"))
        ) ?: 0
        val fromCpuDirs = scanCpuDirCoreCount()
        val fromRuntime = Runtime.getRuntime().availableProcessors()
        val count = maxOf(fromPresent, fromPossible, fromCpuDirs, fromRuntime)
            .coerceIn(1, MAX_SUPPORTED_CPU_CORES)
        cachedCoreCount = count
        return count
    }

    private fun scanCpuDirCoreCount(): Int {
        val dirs = runCatching { File("/sys/devices/system/cpu").listFiles() }.getOrNull()
            ?: return 0
        var maxIdx = -1
        for (entry in dirs) {
            if (!entry.isDirectory) continue
            val match = cpuDirNameRegex.matchEntire(entry.name) ?: continue
            val idx = match.groupValues[1].toIntOrNull() ?: continue
            if (idx > maxIdx) maxIdx = idx
        }
        return if (maxIdx >= 0) maxIdx + 1 else 0
    }

    private fun parseCpuPresentCount(raw: String?): Int? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        var maxIdx = -1
        for (part in text.split(',')) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val dash = trimmed.indexOf('-')
            val hi = if (dash >= 0) {
                trimmed.substring(dash + 1).toIntOrNull()
            } else {
                trimmed.toIntOrNull()
            } ?: return null
            if (hi > maxIdx) maxIdx = hi
        }
        return if (maxIdx >= 0) maxIdx + 1 else null
    }

    /**
     * Reads per-core CPU utilization (%) via /proc/stat deltas, falling back to
     * cpufreq scaling ratio if /proc/stat is blocked by SELinux.
     */
    fun readCpuCoreUsages(): List<CpuCoreUsage> {
        val count = cpuCoreCount()
        readProcStatCoreUsages(count)?.let { return it }
        val fallback = readCpuFreqFallbackUsages(count)
        if (!loggedCpuFallbackDiag) {
            loggedCpuFallbackDiag = true
            val readableCount = fallback.count { it.percent != null }
            val procStatExists = runCatching { File("/proc/stat").exists() }.getOrDefault(false)
            val cpu0Cur = readFileTextIfExists(File("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq"))?.trim()
            val cpu0Max = readFileTextIfExists(File("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq"))?.trim()
            ModuleLogger.xposed(
                if (readableCount == 0) LogEntryLevel.WARN else LogEntryLevel.INFO,
                "CPU",
                "/proc/stat unavailable (exists=$procStatExists); cpufreq fallback readable=$readableCount/$count " +
                    "(cpu0 cur='${cpu0Cur ?: "unreadable"}', max='${cpu0Max ?: "unreadable"}')"
            )
        }
        return fallback
    }

    private fun readProcStatCoreUsages(initialCoreCount: Int): List<CpuCoreUsage>? {
        synchronized(coreStatLock) {
            val now = SystemClock.elapsedRealtime()
            val first = readProcStatSnapshot() ?: return null
            var coreCount = expandCoreCountFromSnapshot(initialCoreCount, first)
            if (prevCoreStats.isEmpty() || now - prevCoreStatsAt > 5_000L) {
                prevCoreStats = first
                prevCoreStatsAt = now
                // Brief delta window on initial/stale sample so the first render
                // quickly updates from 0% to real utilization.
                runCatching { Thread.sleep(80L) }
                val second = readProcStatSnapshot() ?: return null
                coreCount = expandCoreCountFromSnapshot(coreCount, second)
                val result = computeCoreDeltas(coreCount, first, second)
                prevCoreStats = second
                prevCoreStatsAt = SystemClock.elapsedRealtime()
                return result
            }
            val result = computeCoreDeltas(coreCount, prevCoreStats, first)
            prevCoreStats = first
            prevCoreStatsAt = now
            return result
        }
    }

    private fun expandCoreCountFromSnapshot(
        currentCount: Int,
        snapshot: Map<Int, CoreStatSample>
    ): Int {
        val maxIdx = snapshot.keys.maxOrNull() ?: return currentCount
        val needed = (maxIdx + 1).coerceIn(1, MAX_SUPPORTED_CPU_CORES)
        if (needed > currentCount) {
            cachedCoreCount = needed
            return needed
        }
        return currentCount
    }

    private fun computeCoreDeltas(
        coreCount: Int,
        prev: Map<Int, CoreStatSample>,
        curr: Map<Int, CoreStatSample>
    ): List<CpuCoreUsage> {
        val list = ArrayList<CpuCoreUsage>(coreCount)
        for (i in 0 until coreCount) {
            val p = prev[i]
            val c = curr[i]
            val pct = when {
                c == null -> 0.0 // core currently offline
                p == null -> 0.0 // core just came online; next tick computes full delta
                else -> {
                    val dTotal = c.total - p.total
                    val dIdle = (c.idle - p.idle).coerceAtLeast(0L)
                    if (dTotal > 0L) {
                        ((dTotal - dIdle).toDouble() / dTotal.toDouble() * 100.0)
                            .coerceIn(0.0, 100.0)
                    } else {
                        0.0
                    }
                }
            }
            list.add(CpuCoreUsage(i, pct))
        }
        return list
    }

    private fun readProcStatSnapshot(): Map<Int, CoreStatSample>? {
        return try {
            val file = File("/proc/stat")
            if (!file.isFile) return null
            val map = HashMap<Int, CoreStatSample>(12)
            file.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("cpu")) break
                    val match = coreStatLineRegex.matchEntire(line) ?: continue
                    val idx = match.groupValues[1].toIntOrNull() ?: continue
                    val parts = match.groupValues[2].trim().split(Regex("""\s+"""))
                    if (parts.size < 4) continue
                    val user = parts.getOrNull(0)?.toLongOrNull() ?: 0L
                    val nice = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                    val system = parts.getOrNull(2)?.toLongOrNull() ?: 0L
                    val idle = parts.getOrNull(3)?.toLongOrNull() ?: 0L
                    val iowait = parts.getOrNull(4)?.toLongOrNull() ?: 0L
                    val irq = parts.getOrNull(5)?.toLongOrNull() ?: 0L
                    val softirq = parts.getOrNull(6)?.toLongOrNull() ?: 0L
                    val steal = parts.getOrNull(7)?.toLongOrNull() ?: 0L
                    val idleAll = idle + iowait
                    val total = user + nice + system + idle + iowait + irq + softirq + steal
                    map[idx] = CoreStatSample(total, idleAll)
                }
            }
            map.takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readCpuFreqFallbackUsages(coreCount: Int): List<CpuCoreUsage> {
        val list = ArrayList<CpuCoreUsage>(coreCount)
        for (i in 0 until coreCount) {
            val base = "/sys/devices/system/cpu/cpu$i/cpufreq"
            val cur = readFileTextIfExists(File("$base/scaling_cur_freq"))?.trim()?.toDoubleOrNull()
            val max = readFileTextIfExists(File("$base/cpuinfo_max_freq"))?.trim()?.toDoubleOrNull()
                ?: readFileTextIfExists(File("$base/scaling_max_freq"))?.trim()?.toDoubleOrNull()
            val pct = if (cur != null && max != null && max > 0.0) {
                (cur / max * 100.0).coerceIn(0.0, 100.0)
            } else {
                null
            }
            list.add(CpuCoreUsage(i, pct))
        }
        return list
    }

    private data class PingEndpoint(val host: String, val port: Int)

    private val pingEndpoints = listOf(
        PingEndpoint("119.29.29.29", 53),
        PingEndpoint("223.5.5.5", 53),
        PingEndpoint("223.5.5.5", 443),
        PingEndpoint("1.1.1.1", 53),
        PingEndpoint("8.8.8.8", 53)
    )

    @Volatile
    private var cachedPingEndpoint: PingEndpoint? = null

    private val pingTimeRegex = Regex("""time=([0-9]+(?:\.[0-9]+)?)\s*ms""")

    private const val PING_TIMEOUT_MS = 800

    /**
     * Measures network round-trip latency (ms) via a lightweight TCP connect
     * to a cached Anycast DNS endpoint, falling back to ICMP ping if TCP is
     * blocked. Only called when the user selects the Ping curve and the sidebar
     * is visible.
     */
    fun readPingMs(): Double? {
        cachedPingEndpoint?.let { cached ->
            measureTcpRttMs(cached)?.let { return it }
            cachedPingEndpoint = null
        }

        for (endpoint in pingEndpoints) {
            val rtt = measureTcpRttMs(endpoint) ?: continue
            cachedPingEndpoint = endpoint
            return rtt
        }

        val icmp = measureIcmpPingMs("119.29.29.29")
            ?: measureIcmpPingMs("223.5.5.5")
        if (icmp == null && !loggedPingFailure) {
            loggedPingFailure = true
            ModuleLogger.xposed(
                LogEntryLevel.WARN,
                "Ping",
                "All TCP endpoints (${pingEndpoints.size}) and ICMP ping fallback failed"
            )
        }
        return icmp
    }

    private fun measureTcpRttMs(endpoint: PingEndpoint): Double? {
        return try {
            Socket().use { socket ->
                val startNs = SystemClock.elapsedRealtimeNanos()
                socket.connect(InetSocketAddress(endpoint.host, endpoint.port), PING_TIMEOUT_MS)
                val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000.0
                elapsedMs.takeIf { it in 0.5..9999.0 }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun measureIcmpPingMs(host: String): Double? {
        return try {
            val process = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "1", host)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            val match = pingTimeRegex.find(output) ?: return null
            match.groupValues[1].toDoubleOrNull()?.takeIf { it in 0.5..9999.0 }
        } catch (_: Throwable) {
            null
        }
    }
}
