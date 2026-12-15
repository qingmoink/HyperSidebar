package com.qingmoink.hypersidebar

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * New theme for the stock Game Turbo performance panel.
 *
 * The stock layout has two layers under perf_panel_root:
 *   fl_pag_layer      -- circular FPS orb / flame (FrameLayout)
 *   perf_panel_content -- top bar, usage row, mode toggle (not a LinearLayout)
 *
 * We keep perf_panel_content's child structure intact (the host positions its
 * children itself). fl_pag_layer is reused as the container for the new FPS
 * card: its old orb/flame children are hidden, tv_fps is moved into the card,
 * and the old usage-row top margin is reduced just enough to pay for the new
 * GPU/fan row. This avoids overlapping the CPU/memory row.
 */
internal class PanelTheme(private val root: ViewGroup) : View.OnAttachStateChangeListener {
    private data class FpsPoint(val fps: Float, val at: Long)

    private val main = Handler(Looper.getMainLooper())
    private val context = root.context
    private val density = context.resources.displayMetrics.density
    private val historyPrefs =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private var alive = false
    private var installed = false
    private var attempts = 0
    private var poll: ScheduledFuture<*>? = null

    private var gpuRoot: LinearLayout? = null
    private var gpuValue: TextView? = null
    private var gpuUnit: TextView? = null
    private var gpuBar: SegmentedBar? = null
    private var fanRoot: LinearLayout? = null
    private var fanValue: TextView? = null
    private var fanUnit: TextView? = null
    private var fanBar: SegmentedBar? = null
    private var nativeGpuWatcher: TextWatcher? = null

    private var fpsCard: FpsCardView? = null
    private var fpsWatcher: TextWatcher? = null
    private var currentFps: Float? = null
    private val fpsHistory = ArrayDeque<FpsPoint>()
    private var historyRestored = false
    private var historyGeneration = FpsRecorder.historyGeneration
    private var cpuCellRef: ViewGroup? = null
    private var nativeBarLogged = false

    @Volatile
    private var nativeGpuPercent: Double? = null

    @Volatile
    private var nativeGpuAt: Long = 0L

    private var reportedNativeCallback = false
    private var lastGpuSource: String? = null
    private var rowAdjustListener: ViewTreeObserver.OnPreDrawListener? = null
    private var rowAdjustIterations = 0
    private var balancedModeText: TextView? = null
    private var performanceModeText: TextView? = null
    private var modeGroup: RadioGroup? = null
    private var balanceModeButton: RadioButton? = null
    private var performanceModeButton: RadioButton? = null
    private var modeInitialized = false
    private var modeIsPerformance = true

    private val retry = Runnable { tryInstall() }
    private val modePoll = object : Runnable {
        override fun run() {
            if (!alive) return
            updateModePalette()
            main.postDelayed(this, 250L)
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        alive = true
        attempts = 0
        FpsRecorder.setPanelVisible(root.context, true)
        if (installed) {
            startPolling()
            startModePolling()
        } else {
            scheduleRetry(0L)
        }
    }

    override fun onViewDetachedFromWindow(v: View) {
        persistFpsHistory()
        FpsRecorder.setPanelVisible(root.context, false)
        alive = false
        stopPolling()
        main.removeCallbacks(modePoll)
        main.removeCallbacks(retry)
    }

    private fun scheduleRetry(delayMs: Long) {
        if (!alive || installed) return
        if (attempts++ > 120) {
            Log.w(ThemeEntry.TAG, "gave up waiting for the stock performance panel")
            return
        }
        main.removeCallbacks(retry)
        main.postDelayed(retry, delayMs)
    }

    private fun tryInstall() {
        if (!alive || installed) return

        val row = findViewById<ViewGroup>("ll_usage_row")
        val topBar = findViewById<View>("ll_top_bar")
        val stockFps = findViewById<FrameLayout>("fl_pag_layer")
        val nativeFps = findViewById<TextView>("tv_fps")

        if (row == null || topBar == null || stockFps == null || nativeFps == null ||
            row.childCount < 2 || row.height <= 0 || topBar.height <= 0
        ) {
            scheduleRetry(50L)
            return
        }

        if (!install(row, topBar, stockFps, nativeFps)) {
            scheduleRetry(100L)
            return
        }
        installed = true
        startModePolling()
        startPolling()
    }

    private fun install(
        row: ViewGroup,
        topBar: View,
        stockFps: FrameLayout,
        nativeFps: TextView
    ): Boolean {
        val originalChildren = ArrayList<View>(row.childCount)
        for (i in 0 until row.childCount) originalChildren.add(row.getChildAt(i))

        val cpuValueById = findViewByIdIn<TextView>(row, "tv_cpu_value")
        val childrenWithText = originalChildren.filterIsInstance<ViewGroup>()
            .filter { containsTextView(it) }
        val cpuCell = cpuValueById?.let { findDirectChild(row, it) }
            ?: childrenWithText.firstOrNull()
            ?: return false
        cpuCellRef = cpuCell

        val gpuValueById = findViewById<TextView>("tv_gpu_value")
        val nativeGpuCell = gpuValueById?.let { findDirectChild(row, it) }
            ?.takeIf { it !== cpuCell }

        val memoryCell = childrenWithText.firstOrNull {
            it !== cpuCell && it !== nativeGpuCell && hasMemoryLabel(it)
        } ?: childrenWithText.firstOrNull {
            it !== cpuCell && it !== nativeGpuCell
        } ?: return false

        val cpuTexts = textViews(cpuCell)
        val cpuValue = cpuValueById ?: cpuTexts.maxByOrNull { it.textSize }
        val cpuLabel = cpuTexts.firstOrNull {
            it !== cpuValue && it.text.toString().contains("cpu", ignoreCase = true)
        } ?: cpuTexts.firstOrNull { it !== cpuValue }

        val valueSize = cpuValue?.textSize ?: (20f * density)
        val labelSize = cpuLabel?.textSize ?: (11f * density)
        val valueColor = cpuValue?.currentTextColor ?: Color.WHITE
        val labelColor = cpuLabel?.currentTextColor ?: colorWithAlpha(valueColor, 0.72f)
        val typography = MetricTypography(
            labelSizePx = labelSize,
            labelColor = labelColor,
            labelTypeface = cpuLabel?.typeface,
            valueSizePx = valueSize,
            valueColor = valueColor,
            valueTypeface = cpuValue?.typeface
        )
        // Keep the GPU / fan typography identical to the stock CPU / memory
        // cells. Earlier builds reduced the new values to 70% so they fit;
        // that made GPU percentages and fan RPM look noticeably smaller.
        val metricTypography = typography

        val firstRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
        }
        val secondRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
        }

        val originalParams = originalChildren.associateWith { it.layoutParams }
        val cpuOldMargins = originalParams[cpuCell] as? ViewGroup.MarginLayoutParams
        fun customCellParams(): LinearLayout.LayoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = cpuOldMargins?.leftMargin ?: 0
                rightMargin = cpuOldMargins?.rightMargin ?: 0
            }
        row.removeAllViews()
        originalChildren.forEach { cell ->
            (cell.parent as? ViewGroup)?.removeView(cell)
        }

        addCell(firstRow, cpuCell, originalParams[cpuCell])
        addCell(firstRow, memoryCell, originalParams[memoryCell])

        // Always create our own GPU cell. The stock GPU cell can stay at 0% or
        // be hidden; its detached tv_gpu_value is still watched as an input.
        val gpuMetric = MetricFactory.create(
            context = context,
            labelText = "GPU",
            typography = metricTypography,
            initialValue = "无数据",
            unitText = "%"
        )
        gpuRoot = gpuMetric.root
        gpuValue = gpuMetric.value
        gpuUnit = gpuMetric.unit
        gpuBar = gpuMetric.bar
        renderGpu(null)
        addCustomCell(secondRow, gpuMetric.root, customCellParams())
        if (gpuValueById != null) {
            watchNativeGpu(gpuValueById)
        }

        val fanMetric = MetricFactory.create(
            context = context,
            labelText = "风扇",
            typography = metricTypography,
            initialValue = "无数据",
            unitText = "RPM"
        )
        fanRoot = fanMetric.root
        fanValue = fanMetric.value
        fanUnit = fanMetric.unit
        fanBar = fanMetric.bar
        renderFan(null)
        addCustomCell(secondRow, fanMetric.root, customCellParams())

        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        wrapper.addView(
            firstRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        wrapper.addView(
            secondRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = context.dp(2)
            }
        )
        val wrapperParams: ViewGroup.LayoutParams = if (row is LinearLayout) {
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        } else {
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        row.addView(wrapper, wrapperParams)

        // Replace the old FPS orb/flame inside fl_pag_layer. tv_fps is moved
        // into our card so the host keeps updating the displayed number.
        val card = FpsCardView(context, typography, nativeFps)
        fpsCard = card
        watchFps(nativeFps)
        restoreFpsHistory()

        val topBarLocation = IntArray(2)
        topBar.getLocationInWindow(topBarLocation)
        val layerLocation = IntArray(2)
        stockFps.getLocationInWindow(layerLocation)
        val initialTop = (topBarLocation[1] + topBar.height + context.dp(4) - layerLocation[1])
            .coerceAtLeast(context.dp(1))
        val cardLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            context.dp(84)
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            topMargin = initialTop
            leftMargin = context.dp(12)
            rightMargin = context.dp(12)
        }
        card.elevation = context.dp(2).toFloat()
        stockFps.clipChildren = false
        stockFps.clipToPadding = false
        stockFps.addView(card, cardLp)
        for (i in 0 until stockFps.childCount) {
            val child = stockFps.getChildAt(i)
            if (child !== card) child.visibility = View.GONE
        }
        stockFps.visibility = View.VISIBLE

        // Make the whole performance console scrollable, so the lower icon
        // grid is reachable even with the larger FPS card and the extra row.
        ensureScrollable()
        // Keep the original translucent/blurred panel background. Only force
        // the panel and its inner layer to clip to a matching rounded outline,
        // which removes the square corner seams without changing the fill.
        applyPanelCorners(stockFps)

        // Watch actual post-layout coordinates and pull ll_usage_row up until
        // it sits directly below the FPS card. A single delayed pass can run
        // before the ScrollView/RecyclerView settle and leave the old FPS gap.
        startRowAdjustment(row, topBar, stockFps, card)

        Log.i(
            ThemeEntry.TAG,
            "installed FPS card and metric rows: cpu=${cpuCell.javaClass.simpleName} " +
                "memory=${memoryCell.javaClass.simpleName} stockGpuText=${gpuValueById != null}"
        )
        return true
    }

    private fun startRowAdjustment(
        row: ViewGroup,
        topBar: View,
        layer: FrameLayout,
        card: View
    ) {
        if (rowAdjustListener != null) return
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!alive) return true
                val cardLp = card.layoutParams as? FrameLayout.LayoutParams ?: return true
                val rowLp = row.layoutParams as? ViewGroup.MarginLayoutParams ?: return true

                val topBarLocation = IntArray(2)
                topBar.getLocationInWindow(topBarLocation)
                val layerLocation = IntArray(2)
                layer.getLocationInWindow(layerLocation)
                val wantedCardTop = maxOf(
                    layerLocation[1] + context.dp(2),
                    topBarLocation[1] + topBar.height + context.dp(4)
                )
                val wantedTopMargin = (wantedCardTop - layerLocation[1]).coerceAtLeast(context.dp(1))
                val cardHeight = context.dp(84)
                val side = context.dp(12)
                var cardChanged = false
                if (cardLp.height != cardHeight || cardLp.topMargin != wantedTopMargin ||
                    cardLp.leftMargin != side || cardLp.rightMargin != side
                ) {
                    cardLp.height = cardHeight
                    cardLp.topMargin = wantedTopMargin
                    cardLp.leftMargin = side
                    cardLp.rightMargin = side
                    card.layoutParams = cardLp
                    card.requestLayout()
                    cardChanged = true
                }
                val barsReady = applyNativeBarGeometry()
                if (cardChanged || row.height <= 0 || card.height <= 0) return true

                val cardLocation = IntArray(2)
                card.getLocationInWindow(cardLocation)
                val rowLocation = IntArray(2)
                row.getLocationInWindow(rowLocation)
                val wantedRowTop = cardLocation[1] + card.height + context.dp(6)
                val diff = wantedRowTop - rowLocation[1]
                if (abs(diff) > context.dp(1)) {
                    val newMargin = maxOf(0, rowLp.topMargin + diff)
                    if (newMargin != rowLp.topMargin) {
                        rowLp.topMargin = newMargin
                        row.layoutParams = rowLp
                        row.requestLayout()
                        rowAdjustIterations++
                        if (rowAdjustIterations < 30) return true
                    }
                }
                if (!barsReady) return true

                Log.i(
                    ThemeEntry.TAG,
                    "FPS row gap settled: diff=$diff margin=${rowLp.topMargin} " +
                        "iterations=$rowAdjustIterations cardTop=${cardLocation[1]} " +
                        "cardHeight=${card.height} rowTop=${rowLocation[1]} " +
                        "bar=${gpuBar?.width}x${gpuBar?.height}"
                )
                rowAdjustListener?.let { listener ->
                    if (root.viewTreeObserver.isAlive) {
                        root.viewTreeObserver.removeOnPreDrawListener(listener)
                    }
                }
                rowAdjustListener = null
                return true
            }
        }
        rowAdjustListener = listener
        root.viewTreeObserver.addOnPreDrawListener(listener)
    }

    /**
     * Use the actual stock CPU bar geometry (width, height and resulting tick
     * pitch) for the GPU and fan bars. The CPU/memory bars are narrower than a
     * full half-column cell and have fine ~50-tick tracks; cloning these
     * measurements makes the new bars visually identical.
     */
    private fun applyNativeBarGeometry(): Boolean {
        val cell = cpuCellRef ?: return false
        val gpu = gpuBar ?: return false
        val fan = fanBar ?: return false
        if (cell.width <= 0 || cell.height <= 0) return false

        val nativeBar = findNativeBar(cell)
        val width = nativeBar?.width?.takeIf { it > 0 }
            ?: (cell.width * 0.67f).toInt()
        val height = nativeBar?.height?.takeIf { it > 0 }
            ?: context.dp(6)
        if (width <= 0 || height <= 0) return false

        var changed = false
        for (bar in listOf(gpu, fan)) {
            val lp = bar.layoutParams
            if (lp.width != width || lp.height != height) {
                lp.width = width
                lp.height = height
                bar.layoutParams = lp
                bar.requestLayout()
                changed = true
            }
        }
        if (!nativeBarLogged) {
            nativeBarLogged = true
            Log.i(
                ThemeEntry.TAG,
                "native bar geometry: width=$width height=$height found=${nativeBar != null} " +
                    "cell=${cell.width}x${cell.height}"
            )
        }
        return true
    }

    private fun findNativeBar(cell: ViewGroup): View? {
        var best: View? = null
        fun visit(v: View) {
            val noChildren = if (v is ViewGroup) v.childCount == 0 else true
            if (v !== cell && v !is TextView && noChildren &&
                v.width > 0 && v.height > 0 &&
                v.height <= cell.height * 0.5f &&
                v.width >= cell.width * 0.3f
            ) {
                if (best == null || v.width > best!!.width) best = v
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) visit(v.getChildAt(i))
            }
        }
        visit(cell)
        return best
    }

    private fun addCustomCell(row: LinearLayout, cell: View, params: LinearLayout.LayoutParams) {
        (cell.parent as? ViewGroup)?.removeView(cell)
        row.addView(cell, params)
    }

    /**
     * The stock lane (performance panel + RecyclerView grid) is already under a
     * ScrollView, but its child heights can be constrained to the viewport. Give
     * both the grid and the lane WRAP_CONTENT so the outer ScrollView owns the
     * vertical scrolling and the whole icon grid becomes reachable.
     */
    private fun ensureScrollable() {
        val grid = findViewById<View>("rv_game_toolbox_function")
            ?: findViewById<View>("rv_function")
            ?: return
        val lane = grid.parent as? LinearLayout ?: return
        val gridBefore = grid.layoutParams?.height
        val laneBefore = lane.layoutParams?.height

        setHeightWrap(grid)
        setHeightWrap(lane)
        scheduleBottomGap(grid, lane)

        // This is a RecyclerView in the stock layout. With a fixed height it
        // scrolls internally and the outer ScrollView never sees the lower rows.
        runCatching {
            grid.javaClass.getMethod("setNestedScrollingEnabled", Boolean::class.javaPrimitiveType)
                .invoke(grid, false)
        }
        runCatching {
            grid.javaClass.getMethod("setHasFixedSize", Boolean::class.javaPrimitiveType)
                .invoke(grid, false)
        }

        val parent = lane.parent as? ViewGroup
        var scroll: ViewGroup? = null
        if (parent is ScrollView) {
            parent.isFillViewport = true
            parent.isVerticalScrollBarEnabled = true
            parent.isNestedScrollingEnabled = true
            parent.requestLayout()
            scroll = parent
        } else if (parent != null &&
            parent.javaClass.name == "androidx.core.widget.NestedScrollView"
        ) {
            parent.isVerticalScrollBarEnabled = true
            parent.isNestedScrollingEnabled = true
            runCatching {
                parent.javaClass.getMethod("setFillViewport", Boolean::class.javaPrimitiveType)
                    .invoke(parent, true)
            }
            parent.requestLayout()
            scroll = parent
        } else if (parent != null) {
            // Fallback for a host that did not ship a ScrollView around lane.
            val index = parent.indexOfChild(lane)
            val laneParams = lane.layoutParams
            parent.removeView(lane)
            val newScroll = ScrollView(context).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = true
                addView(lane, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
            parent.addView(newScroll, index, laneParams)
            scroll = newScroll
        }

        Log.i(
            ThemeEntry.TAG,
            "scrollable console: scroll=${scroll?.javaClass?.name} " +
                "gridHeight=$gridBefore->${grid.layoutParams?.height} " +
                "laneHeight=$laneBefore->${lane.layoutParams?.height}"
        )
    }

    private fun applyPanelCorners(layer: View) {
        val targets = ArrayList<View>()
        var p: View? = layer
        var performancePanel: View? = null
        while (p != null) {
            if (p.javaClass.name.endsWith("PerformancePanelViewNew")) {
                performancePanel = p
                break
            }
            p = p.parent as? View
        }
        performancePanel?.let { targets.add(it) }
        val rootLayer = layer.parent as? View
        if (rootLayer != null && targets.none { it === rootLayer }) {
            targets.add(rootLayer)
        }
        if (targets.isEmpty()) return

        val radius = context.dp(22).toFloat()
        for (target in targets) {
            target.clipToOutline = true
            target.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val r = radius.coerceAtMost(minOf(view.width, view.height) / 2f)
                    outline.setRoundRect(0, 0, view.width, view.height, r)
                }
            }
        }
        Log.i(
            ThemeEntry.TAG,
            "original translucent panel kept; rounded outline clip applied: " +
                targets.joinToString { it.javaClass.simpleName }
        )
    }

    /**
     * The last icon row used to end right at the ScrollView edge. Measure the
     * gap between adjacent grid rows and give the lane the same amount of
     * bottom padding, so the final labels have breathing room identical to
     * the spacing between the rows.
     */
    private fun scheduleBottomGap(grid: View, lane: LinearLayout) {
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val gap = measureGridRowGap(grid)
                if (gap <= 0) return true
                if (lane.paddingBottom < gap) {
                    lane.setPadding(
                        lane.paddingLeft,
                        lane.paddingTop,
                        lane.paddingRight,
                        gap
                    )
                    lane.requestLayout()
                }
                Log.i(ThemeEntry.TAG, "console bottom gap: rowGap=$gap bottomPadding=${lane.paddingBottom}")
                if (grid.viewTreeObserver.isAlive) {
                    grid.viewTreeObserver.removeOnPreDrawListener(this)
                }
                return true
            }
        }
        grid.viewTreeObserver.addOnPreDrawListener(listener)
    }

    private fun measureGridRowGap(grid: View): Int {
        val group = grid as? ViewGroup ?: return 0
        val items = ArrayList<IntArray>()
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.visibility != View.VISIBLE || child.width <= 0 || child.height <= 0) continue
            items.add(intArrayOf(child.top, child.bottom))
        }
        if (items.size < 4) return 0
        items.sortBy { it[0] }

        val tolerance = context.dp(3)
        val rows = ArrayList<IntArray>()
        for (item in items) {
            val last = rows.lastOrNull()
            if (last == null || item[0] > last[0] + tolerance) {
                rows.add(intArrayOf(item[0], item[1]))
            } else if (item[1] > last[1]) {
                last[1] = item[1]
            }
        }
        if (rows.size < 2) return 0

        val gaps = ArrayList<Int>()
        for (i in 0 until rows.size - 1) {
            val gap = rows[i + 1][0] - rows[i][1]
            if (gap > 0) gaps.add(gap)
        }
        if (gaps.isEmpty()) return 0
        gaps.sort()
        return gaps[gaps.size / 2]
    }

    private fun setHeightWrap(view: View) {
        val lp = view.layoutParams ?: return
        val needsHeight = lp.height != ViewGroup.LayoutParams.WRAP_CONTENT
        val hasWeight = lp is LinearLayout.LayoutParams && lp.weight != 0f
        if (needsHeight || hasWeight) {
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            if (lp is LinearLayout.LayoutParams) lp.weight = 0f
            view.layoutParams = lp
            view.requestLayout()
        }
    }

    private fun addCell(row: LinearLayout, cell: View, oldParams: ViewGroup.LayoutParams?) {
        (cell.parent as? ViewGroup)?.removeView(cell)
        row.addView(cell, cellLayoutParams(cell, oldParams, density))
    }

    private fun cellLayoutParams(
        cell: View,
        oldParams: ViewGroup.LayoutParams?,
        density: Float
    ): LinearLayout.LayoutParams {
        val old = oldParams ?: cell.layoutParams
        val margins = old as? ViewGroup.MarginLayoutParams
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        if (margins != null) {
            lp.leftMargin = margins.leftMargin
            lp.rightMargin = margins.rightMargin
            lp.topMargin = margins.topMargin
            lp.bottomMargin = margins.bottomMargin
        } else {
            val side = (2f * density + 0.5f).toInt()
            lp.leftMargin = side
            lp.rightMargin = side
        }
        return lp
    }

    private fun watchNativeGpu(view: TextView) {
        if (nativeGpuWatcher != null) return
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val value = Telemetry.parsePercent(s?.toString())
                nativeGpuPercent = value
                nativeGpuAt = if (value != null) SystemClock.elapsedRealtime() else 0L
            }
        }
        nativeGpuWatcher = watcher
        view.addTextChangedListener(watcher)
        watcher.afterTextChanged(android.text.Editable.Factory.getInstance().newEditable(view.text ?: ""))
    }

    private fun watchFps(view: TextView) {
        if (fpsWatcher != null) return
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                currentFps = parseFps(s?.toString())
            }
        }
        fpsWatcher = watcher
        view.addTextChangedListener(watcher)
        currentFps = parseFps(view.text?.toString())
    }

    private fun parseFps(raw: String?): Float? {
        val match = Regex("""[0-9]+(?:\.[0-9]+)?""").find(raw.orEmpty()) ?: return null
        return match.value.toFloatOrNull()?.takeIf { it in 0f..240f }
    }

    private fun recordFpsSample() {
        if (historyGeneration != FpsRecorder.historyGeneration) {
            fpsHistory.clear()
            historyGeneration = FpsRecorder.historyGeneration
            fpsCard?.chart?.setSamples(emptyList())
            return
        }
        val fps = currentFps ?: return
        val now = System.currentTimeMillis()
        fpsHistory.addLast(FpsPoint(fps, now))
        while (fpsHistory.size > 60) fpsHistory.removeFirst()
        while (fpsHistory.isNotEmpty() && now - fpsHistory.first().at > FPS_WINDOW_MS) {
            fpsHistory.removeFirst()
        }
        fpsCard?.chart?.setSamples(fpsHistory.map { it.fps })
        persistFpsHistory()
    }

    /**
     * Keep the 1-minute chart across sidebar hide/show and even across a
     * securitycenter:ui process restart. Samples are stored with wall-clock
     * timestamps and filtered to the last 60 seconds when restored.
     */
    private fun restoreFpsHistory() {
        if (historyRestored) return
        historyRestored = true
        val raw = historyPrefs.getString(FPS_HISTORY_KEY, null) ?: return
        val now = System.currentTimeMillis()
        val restored = ArrayList<FpsPoint>()
        for (part in raw.split(';')) {
            val sep = part.indexOf(':')
            if (sep <= 0) continue
            val at = part.substring(0, sep).toLongOrNull() ?: continue
            val fps = part.substring(sep + 1).toFloatOrNull() ?: continue
            if (fps !in 0f..240f) continue
            val age = now - at
            if (age in 0..FPS_WINDOW_MS) restored.add(FpsPoint(fps, at))
        }
        if (restored.isEmpty()) return
        val points = restored.takeLast(60)
        fpsHistory.clear()
        fpsHistory.addAll(points)
        fpsCard?.chart?.setSamples(points.map { it.fps })
        Log.i(
            ThemeEntry.TAG,
            "restored FPS history: points=${points.size} ageMs=${now - points.last().at}"
        )
    }

    private fun persistFpsHistory() {
        if (historyGeneration != FpsRecorder.historyGeneration) {
            fpsHistory.clear()
            historyGeneration = FpsRecorder.historyGeneration
            return
        }
        if (fpsHistory.isEmpty()) return
        val raw = fpsHistory.joinToString(";") { "${it.at}:${it.fps}" }
        historyPrefs.edit().putString(FPS_HISTORY_KEY, raw).apply()
    }

    /** Called by the hook on PerformancePanelViewNew's (CPU%, GPU%, memory%) callbacks. */
    fun onNativeGpuSample(cpu: Int?, gpu: Int, memory: Int?) {
        if (gpu !in 0..100) return
        nativeGpuPercent = gpu.toDouble()
        nativeGpuAt = SystemClock.elapsedRealtime()
        if (!reportedNativeCallback) {
            reportedNativeCallback = true
            Log.i(
                ThemeEntry.TAG,
                "native GPU callback captured: cpu=$cpu gpu=$gpu memory=$memory"
            )
        }
    }

    private fun startPolling() {
        if (poll != null) return
        poll = executor.scheduleWithFixedDelay(
            { pollOnce() },
            200L,
            1000L,
            TimeUnit.MILLISECONDS
        )
    }

    private fun stopPolling() {
        poll?.cancel(false)
        poll = null
    }

    private fun pollOnce() {
        try {
            val driver = Telemetry.readGpuSample()
            val fan = Telemetry.readFan()
            main.post {
                if (!alive) return@post
                recordFpsSample()

                val now = SystemClock.elapsedRealtime()
                val native = nativeGpuPercent.takeIf { nativeGpuAt > 0L && now - nativeGpuAt < 2500L }
                val chosen = when {
                    native != null && native > 0.0 -> native
                    driver != null && driver.percent > 0.0 -> driver.percent
                    native != null -> native
                    driver != null -> driver.percent
                    else -> null
                }
                if (driver != null && driver.percent > 0.0 && driver.source != lastGpuSource) {
                    lastGpuSource = driver.source
                    Log.i(ThemeEntry.TAG, "GPU sysfs source=${driver.source} value=${driver.percent}")
                }
                renderGpu(chosen)
                renderFan(fan)
            }
        } catch (t: Throwable) {
            Log.w(ThemeEntry.TAG, "telemetry poll failed", t)
        }
    }

    private fun renderGpu(percent: Double?) {
        val view = gpuValue ?: return
        val bar = gpuBar ?: return
        if (percent == null || percent.isNaN()) {
            view.text = "无数据"
            view.alpha = 0.55f
            gpuUnit?.visibility = View.GONE
            bar.setMetric(0f, false)
            gpuRoot?.contentDescription = "GPU 利用率 无数据"
        } else {
            val value = percent.coerceIn(0.0, 100.0)
            view.text = "${Math.round(value)}"
            view.alpha = 1f
            gpuUnit?.visibility = View.VISIBLE
            bar.setMetric(value.toFloat() / 100f, true)
            gpuRoot?.contentDescription = "GPU 利用率 ${Math.round(value)}%"
        }
    }

    private fun renderFan(state: FanState?) {
        val view = fanValue ?: return
        val bar = fanBar ?: return
        val rpm = state?.rpm
        if (rpm == null) {
            view.text = "无数据"
            view.alpha = 0.55f
            fanUnit?.visibility = View.GONE
            bar.setMetric(0f, false)
            fanRoot?.contentDescription = "风扇转速 无数据"
        } else {
            view.text = "$rpm"
            view.alpha = 1f
            fanUnit?.visibility = View.VISIBLE
            val targetLevel = state.targetLevel
            val fraction = if (targetLevel != null) {
                targetLevel.coerceIn(0, FAN_LEVEL_MAX) / FAN_LEVEL_MAX.toFloat()
            } else {
                rpm.toFloat() / FAN_RPM_FALLBACK_FULL_SCALE
            }
            bar.setMetric(fraction.coerceIn(0f, 1f), true)
            fanRoot?.contentDescription = "风扇转速 $rpm RPM"
        }
    }

    private fun startModePolling() {
        main.removeCallbacks(modePoll)
        main.post(modePoll)
    }

    /**
     * The host's CPU/memory bars switch between a blue/cyan gradient in
     * balanced mode and an orange/red gradient in performance mode. The GPU
     * and fan bars are our own views, so follow the selected mode button.
     */
    fun onHostModeChanged() {
        updateModePalette()
    }

    private fun updateModePalette() {
        if (gpuBar == null || fanBar == null) return

        var selected: Boolean? = null
        if (modeGroup == null) modeGroup = findViewById<RadioGroup>("rg_mode")
        if (balanceModeButton == null) balanceModeButton = findViewById<RadioButton>("rb_balance")
        if (performanceModeButton == null) performanceModeButton = findViewById<RadioButton>("rb_performance")
        val balanceButton = balanceModeButton
        val performanceButton = performanceModeButton
        if (balanceButton != null && performanceButton != null) {
            val checkedId = modeGroup?.checkedRadioButtonId ?: -1
            selected = when {
                performanceButton.isChecked && !balanceButton.isChecked -> true
                balanceButton.isChecked && !performanceButton.isChecked -> false
                checkedId == performanceButton.id -> true
                checkedId == balanceButton.id -> false
                else -> null
            }
        }

        if (balancedModeText == null || performanceModeText == null) {
            val texts = textViews(root)
            if (balancedModeText == null) {
                balancedModeText = texts.firstOrNull {
                    it.text?.toString()?.contains("均衡") == true
                }
            }
            if (performanceModeText == null) {
                performanceModeText = texts.firstOrNull {
                    it !== balancedModeText &&
                        (it.text?.toString()?.contains("狂暴") == true ||
                            it.text?.toString()?.contains("性能") == true)
                }
            }
        }
        if (selected == null) {
            val balanced = balancedModeText ?: return
            val performance = performanceModeText ?: return
            val balancedSelected = isSelectedDeep(balanced)
            val performanceSelected = isSelectedDeep(performance)
            selected = when {
                performanceSelected && !balancedSelected -> true
                balancedSelected && !performanceSelected -> false
                else -> {
                    val diff = brightnessOf(performance.currentTextColor) -
                        brightnessOf(balanced.currentTextColor)
                    when {
                        diff >= 24 -> true
                        diff <= -24 -> false
                        else -> return
                    }
                }
            }
        }
        val finalSelected = selected ?: return
        if (modeInitialized && finalSelected == modeIsPerformance) return
        val changingMode = modeInitialized && finalSelected != modeIsPerformance
        modeInitialized = true
        modeIsPerformance = finalSelected
        if (changingMode) {
            // Copy the stock PerformanceUsageBarView mode-switch pop.
            gpuBar?.animateModeChange(finalSelected)
            fanBar?.animateModeChange(finalSelected)
        } else {
            gpuBar?.setPerformanceMode(finalSelected)
            fanBar?.setPerformanceMode(finalSelected)
        }
        fpsCard?.chart?.setPerformanceMode(finalSelected)
        Log.i(
            ThemeEntry.TAG,
            "bar palette mode=${if (finalSelected) "performance" else "balanced"}"
        )
    }

    private fun isSelectedDeep(view: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current.isSelected) return true
            current = current.parent as? View
        }
        return false
    }

    private fun brightnessOf(color: Int): Int {
        val luminance = (Color.red(color) * 299 +
            Color.green(color) * 587 +
            Color.blue(color) * 114) / 1000
        return luminance * Color.alpha(color) / 255
    }

    private fun <T : View> findViewById(name: String): T? {
        val resourceId = id(name)
        if (resourceId == 0) return null
        return root.findViewById(resourceId)
    }

    private fun <T : View> findViewByIdIn(parent: View, name: String): T? {
        val resourceId = id(name)
        if (resourceId == 0) return null
        return parent.findViewById(resourceId)
    }

    private fun id(name: String): Int =
        root.resources.getIdentifier(name, "id", ThemeEntry.TARGET_PACKAGE)

    private fun findDirectChild(row: ViewGroup, view: View): ViewGroup? {
        var current: View? = view
        while (current != null) {
            val parent = current.parent as? ViewGroup ?: return null
            if (parent === row) return current as? ViewGroup
            current = parent
        }
        return null
    }

    private fun containsTextView(group: ViewGroup): Boolean = textViews(group).isNotEmpty()

    private fun textViews(view: View): List<TextView> {
        val result = ArrayList<TextView>()
        fun visit(v: View) {
            if (v is TextView) result.add(v)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) visit(v.getChildAt(i))
            }
        }
        visit(view)
        return result
    }

    private fun hasMemoryLabel(group: ViewGroup): Boolean {
        return textViews(group).any { view ->
            val text = view.text?.toString()?.lowercase().orEmpty()
            text.contains("内存") || text.contains("memory") || text.contains("ram")
        }
    }

    private fun colorWithAlpha(color: Int, alpha: Float): Int {
        val a = (Color.alpha(color) * alpha).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    companion object {
        private const val FAN_LEVEL_MAX = 4
        private const val FAN_RPM_FALLBACK_FULL_SCALE = 22000f
        private const val FPS_WINDOW_MS = 60_000L
        private const val PREFS_NAME = "hgt_perftheme_history"
        private const val FPS_HISTORY_KEY = "fps_1min"

        private val executor: ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "hgt-perftheme").apply { isDaemon = true }
            }
    }
}
