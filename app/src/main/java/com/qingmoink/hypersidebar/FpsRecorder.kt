package com.qingmoink.hypersidebar

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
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
    private const val FPS_ANCHOR_GRACE_MS = 5_000L
    private const val FPS_MAX_POINTS = 120
    private const val SERVICE_CLASS = "com.miui.gamebooster.gbservices.FrameRateDataService"
    private const val SERVICE_DESCRIPTOR = "com.miui.gameturbo.active.IFrameRateDataService"
    private const val CALLBACK_DESCRIPTOR = "com.miui.gameturbo.active.IFrameRateDataCallback"
    private const val CONTROL_ACTION = "com.miui.gamebooster.action.FR_CTRL"
    private const val CURRENT_GAME_KEY = "current_game"
    private const val CURRENT_GAME_PID_KEY = "current_game_pid"
    private const val PAUSED_AT_KEY = "paused_at_ms"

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

    @Volatile
    private var inGameSession = false

    @Volatile
    private var activeChartMetric: ChartMetric = ChartMetric.DEFAULT

    private var currentGame: String? = null
    private var currentGamePid: Int? = null
    private var pausedAtMs: Long = 0L

    private var headlessContext: Context? = null
    private var headlessBound = false
    private var headlessServiceBinder: IBinder? = null

    private val headlessCallback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            return when (code) {
                INTERFACE_TRANSACTION -> {
                    reply?.writeString(CALLBACK_DESCRIPTOR)
                    true
                }
                IBinder.FIRST_CALL_TRANSACTION -> {
                    data.enforceInterface(CALLBACK_DESCRIPTOR)
                    val points = data.createIntArray()
                    reply?.writeNoException()
                    if (points != null && points.isNotEmpty()) {
                        onHeadlessFps(points.last().toFloat())
                    }
                    true
                }
                IBinder.FIRST_CALL_TRANSACTION + 1 -> {
                    data.enforceInterface(CALLBACK_DESCRIPTOR)
                    val fps = data.readInt()
                    reply?.writeNoException()
                    onHeadlessFps(fps.toFloat())
                    true
                }
                else -> super.onTransact(code, data, reply, flags)
            }
        }
    }

    private val headlessConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (!headlessBound || !inGameSession || activeChartMetric != ChartMetric.FPS || service == null) {
                unbindHeadlessFpsService()
                return
            }
            headlessServiceBinder = service
            if (!panelVisible) {
                registerHeadlessCallback(service)
            }
            Log.i(TAG, "headless FrameRateDataService connected")
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            headlessServiceBinder = null
        }
    }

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

    fun setActiveChartMetric(context: Context?, mode: ChartMetric) {
        val changed = activeChartMetric != mode
        activeChartMetric = mode
        if (context != null) {
            ChartRecorder.setActiveMode(context, mode)
        }
        if (inGameSession && context != null) {
            ensureForegroundRecorder(context)
        } else if (changed && mode != ChartMetric.FPS) {
            unbindHeadlessFpsService()
        }
    }

    fun hasActiveGameSession(): Boolean =
        inGameSession || primaryController != null || headlessBound || currentGame != null

    fun setPanelVisible(context: Context, visible: Boolean) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (visible) {
            checkActiveGameProcess(context)
            inGameSession = true
            panelVisible = true
            stopTicker()
        } else {
            panelVisible = false
            if (inGameSession) {
                ensureForegroundRecorder(context)
                startTickerIfNeeded()
            }
        }
    }

    /**
     * Called from the host container constructor and DockWindowManagerService
     * enterDockMode(game).
     * - Same game + same live process PID (e.g. returned from Home/QQ without
     *   killing the game): resume recording from where it paused and shift
     *   preserved timestamps by the pause duration.
     * - Different game, or game process was killed and restarted (PID changed):
     *   discard old history and redraw the 1-minute curve from scratch.
     */
    fun onGameContext(context: Context, game: String) {
        val store = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = store
        val previous = currentGame ?: store.getString(CURRENT_GAME_KEY, null)
        val previousPid = currentGamePid ?: store.getInt(CURRENT_GAME_PID_KEY, -1).takeIf { it > 0 }
        val newPid = findMainProcessPid(context, game)

        val pkgChanged = previous != null && previous != game
        val pidChanged = newPid != null && previousPid != null && newPid != previousPid

        if (pkgChanged || pidChanged) {
            reset(context)
            Log.i(
                TAG,
                "game changed or restarted ($previous[pid=$previousPid] -> $game[pid=$newPid]); cleared 1-min curve history"
            )
        } else if (previous == game) {
            resumeFromPauseIfNeeded(context, store, game, newPid ?: previousPid)
        }

        inGameSession = true
        currentGame = game
        val resolvedPid = newPid ?: previousPid
        currentGamePid = resolvedPid
        val editor = store.edit().putString(CURRENT_GAME_KEY, game)
        if (resolvedPid != null && resolvedPid > 0) {
            editor.putInt(CURRENT_GAME_PID_KEY, resolvedPid)
        }
        editor.apply()
        ensureForegroundRecorder(context)
    }

    /**
     * Verifies whether the active game's main process PID changed (e.g., game
     * was killed in background and relaunched, or crashed/restarted in place).
     */
    fun checkActiveGameProcess(context: Context) {
        val store = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = store
        val game = currentGame ?: store.getString(CURRENT_GAME_KEY, null) ?: return
        currentGame = game
        val newPid = findMainProcessPid(context, game) ?: return
        val knownPid = currentGamePid ?: store.getInt(CURRENT_GAME_PID_KEY, -1).takeIf { it > 0 }
        if (knownPid == null) {
            currentGamePid = newPid
            store.edit().putInt(CURRENT_GAME_PID_KEY, newPid).apply()
            resumeFromPauseIfNeeded(context, store, game, newPid)
            return
        }
        if (knownPid != newPid) {
            Log.i(TAG, "game process restarted ($game pid $knownPid -> $newPid); cleared 1-min curve history")
            reset(context)
            inGameSession = true
            currentGame = game
            currentGamePid = newPid
            store.edit()
                .putString(CURRENT_GAME_KEY, game)
                .putInt(CURRENT_GAME_PID_KEY, newPid)
                .apply()
        } else {
            resumeFromPauseIfNeeded(context, store, game, newPid)
        }
    }

    /**
     * Called when leaving Game Turbo mode (exitDockMode(1) or switching to a
     * non-game dock mode). Pauses background recording and unbinds the FPS
     * service without discarding history, so returning to the still-running
     * game resumes cleanly while restarting/killing it clears on next entry.
     */
    fun onGameSessionPause(context: Context?, reason: String) {
        if (!inGameSession && primaryController == null && !headlessBound) return
        val viewCtx = primaryView?.context
        val ctx = context ?: viewCtx ?: headlessContext
        inGameSession = false
        stopTicker()
        liveFps = null
        liveFpsAt = 0L
        ChartRecorder.pause()
        BypassChargeController.onGameSessionEnded(ctx)
        unbindHeadlessFpsService()
        primaryController?.let { cleanupController(it, viewCtx, ctx) }
        primaryController = null
        primaryView = null
        panelVisible = false
        if (pausedAtMs == 0L) {
            pausedAtMs = System.currentTimeMillis()
            val store = prefs ?: ctx?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (store != null) {
                prefs = store
                store.edit().putLong(PAUSED_AT_KEY, pausedAtMs).apply()
            }
        }
        Log.i(TAG, "game session paused ($reason); background recording stopped, history preserved")
    }

    /**
     * Called from the FrameRateViewController release hook.
     * While the game is in foreground and FPS curve is selected, we keep our
     * headless FrameRateDataService binding alive, cleanly detach the sidebar's
     * controller without calling stopService(), and reclaim the service callback
     * slot so background FPS sampling continues seamlessly.
     */
    fun onControllerRelease(controller: Any): ReleaseDecision {
        if (!inGameSession || activeChartMetric != ChartMetric.FPS) {
            return ReleaseDecision(skipOriginal = false, contextForRestart = null)
        }
        val view = findFrameRateView(controller)
        val context = view?.context ?: headlessContext
        if (context != null) {
            prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            bindHeadlessFpsService(context)
        }
        if (headlessBound) {
            val cleaned = cleanupController(controller, view?.context, context)
            if (cleaned) {
                registerHeadlessCallbackIfBound()
                Log.i(TAG, "sidebar FPS controller detached; headless recorder owns sampling")
                return ReleaseDecision(skipOriginal = true, contextForRestart = null)
            }
            return ReleaseDecision(skipOriginal = false, contextForRestart = context)
        }

        // Fallback if direct headless bind failed on an unusual ROM.
        if (primaryController == null) {
            if (view == null || context == null) {
                return ReleaseDecision(skipOriginal = false, contextForRestart = null)
            }
            primaryController = controller
            primaryView = view
            startTickerIfNeeded()
            Log.i(TAG, "persistent FPS controller retained for background recording")
            return ReleaseDecision(skipOriginal = true, contextForRestart = null)
        }
        if (controller === primaryController) {
            return ReleaseDecision(skipOriginal = true, contextForRestart = null)
        }

        val cleaned = cleanupController(controller, view?.context, primaryView?.context)
        if (cleaned) {
            Log.i(TAG, "extra FPS controller detached without pausing the sampling service")
            return ReleaseDecision(skipOriginal = true, contextForRestart = null)
        }
        return ReleaseDecision(skipOriginal = false, contextForRestart = context ?: primaryView?.context)
    }

    fun afterHostRelease(context: Context?) {
        if (!inGameSession || activeChartMetric != ChartMetric.FPS) return
        val ctx = context ?: primaryView?.context ?: headlessContext ?: return
        main.postDelayed({
            if (!inGameSession || activeChartMetric != ChartMetric.FPS) return@postDelayed
            runCatching {
                bindHeadlessFpsService(ctx)
                registerHeadlessCallbackIfBound()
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
        inGameSession = false
        stopTicker()
        liveFps = null
        liveFpsAt = 0L
        pausedAtMs = 0L
        historyGeneration++
        val viewCtx = primaryView?.context
        val ctx = context ?: viewCtx ?: headlessContext
        ChartRecorder.reset(ctx)
        BypassChargeController.onGameSessionEnded(ctx)
        unbindHeadlessFpsService()
        primaryController?.let { cleanupController(it, viewCtx, ctx) }
        primaryController = null
        primaryView = null
        panelVisible = false
        currentGame = null
        currentGamePid = null
        val store = prefs ?: ctx?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (store != null) {
            prefs = store
            store.edit()
                .remove(HISTORY_KEY)
                .remove(CURRENT_GAME_KEY)
                .remove(CURRENT_GAME_PID_KEY)
                .remove(PAUSED_AT_KEY)
                .apply()
        }
    }

    private fun ensureForegroundRecorder(context: Context) {
        if (!inGameSession) return
        val appCtx = context.applicationContext ?: context
        if (prefs == null) {
            prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        if (activeChartMetric == ChartMetric.FPS) {
            ChartRecorder.pause()
            bindHeadlessFpsService(appCtx)
            if (!panelVisible) {
                registerHeadlessCallbackIfBound()
            }
        } else {
            unbindHeadlessFpsService()
            ChartRecorder.setActiveMode(appCtx, activeChartMetric)
            ChartRecorder.onGameSessionActive(appCtx)
        }
    }

    private fun bindHeadlessFpsService(context: Context) {
        val appCtx = context.applicationContext ?: context
        headlessContext = appCtx
        if (headlessBound) {
            if (!panelVisible) {
                registerHeadlessCallbackIfBound()
            }
            return
        }
        val intent = Intent().setClassName("com.miui.securitycenter", SERVICE_CLASS)
        val bound = runCatching {
            appCtx.bindService(intent, headlessConnection, Context.BIND_AUTO_CREATE)
        }.onFailure {
            Log.w(TAG, "headless FrameRateDataService bind failed", it)
        }.getOrDefault(false)
        if (bound) {
            headlessBound = true
            Log.i(TAG, "headless FrameRateDataService bound for foreground FPS recording")
        }
    }

    private fun unbindHeadlessFpsService() {
        val wasBound = headlessBound
        headlessBound = false
        headlessServiceBinder = null
        if (!wasBound) return
        runCatching {
            headlessContext?.unbindService(headlessConnection)
        }.onFailure {
            Log.w(TAG, "headless FrameRateDataService unbind failed", it)
        }
    }

    private fun registerHeadlessCallbackIfBound() {
        val service = headlessServiceBinder ?: return
        if (!headlessBound || !inGameSession || activeChartMetric != ChartMetric.FPS) return
        registerHeadlessCallback(service)
    }

    private fun registerHeadlessCallback(service: IBinder) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR)
            data.writeStrongBinder(headlessCallback)
            service.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)
            reply.readException()
        } catch (t: Throwable) {
            Log.w(TAG, "register headless FPS callback failed", t)
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun onHeadlessFps(value: Float) {
        if (!value.isFinite() || value !in 0f..240f) return
        liveFps = value
        liveFpsAt = SystemClock.elapsedRealtime()
        main.post {
            if (inGameSession && !panelVisible && activeChartMetric == ChartMetric.FPS) {
                appendSample(value)
            }
        }
    }

    private fun resumeFromPauseIfNeeded(
        context: Context,
        store: SharedPreferences,
        game: String,
        pid: Int?
    ) {
        val pausedAt = if (pausedAtMs > 0L) pausedAtMs else store.getLong(PAUSED_AT_KEY, 0L)
        if (pausedAt <= 0L) return
        pausedAtMs = 0L
        store.edit().remove(PAUSED_AT_KEY).apply()
        val now = System.currentTimeMillis()
        val deltaMs = (now - pausedAt).coerceAtLeast(0L)
        if (deltaMs > 0L) {
            shiftFpsHistory(store, deltaMs, now)
            ChartRecorder.shiftTimestamps(context, deltaMs)
        }
        Log.i(TAG, "game session resumed ($game pid=$pid); paused ${deltaMs}ms, preserved 1-min curve")
    }

    private fun shiftFpsHistory(store: SharedPreferences, deltaMs: Long, now: Long) {
        val raw = store.getString(HISTORY_KEY, null) ?: return
        val shifted = ArrayList<Point>()
        for (part in raw.split(';')) {
            val sep = part.indexOf(':')
            if (sep <= 0) continue
            val at = part.substring(0, sep).toLongOrNull() ?: continue
            val fps = part.substring(sep + 1).toFloatOrNull() ?: continue
            if (fps !in 0f..240f) continue
            val newAt = at + deltaMs
            if (now - newAt in 0..(FPS_WINDOW_MS + FPS_ANCHOR_GRACE_MS)) {
                shifted.add(Point(fps, newAt))
            }
        }
        val trimmed = trimPoints(shifted, now)
        if (trimmed.isEmpty()) {
            store.edit().remove(HISTORY_KEY).apply()
        } else {
            val encoded = trimmed.joinToString(";") { "${it.at}:${it.fps}" }
            store.edit().putString(HISTORY_KEY, encoded).apply()
        }
    }

    private fun findMainProcessPid(context: Context, packageName: String): Int? {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return@runCatching null
            val procs = am.runningAppProcesses ?: return@runCatching null
            procs.firstOrNull { it.processName == packageName }?.pid
                ?: procs
                    .filter { it.pkgList?.contains(packageName) == true }
                    .minByOrNull { it.importance }
                    ?.pid
        }.getOrNull()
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
        val store = prefs
            ?: (headlessContext ?: primaryView?.context)?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?: return
        prefs = store
        val now = System.currentTimeMillis()
        val points = readPoints(store, now).toMutableList()
        if (points.isNotEmpty() && now - points.last().at < 450L) return
        points.add(Point(fps, now))
        val trimmed = trimPoints(points, now)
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
            if (now - at in 0..(FPS_WINDOW_MS + FPS_ANCHOR_GRACE_MS)) result.add(Point(fps, at))
        }
        return trimPoints(result, now)
    }

    private fun trimPoints(points: List<Point>, now: Long): List<Point> {
        val deque = ArrayDeque<Point>(points.size)
        for (pt in points) {
            if (now - pt.at in 0..(FPS_WINDOW_MS + FPS_ANCHOR_GRACE_MS)) {
                deque.addLast(pt)
            }
        }
        while (deque.size > FPS_MAX_POINTS) deque.removeFirst()
        while (deque.size >= 2 && now - deque[1].at > FPS_WINDOW_MS) {
            deque.removeFirst()
        }
        while (deque.isNotEmpty() && now - deque.first().at > FPS_WINDOW_MS + FPS_ANCHOR_GRACE_MS) {
            deque.removeFirst()
        }
        return deque.toList()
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

    private fun cleanupController(
        controller: Any,
        preferredContext: Context?,
        fallbackContext: Context? = null
    ): Boolean {
        runCatching { findHandler(controller)?.removeCallbacksAndMessages(null) }
        val connection = findServiceConnection(controller) ?: return false
        val candidates = LinkedHashSet<Context>()
        preferredContext?.let {
            candidates.add(it)
            it.applicationContext?.let(candidates::add)
        }
        fallbackContext?.let {
            candidates.add(it)
            it.applicationContext?.let(candidates::add)
        }
        if (candidates.isEmpty()) return false
        var lastError: Throwable? = null
        for (ctx in candidates) {
            try {
                ctx.unbindService(connection)
                return true
            } catch (t: Throwable) {
                lastError = t
            }
        }
        Log.w(TAG, "unbind FPS controller failed", lastError)
        return false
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
