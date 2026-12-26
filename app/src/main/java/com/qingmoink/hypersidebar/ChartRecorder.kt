package com.qingmoink.hypersidebar

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Maintains rolling 1-minute history for custom chart modes (SoC temp, battery
 * temp, charging power, fan RPM, and Ping) across sidebar close/reopen.
 *
 * Background sampling runs ONLY while the user is inside an active game
 * session (tied to FpsRecorder's lifecycle) AND a non-FPS chart mode is
 * selected AND the sidebar is currently closed. Exiting or switching games
 * immediately stops the background sampler and clears the history.
 */
internal object ChartRecorder {
    private const val TAG = "HGT-PerfTheme"
    private const val PREFS_NAME = "hgt_perftheme_history"
    private const val WINDOW_MS = 60_000L
    private const val ANCHOR_GRACE_MS = 5_000L
    private const val MAX_POINTS = 120

    private data class Point(val value: Float, val at: Long)

    private val lock = Any()
    private val histories = HashMap<ChartMetric, ArrayDeque<Point>>()
    private val loadedModes = HashSet<ChartMetric>()

    private var appContext: Context? = null
    private var prefs: SharedPreferences? = null

    @Volatile
    private var activeMode: ChartMetric = ChartMetric.DEFAULT

    @Volatile
    private var panelVisible: Boolean = false

    @Volatile
    private var gameSessionActive: Boolean = false

    private var bgTask: ScheduledFuture<*>? = null
    private var bgTaskMode: ChartMetric? = null

    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "hgt-chart-recorder").apply { isDaemon = true }
    }

    fun setActiveMode(context: Context?, mode: ChartMetric) {
        synchronized(lock) {
            if (context != null) {
                appContext = context.applicationContext ?: context
                if (prefs == null) {
                    prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                }
            }
            activeMode = mode
            updateBackgroundTickerLocked()
        }
    }

    fun setPanelVisible(context: Context, visible: Boolean) {
        synchronized(lock) {
            appContext = context.applicationContext ?: context
            if (prefs == null) {
                prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }
            panelVisible = visible
            if (visible) {
                gameSessionActive = true
            }
            updateBackgroundTickerLocked()
        }
    }

    fun onGameSessionActive(context: Context) {
        synchronized(lock) {
            appContext = context.applicationContext ?: context
            if (prefs == null) {
                prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }
            gameSessionActive = true
            updateBackgroundTickerLocked()
        }
    }

    /**
     * Pauses background sampling when the user leaves the game without killing
     * it, preserving recorded points so resuming the same game continues from
     * where it left off.
     */
    fun pause() {
        synchronized(lock) {
            stopBackgroundTickerLocked()
            gameSessionActive = false
        }
    }

    /**
     * Shifts preserved sample timestamps forward by the pause duration so
     * points recorded before leaving the game do not expire while paused.
     */
    fun shiftTimestamps(context: Context?, deltaMs: Long) {
        if (deltaMs <= 0L) return
        synchronized(lock) {
            if (context != null) {
                appContext = context.applicationContext ?: context
            }
            val store = prefs ?: appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (store != null) prefs = store
            val now = System.currentTimeMillis()
            for (mode in ChartMetric.entries) {
                if (mode == ChartMetric.FPS) continue
                if (mode in loadedModes) {
                    val deque = histories[mode] ?: continue
                    if (deque.isEmpty()) continue
                    val shifted = ArrayDeque<Point>(deque.size)
                    for (pt in deque) {
                        val newAt = pt.at + deltaMs
                        if (now - newAt in 0..(WINDOW_MS + ANCHOR_GRACE_MS)) {
                            shifted.addLast(Point(pt.value, newAt))
                        }
                    }
                    deque.clear()
                    deque.addAll(shifted)
                    trimLocked(deque, now)
                    if (store != null) {
                        persistLocked(store, mode, deque)
                    }
                } else if (store != null) {
                    val raw = store.getString(prefKey(mode), null) ?: continue
                    val shifted = ArrayDeque<Point>()
                    for (part in raw.split(';')) {
                        val sep = part.indexOf(':')
                        if (sep <= 0) continue
                        val at = part.substring(0, sep).toLongOrNull() ?: continue
                        val value = part.substring(sep + 1).toFloatOrNull() ?: continue
                        if (!value.isFinite()) continue
                        val newAt = at + deltaMs
                        if (now - newAt in 0..(WINDOW_MS + ANCHOR_GRACE_MS)) {
                            shifted.addLast(Point(value, newAt))
                        }
                    }
                    trimLocked(shifted, now)
                    persistLocked(store, mode, shifted)
                }
            }
        }
    }

    fun reset(context: Context?) {
        synchronized(lock) {
            stopBackgroundTickerLocked()
            gameSessionActive = false
            panelVisible = false
            histories.clear()
            loadedModes.clear()
            val store = prefs ?: context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (store != null) {
                prefs = store
                val editor = store.edit()
                ChartMetric.entries.forEach { mode ->
                    if (mode != ChartMetric.FPS) {
                        editor.remove(prefKey(mode))
                    }
                }
                editor.apply()
            }
        }
    }

    fun appendSample(context: Context, mode: ChartMetric, value: Float): List<ChartSample> {
        if (mode == ChartMetric.FPS || !value.isFinite()) return emptyList()
        synchronized(lock) {
            appContext = context.applicationContext ?: context
            val store = prefs ?: appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (store != null) prefs = store

            val now = System.currentTimeMillis()
            val deque = ensureLoadedLocked(mode, store, now)
            if (deque.isEmpty() || now - deque.last().at >= 450L) {
                deque.addLast(Point(value, now))
            } else {
                deque.removeLast()
                deque.addLast(Point(value, now))
            }
            trimLocked(deque, now)
            if (store != null) {
                persistLocked(store, mode, deque)
            }
            return deque.map { ChartSample(it.value, it.at) }
        }
    }

    fun getSamples(context: Context, mode: ChartMetric): List<ChartSample> {
        if (mode == ChartMetric.FPS) return emptyList()
        synchronized(lock) {
            appContext = context.applicationContext ?: context
            val store = prefs ?: appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (store != null) prefs = store
            val now = System.currentTimeMillis()
            val deque = ensureLoadedLocked(mode, store, now)
            trimLocked(deque, now)
            return deque.map { ChartSample(it.value, it.at) }
        }
    }

    fun getLatestSample(context: Context, mode: ChartMetric, maxAgeMs: Long = 5_000L): Float? {
        if (mode == ChartMetric.FPS) return null
        synchronized(lock) {
            appContext = context.applicationContext ?: context
            val store = prefs ?: appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (store != null) prefs = store
            val now = System.currentTimeMillis()
            val deque = ensureLoadedLocked(mode, store, now)
            trimLocked(deque, now)
            val last = deque.lastOrNull() ?: return null
            return if (now - last.at in 0..maxAgeMs) last.value else null
        }
    }

    private fun updateBackgroundTickerLocked() {
        val shouldRun = gameSessionActive && !panelVisible && activeMode != ChartMetric.FPS && appContext != null
        if (shouldRun) {
            if (bgTask == null) {
                bgTaskMode = activeMode
                bgTask = executor.scheduleAtFixedRate(
                    { sampleOnceInBackground() },
                    0L,
                    1000L,
                    TimeUnit.MILLISECONDS
                )
            } else {
                val prevMode = bgTaskMode
                bgTaskMode = activeMode
                if (prevMode == ChartMetric.FAN_RPM && activeMode != ChartMetric.FAN_RPM && !panelVisible) {
                    Telemetry.releaseFanSensor()
                }
            }
        } else {
            stopBackgroundTickerLocked()
        }
    }

    private fun stopBackgroundTickerLocked() {
        val hadFanBgTask = bgTask != null && bgTaskMode == ChartMetric.FAN_RPM
        bgTask?.cancel(false)
        bgTask = null
        bgTaskMode = null
        if (hadFanBgTask && !panelVisible) {
            Telemetry.releaseFanSensor()
        }
    }

    private fun sampleOnceInBackground() {
        val ctx = appContext ?: return
        val mode = activeMode
        if (!gameSessionActive || panelVisible || mode == ChartMetric.FPS) {
            synchronized(lock) { stopBackgroundTickerLocked() }
            return
        }
        try {
            val value: Double? = when (mode) {
                ChartMetric.FPS -> null
                ChartMetric.SOC_TEMP -> Telemetry.readSocTempCelsius()
                ChartMetric.BATTERY_TEMP -> Telemetry.readBatteryTelemetry(
                    ctx,
                    needTemp = true,
                    needPower = false
                ).tempCelsius
                ChartMetric.CHARGE_POWER -> Telemetry.readBatteryTelemetry(
                    ctx,
                    needTemp = false,
                    needPower = false,
                    needSignedPower = true
                ).signedPowerWatts
                ChartMetric.FAN_RPM -> Telemetry.readFan(ctx)?.rpm?.toDouble()
                ChartMetric.PING -> Telemetry.readPingMs()
            }
            if (value != null && value.isFinite()) {
                appendSample(ctx, mode, value.toFloat())
            }
        } catch (t: Throwable) {
            Log.w(TAG, "background chart sample failed for ${mode.key}", t)
        }
    }

    private fun ensureLoadedLocked(
        mode: ChartMetric,
        store: SharedPreferences?,
        now: Long
    ): ArrayDeque<Point> {
        val deque = histories.getOrPut(mode) { ArrayDeque() }
        if (mode in loadedModes) return deque
        loadedModes.add(mode)
        val raw = store?.getString(prefKey(mode), null) ?: return deque
        for (part in raw.split(';')) {
            val sep = part.indexOf(':')
            if (sep <= 0) continue
            val at = part.substring(0, sep).toLongOrNull() ?: continue
            val value = part.substring(sep + 1).toFloatOrNull() ?: continue
            if (!value.isFinite()) continue
            if (now - at in 0..(WINDOW_MS + ANCHOR_GRACE_MS)) {
                deque.addLast(Point(value, at))
            }
        }
        trimLocked(deque, now)
        return deque
    }

    private fun trimLocked(deque: ArrayDeque<Point>, now: Long) {
        while (deque.size > MAX_POINTS) deque.removeFirst()
        // Keep one anchor point just outside the 60s left edge so the curve
        // crosses the left axis cleanly without leaving an empty margin.
        while (deque.size >= 2 && now - deque[1].at > WINDOW_MS) {
            deque.removeFirst()
        }
        while (deque.isNotEmpty() && now - deque.first().at > WINDOW_MS + ANCHOR_GRACE_MS) {
            deque.removeFirst()
        }
    }

    private fun persistLocked(
        store: SharedPreferences,
        mode: ChartMetric,
        deque: ArrayDeque<Point>
    ) {
        if (deque.isEmpty()) {
            store.edit().remove(prefKey(mode)).apply()
            return
        }
        val encoded = deque.joinToString(";") { "${it.at}:${it.value}" }
        store.edit().putString(prefKey(mode), encoded).apply()
    }

    private fun prefKey(mode: ChartMetric): String = "chart_1min_${mode.key}"
}
