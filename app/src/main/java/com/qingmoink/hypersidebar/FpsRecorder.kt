package com.qingmoink.hypersidebar

import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import java.lang.ref.WeakReference

/**
 * Keeps the original FrameRateViewController/FrameRateView alive after the
 * sidebar is closed, so the Game Turbo frame-rate service continues feeding
 * samples. The retained view's internal point list is sampled once a second
 * and appended to the same 1-minute SharedPreferences history used by the
 * on-screen chart.
 *
 * Later controllers (created when the sidebar is opened again) are detached
 * ourselves without pausing FrameRateDataService: only the first controller
 * keeps a persistent connection. This avoids the connection leak that the
 * "never release any controller" approach suffers from.
 */
internal object FpsRecorder {
    private const val TAG = "HGT-PerfTheme"
    private const val PREFS_NAME = "hgt_perftheme_history"
    private const val HISTORY_KEY = "fps_1min"
    private const val FPS_WINDOW_MS = 60_000L
    private const val SERVICE_CLASS = "com.miui.gamebooster.gbservices.FrameRateDataService"
    private const val CONTROL_ACTION = "com.miui.gamebooster.action.FR_CTRL"
    private const val CURRENT_GAME_KEY = "current_game"

    private data class Point(val fps: Float, val at: Long)

    data class ReleaseDecision(
        val skipOriginal: Boolean,
        val contextForRestart: Context?
    )

    private val main = Handler(Looper.getMainLooper())
    private var prefs: SharedPreferences? = null
    private var primaryController: Any? = null
    private var primaryView: View? = null
    private var panelVisible = false
    private var ticking = false
    private var liveFps: Float? = null
    private var liveFpsAt = 0L

    @Volatile
    var historyGeneration: Long = 0L
        private set

    private var currentGame: String? = null

    private val ticker = object : Runnable {
        override fun run() {
            if (primaryView == null || panelVisible) {
                ticking = false
                return
            }
            try {
                val nowElapsed = SystemClock.elapsedRealtime()
                val fps = if (liveFps != null && nowElapsed - liveFpsAt < 2500L) {
                    liveFps
                } else {
                    readCurrentFps(primaryView!!)
                }
                if (fps != null) appendSample(fps)
            } catch (t: Throwable) {
                Log.w(TAG, "FPS recorder sample failed", t)
            }
            main.postDelayed(this, 1000L)
        }
    }

    /**
     * Fallback data tap: FrameRateView.g(int[]) is the host's point-array
     * setter. Whenever it is called, remember the newest value as a candidate
     * for the background recorder.
     */
    fun onPoints(points: IntArray?) {
        if (points == null || points.isEmpty()) return
        val value = points.last().toFloat()
        if (value.isFinite() && value in 0f..240f) {
            liveFps = value
            liveFpsAt = SystemClock.elapsedRealtime()
        }
    }

    fun setPanelVisible(context: Context, visible: Boolean) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        panelVisible = visible
        if (visible) {
            stopTicker()
        } else {
            startTickerIfNeeded()
        }
    }

    /**
     * Called from the host container constructor. Keep the curve only when the
     * package is the same as the previous recorded game; a different game gets
     * a clean 1-minute curve.
     */
    fun onGameContext(context: Context, game: String) {
        val store = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = store
        val previous = currentGame ?: store.getString(CURRENT_GAME_KEY, null)
        currentGame = game
        if (previous == game) return

        historyGeneration++
        reset(context)
        store.edit()
            .putString(CURRENT_GAME_KEY, game)
            .remove(HISTORY_KEY)
            .apply()
        Log.i(TAG, "game changed ($previous -> $game); cleared FPS history")
    }

    /**
     * Called from the FrameRateViewController release hook.
     * First controller: keep it and its binding alive (the service keeps
     * sampling). Later controllers: clear their Handler, unbind their
     * ServiceConnection, and skip the host's release (which would pause the
     * shared service). If that cleanup fails, let the host release run and
     * resume sampling afterwards.
     */
    fun onControllerRelease(controller: Any): ReleaseDecision {
        val view = findFrameRateView(controller)
        val context = view?.context
        if (primaryController == null) {
            if (view == null || context == null) {
                return ReleaseDecision(skipOriginal = false, contextForRestart = null)
            }
            primaryController = controller
            primaryView = view
            prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            startTickerIfNeeded()
            Log.i(TAG, "persistent FPS controller retained for background recording")
            return ReleaseDecision(skipOriginal = true, contextForRestart = null)
        }
        if (controller === primaryController) {
            return ReleaseDecision(skipOriginal = true, contextForRestart = null)
        }

        val cleaned = cleanupController(controller, context)
        if (cleaned) {
            Log.i(TAG, "extra FPS controller detached without pausing the sampling service")
            return ReleaseDecision(skipOriginal = true, contextForRestart = null)
        }
        return ReleaseDecision(skipOriginal = false, contextForRestart = context ?: primaryView?.context)
    }

    fun afterHostRelease(context: Context?) {
        val ctx = context ?: primaryView?.context ?: return
        main.postDelayed({
            runCatching {
                val base = Intent().setClassName("com.miui.securitycenter", SERVICE_CLASS)
                ctx.startService(base)
                val control = Intent().setClassName("com.miui.securitycenter", SERVICE_CLASS)
                    .setAction(CONTROL_ACTION)
                    .putExtra("what", 3)
                ctx.startService(control)
                Log.i(TAG, "resumed FrameRateDataService sampling after extra controller release")
            }.onFailure {
                Log.w(TAG, "failed to resume FrameRateDataService", it)
            }
        }, 180L)
    }

    fun reset(context: Context?) {
        stopTicker()
        primaryController?.let { cleanupController(it, context ?: primaryView?.context) }
        primaryController = null
        primaryView = null
        panelVisible = false
    }

    private fun startTickerIfNeeded() {
        if (primaryView == null || panelVisible || ticking) return
        prefs = prefs ?: primaryView?.context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ticking = true
        main.removeCallbacks(ticker)
        main.postDelayed(ticker, 1000L)
    }

    private fun stopTicker() {
        main.removeCallbacks(ticker)
        ticking = false
    }

    private fun appendSample(fps: Float) {
        val store = prefs ?: primaryView?.context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
        prefs = store
        val now = System.currentTimeMillis()
        val points = readPoints(store, now).toMutableList()
        if (points.isNotEmpty() && now - points.last().at < 450L) return
        points.add(Point(fps, now))
        val trimmed = points.filter { now - it.at in 0..FPS_WINDOW_MS }.takeLast(60)
        if (trimmed.isEmpty()) return
        val encoded = trimmed.joinToString(";") { "${it.at}:${it.fps}" }
        store.edit().putString(HISTORY_KEY, encoded).apply()
    }

    private fun readPoints(store: SharedPreferences, now: Long): List<Point> {
        val raw = store.getString(HISTORY_KEY, null) ?: return emptyList()
        val result = ArrayList<Point>()
        for (part in raw.split(';')) {
            val sep = part.indexOf(':')
            if (sep <= 0) continue
            val at = part.substring(0, sep).toLongOrNull() ?: continue
            val fps = part.substring(sep + 1).toFloatOrNull() ?: continue
            if (fps !in 0f..240f) continue
            if (now - at in 0..FPS_WINDOW_MS) result.add(Point(fps, at))
        }
        return result
    }

    private fun readCurrentFps(view: View): Float? {
        val lists = ArrayList<List<*>>()
        runCatching {
            val field = view.javaClass.getDeclaredField("d")
            field.isAccessible = true
            (field.get(view) as? List<*>)?.let { lists.add(it) }
        }
        for (field in view.javaClass.declaredFields) {
            if (!List::class.java.isAssignableFrom(field.type)) continue
            runCatching {
                field.isAccessible = true
                val value = field.get(view) as? List<*> ?: return@runCatching
                if (lists.none { it === value }) lists.add(value)
            }
        }
        for (list in lists) {
            for (i in list.indices.reversed()) {
                val item = list[i]
                if (item is Number) {
                    val value = item.toFloat()
                    if (value.isFinite() && value in 0f..240f) return value
                }
            }
        }
        return null
    }

    private fun findFrameRateView(controller: Any): View? {
        for (field in controller.javaClass.declaredFields) {
            runCatching {
                field.isAccessible = true
                val value = field.get(controller) ?: return@runCatching
                val target = if (value is WeakReference<*>) value.get() else value
                if (target is View && target.javaClass.name.endsWith("FrameRateView")) {
                    return target
                }
            }
        }
        return null
    }

    private fun cleanupController(controller: Any, context: Context?): Boolean {
        runCatching { findHandler(controller)?.removeCallbacksAndMessages(null) }
        val connection = findServiceConnection(controller) ?: return false
        val ctx = context ?: return false
        return runCatching {
            ctx.unbindService(connection)
            true
        }.getOrElse {
            Log.w(TAG, "unbind extra FPS controller failed", it)
            false
        }
    }

    private fun findServiceConnection(controller: Any): ServiceConnection? {
        for (field in controller.javaClass.declaredFields) {
            if (!ServiceConnection::class.java.isAssignableFrom(field.type)) continue
            runCatching {
                field.isAccessible = true
                val value = field.get(controller)
                if (value is ServiceConnection) return value
            }
        }
        return null
    }

    private fun findHandler(controller: Any): Handler? {
        for (field in controller.javaClass.declaredFields) {
            if (Handler::class.java.isAssignableFrom(field.type)) {
                runCatching {
                    field.isAccessible = true
                    val value = field.get(controller)
                    if (value is Handler) return value
                }
            }
        }
        for (method in controller.javaClass.declaredMethods) {
            if (method.parameterCount != 0 || !Handler::class.java.isAssignableFrom(method.returnType)) continue
            runCatching {
                method.isAccessible = true
                val value = method.invoke(controller)
                if (value is Handler) return value
            }
        }
        return null
    }
}
