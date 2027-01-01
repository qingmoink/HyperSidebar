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
import java.util.WeakHashMap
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
internal class PanelTheme(
    private val root: ViewGroup,
    initialMetrics: Set<SidebarMetric> = SidebarMetric.DEFAULT_ENABLED,
    initialDetailedCoreUsage: Boolean = false,
    initialChartMetric: ChartMetric = ChartMetric.DEFAULT,
    private val onAttachSync: (() -> Unit)? = null
) : View.OnAttachStateChangeListener {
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

    @Volatile
    private var visibleMetrics: Set<SidebarMetric> = initialMetrics

    @Volatile
    private var detailedCoreUsage: Boolean = initialDetailedCoreUsage

    @Volatile
    private var chartMetric: ChartMetric = initialChartMetric

    private var metricsWrapper: LinearLayout? = null
    private var savedMetricTypography: MetricTypography? = null
    private var cpuOrigParams: ViewGroup.LayoutParams? = null
    private var memoryOrigParams: ViewGroup.LayoutParams? = null
    private var customCellLeftMargin: Int = 0
    private var customCellRightMargin: Int = 0
    private var cpuCellRef: ViewGroup? = null
    private var memoryCellRef: ViewGroup? = null

    private var gpuMetric: MetricViews? = null
    private var fanMetric: MetricViews? = null
    private var socTempMetric: MetricViews? = null
    private var batteryTempMetric: MetricViews? = null
    private var chargePowerMetric: MetricViews? = null
    private val coreMetrics = ArrayList<MetricViews>()
    private var nativeGpuWatcher: TextWatcher? = null

    private var fpsCard: FpsCardView? = null
    private var fpsWatcher: TextWatcher? = null
    private var currentFps: Float? = null
    private val fpsHistory = ArrayDeque<FpsPoint>()
    private var historyRestored = false
    private var historyGeneration = FpsRecorder.historyGeneration
    private var nativeBarLogged = false
    private var cachedNativeBarWidth: Int = 0
    private var cachedNativeBarHeight: Int = 0

    @Volatile
    private var nativeGpuPercent: Double? = null

    @Volatile
    private var nativeGpuAt: Long = 0L

    private var reportedNativeCallback = false
    private var lastGpuSource: String? = null
    private var lastFanSource: String? = null
    private var fanShowingNoData = false
    private var socTempShowingNoData = false
    private var batteryTempShowingNoData = false
    private var chargePowerShowingNoData = false
    private var rowAdjustListener: ViewTreeObserver.OnPreDrawListener? = null
    private var rowAdjustIterations = 0
    private var balancedModeText: TextView? = null
    private var performanceModeText: TextView? = null
    private var modeGroup: RadioGroup? = null
    private var balanceModeButton: RadioButton? = null
    private var performanceModeButton: RadioButton? = null
    private var modeInitialized = false
    private var modeIsPerformance = true
    private var bypassCard: BypassPowerCardView? = null
    private val origSmallItemTopMargins = WeakHashMap<View, Int>()
    private var origGridPaddingBottom: Int? = null
    private var externalPalette: SidebarPalette? = null
    private var externalTypeface: android.graphics.Typeface? = null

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
        ChartRecorder.setActiveMode(root.context, chartMetric)
        ChartRecorder.setPanelVisible(root.context, true)
        onAttachSync?.invoke()
        if (installed) {
            fpsHistory.clear()
            historyRestored = false
            restoreFpsHistory()
            if (chartMetric == ChartMetric.FPS && fpsHistory.isEmpty()) {
                fpsCard?.chart?.setSamples(emptyList())
            }
            if (chartMetric != ChartMetric.FPS) {
                restoreCustomChartHistory(chartMetric)
            }
            refreshBypassStateAsync(animate = false)
            startPolling()
            startModePolling()
        } else {
            scheduleRetry(0L)
        }
    }

    override fun onViewDetachedFromWindow(v: View) {
        persistFpsHistory()
        SidebarBackground.releaseVideo(root)
        SidebarAppearance.onDetached(root)
        FpsRecorder.setPanelVisible(root.context, false)
        ChartRecorder.setPanelVisible(root.context, false)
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
        SidebarAppearance.registerPanelTheme(root, this)
        startModePolling()
        startPolling()
    }

    fun applyExternalAppearance(palette: SidebarPalette?, typeface: android.graphics.Typeface?) {
        externalPalette = palette
        externalTypeface = typeface
        fpsCard?.applyAppearance(palette, typeface)
        bypassCard?.applyAppearance(palette, typeface)
        val allMetrics = ArrayList<MetricViews>().apply {
            gpuMetric?.let { add(it) }
            fanMetric?.let { add(it) }
            socTempMetric?.let { add(it) }
            batteryTempMetric?.let { add(it) }
            chargePowerMetric?.let { add(it) }
            addAll(coreMetrics)
        }
        val orig = savedMetricTypography
        for (m in allMetrics) {
            val labelTf = typeface?.let {
                android.graphics.Typeface.create(it, orig?.labelTypeface?.style ?: android.graphics.Typeface.NORMAL)
            } ?: orig?.labelTypeface
            val valueTf = typeface?.let {
                android.graphics.Typeface.create(it, orig?.valueTypeface?.style ?: android.graphics.Typeface.BOLD)
            } ?: orig?.valueTypeface
            m.label.typeface = labelTf
            m.value.typeface = valueTf
            m.unit.typeface = labelTf
            if (palette != null) {
                m.label.setTextColor(palette.secondaryText)
                m.value.setTextColor(palette.primaryText)
                m.unit.setTextColor(palette.secondaryText)
                val r = if (palette.needsContrastShadow) 3.5f else 0f
                val sc = if (palette.needsContrastShadow) palette.shadowColor else Color.TRANSPARENT
                m.label.setShadowLayer(r, 0f, 1f, sc)
                m.value.setShadowLayer(r, 0f, 1f, sc)
                m.unit.setShadowLayer(r, 0f, 1f, sc)
            } else if (orig != null) {
                m.label.setTextColor(orig.labelColor)
                m.value.setTextColor(orig.valueColor)
                m.unit.setTextColor(orig.valueColor)
                m.label.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                m.value.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                m.unit.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            }
        }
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
        memoryCellRef = memoryCell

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
        // Keep all custom metric typography identical to the stock CPU / memory
        // cells so every item in the 2-column grid looks consistent.
        val metricTypography = typography
        savedMetricTypography = metricTypography

        val originalParams = originalChildren.associateWith { it.layoutParams }
        val cpuOldMargins = originalParams[cpuCell] as? ViewGroup.MarginLayoutParams
        cpuOrigParams = originalParams[cpuCell]
        memoryOrigParams = originalParams[memoryCell]
        customCellLeftMargin = cpuOldMargins?.leftMargin ?: 0
        customCellRightMargin = cpuOldMargins?.rightMargin ?: 0

        row.removeAllViews()
        originalChildren.forEach { cell ->
            (cell.parent as? ViewGroup)?.removeView(cell)
        }

        // Create all custom metric views once; rebuildMetricGrid() attaches only
        // the user-selected items in clean 2-column rows.
        // Match stock CPU/Memory behavior: show "0" + unit while fetching live data,
        // and only show "无数据" once a poll confirms the metric is unavailable.
        gpuMetric = MetricFactory.create(
            context = context,
            labelText = "GPU",
            typography = metricTypography,
            initialValue = "0",
            unitText = "%"
        )
        if (cachedGpuHasSampled && !cachedGpuHadData) {
            renderGpu(null)
        } else {
            renderMetricLoading(gpuMetric, "GPU 利用率", "%")
        }
        if (gpuValueById != null) {
            watchNativeGpu(gpuValueById)
        }

        fanMetric = MetricFactory.create(
            context = context,
            labelText = "风扇",
            typography = metricTypography,
            initialValue = "0",
            unitText = "RPM"
        )
        fanShowingNoData = false
        if (cachedFanHasSampled && !cachedFanHadData) {
            renderFan(null)
        } else {
            renderMetricLoading(fanMetric, "风扇转速", " RPM")
        }

        socTempMetric = MetricFactory.create(
            context = context,
            labelText = "SoC",
            typography = metricTypography,
            initialValue = "0",
            unitText = "°C"
        )
        socTempShowingNoData = false
        if (cachedSocTempHasSampled && !cachedSocTempHadData) {
            renderSocTemp(null)
        } else {
            renderMetricLoading(socTempMetric, "SoC 温度", "°C")
        }

        batteryTempMetric = MetricFactory.create(
            context = context,
            labelText = "电池",
            typography = metricTypography,
            initialValue = "0",
            unitText = "°C"
        )
        batteryTempShowingNoData = false
        if (cachedBatteryTempHasSampled && !cachedBatteryTempHadData) {
            renderBatteryTemp(null)
        } else {
            renderMetricLoading(batteryTempMetric, "电池温度", "°C")
        }

        chargePowerMetric = MetricFactory.create(
            context = context,
            labelText = "充电",
            typography = metricTypography,
            initialValue = "0",
            unitText = "W"
        )
        chargePowerShowingNoData = false
        if (cachedChargePowerHasSampled && !cachedChargePowerHadData) {
            renderChargePower(null)
        } else {
            renderMetricLoading(chargePowerMetric, "充电功率", "W")
        }

        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        metricsWrapper = wrapper
        rebuildMetricGrid()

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
        card.setMode(chartMetric)
        ChartRecorder.setActiveMode(context, chartMetric)
        watchFps(nativeFps)
        restoreFpsHistory()
        if (chartMetric != ChartMetric.FPS) {
            restoreCustomChartHistory(chartMetric)
        }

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
                val hasMetrics = detailedCoreUsage || visibleMetrics.isNotEmpty()
                if (cardChanged || (hasMetrics && row.height <= 0) || card.height <= 0) return true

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

                val sampleBar = allCustomBars().firstOrNull { it.width > 0 } ?: gpuMetric?.bar
                Log.i(
                    ThemeEntry.TAG,
                    "FPS row gap settled: diff=$diff margin=${rowLp.topMargin} " +
                        "iterations=$rowAdjustIterations cardTop=${cardLocation[1]} " +
                        "cardHeight=${card.height} rowTop=${rowLocation[1]} " +
                        "bar=${sampleBar?.width}x${sampleBar?.height} " +
                        "metrics=${SidebarMetric.encode(visibleMetrics)}"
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

    fun updateMetricConfig(
        metrics: Set<SidebarMetric>,
        detailedCores: Boolean,
        chart: ChartMetric = chartMetric
    ) {
        val metricsChanged = visibleMetrics != metrics || detailedCoreUsage != detailedCores
        val chartChanged = chartMetric != chart
        if (!metricsChanged && !chartChanged) return
        visibleMetrics = metrics
        detailedCoreUsage = detailedCores
        chartMetric = chart
        if (!installed) return
        if (metricsChanged) {
            rebuildMetricGrid()
            applyNativeBarGeometry()
            if (modeInitialized) {
                allCustomBars().forEach { it.setPerformanceMode(modeIsPerformance) }
            }
            updateModePalette()
        }
        if (chartChanged) {
            ChartRecorder.setActiveMode(context, chart)
            fpsCard?.setMode(chart)
            if (chart == ChartMetric.FPS) {
                fpsCard?.chart?.setSamples(fpsHistory.map { ChartSample(it.fps, it.at) })
            } else {
                restoreCustomChartHistory(chart)
            }
        }
    }

    private fun ensureCoreMetricsCreated(targetCount: Int = Telemetry.cpuCoreCount()): Boolean {
        if (coreMetrics.size >= targetCount) return false
        val typo = savedMetricTypography ?: return false
        for (i in coreMetrics.size until targetCount) {
            val metric = MetricFactory.create(
                context = context,
                labelText = "CPU$i",
                typography = typo,
                initialValue = "0",
                unitText = "%"
            )
            renderCoreCell(metric, i, 0.0)
            coreMetrics.add(metric)
        }
        return true
    }

    private fun customCellParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = customCellLeftMargin
            rightMargin = customCellRightMargin
        }

    private fun allCustomMetrics(): List<MetricViews> {
        val list = ArrayList<MetricViews>(5 + coreMetrics.size)
        gpuMetric?.let { list.add(it) }
        fanMetric?.let { list.add(it) }
        socTempMetric?.let { list.add(it) }
        batteryTempMetric?.let { list.add(it) }
        chargePowerMetric?.let { list.add(it) }
        list.addAll(coreMetrics)
        return list
    }

    private fun allCustomBars(): List<SegmentedBar> =
        allCustomMetrics().map { it.bar }

    private fun rebuildMetricGrid() {
        val wrapper = metricsWrapper ?: return
        wrapper.removeAllViews()
        listOfNotNull<View>(
            cpuCellRef,
            memoryCellRef,
            gpuMetric?.root,
            fanMetric?.root,
            socTempMetric?.root,
            batteryTempMetric?.root,
            chargePowerMetric?.root
        ).forEach { cell ->
            (cell.parent as? ViewGroup)?.removeView(cell)
        }
        coreMetrics.forEach { metric ->
            (metric.root.parent as? ViewGroup)?.removeView(metric.root)
        }

        if (detailedCoreUsage) {
            ensureCoreMetricsCreated()
            if (coreMetrics.isEmpty()) {
                wrapper.visibility = View.GONE
                return
            }
            wrapper.visibility = View.VISIBLE
            coreMetrics.chunked(2).forEachIndexed { rowIndex, pair ->
                val rowLayout = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isBaselineAligned = false
                }
                for (metric in pair) {
                    addCustomCell(rowLayout, metric.root, customCellParams())
                }
                if (pair.size == 1) {
                    rowLayout.addView(View(context), customCellParams())
                }
                wrapper.addView(
                    rowLayout,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (rowIndex > 0) topMargin = context.dp(2)
                    }
                )
            }
            return
        }

        val active = SidebarMetric.entries.filter { it in visibleMetrics }
        if (active.isEmpty()) {
            wrapper.visibility = View.GONE
            return
        }
        wrapper.visibility = View.VISIBLE

        active.chunked(2).forEachIndexed { rowIndex, pair ->
            val rowLayout = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false
            }
            for (metric in pair) {
                when (metric) {
                    SidebarMetric.CPU -> cpuCellRef?.let { addCell(rowLayout, it, cpuOrigParams) }
                    SidebarMetric.MEMORY -> memoryCellRef?.let { addCell(rowLayout, it, memoryOrigParams) }
                    SidebarMetric.GPU -> gpuMetric?.let { addCustomCell(rowLayout, it.root, customCellParams()) }
                    SidebarMetric.FAN -> fanMetric?.let { addCustomCell(rowLayout, it.root, customCellParams()) }
                    SidebarMetric.SOC_TEMP -> socTempMetric?.let { addCustomCell(rowLayout, it.root, customCellParams()) }
                    SidebarMetric.BATTERY_TEMP -> batteryTempMetric?.let { addCustomCell(rowLayout, it.root, customCellParams()) }
                    SidebarMetric.CHARGE_POWER -> chargePowerMetric?.let { addCustomCell(rowLayout, it.root, customCellParams()) }
                }
            }
            if (pair.size == 1) {
                rowLayout.addView(View(context), customCellParams())
            }
            wrapper.addView(
                rowLayout,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIndex > 0) topMargin = context.dp(2)
                }
            )
        }
    }

    /**
     * Use the actual stock CPU/memory bar geometry (width, height and resulting
     * tick pitch) for all custom metric bars so every row is visually identical.
     */
    private fun applyNativeBarGeometry(): Boolean {
        val bars = allCustomBars()
        if (bars.isEmpty()) return true
        val hasCustomVisible = detailedCoreUsage || visibleMetrics.any {
            it != SidebarMetric.CPU && it != SidebarMetric.MEMORY
        }
        if (!hasCustomVisible) return true

        val stockCell = cpuCellRef?.takeIf { it.width > 0 && it.height > 0 }
            ?: memoryCellRef?.takeIf { it.width > 0 && it.height > 0 }
        val fallbackCell = allCustomMetrics()
            .map { it.root }
            .firstOrNull { it.width > 0 && it.height > 0 }

        var width = cachedNativeBarWidth
        var height = cachedNativeBarHeight
        var foundNative = false
        if (stockCell != null) {
            val nativeBar = findNativeBar(stockCell)
            foundNative = nativeBar != null
            width = nativeBar?.width?.takeIf { it > 0 }
                ?: (stockCell.width * 0.67f).toInt()
            height = nativeBar?.height?.takeIf { it > 0 }
                ?: context.dp(6)
            if (width > 0 && height > 0) {
                cachedNativeBarWidth = width
                cachedNativeBarHeight = height
            }
        } else if ((width <= 0 || height <= 0) && fallbackCell != null) {
            width = (fallbackCell.width * 0.67f).toInt()
            height = context.dp(6)
        }
        if (width <= 0 || height <= 0) return false

        for (bar in bars) {
            val lp = bar.layoutParams
            if (lp.width != width || lp.height != height) {
                lp.width = width
                lp.height = height
                bar.layoutParams = lp
                bar.requestLayout()
            }
        }
        if (!nativeBarLogged) {
            nativeBarLogged = true
            val refCell = stockCell ?: fallbackCell
            Log.i(
                ThemeEntry.TAG,
                "native bar geometry: width=$width height=$height found=$foundNative " +
                    "cell=${refCell?.width}x${refCell?.height}"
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

        installBypassPowerCard(grid as? ViewGroup, lane)
    }

    private fun installBypassPowerCard(grid: ViewGroup?, lane: LinearLayout) {
        if (grid == null || bypassCard != null) return
        if (!BypassChargeController.isSupported(context)) return

        val gridIndex = lane.indexOfChild(grid)
        if (gridIndex < 0) return
        val gridLpInLane = grid.layoutParams

        val wrapper = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }
        lane.removeViewAt(gridIndex)
        wrapper.addView(
            grid,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val card = BypassPowerCardView(context) { targetEnabled ->
            executor.execute { BypassChargeController.setEnabled(context, targetEnabled) }
        }.apply {
            visibility = View.INVISIBLE
            setPerformanceMode(modeIsPerformance)
        }
        bypassCard = card
        wrapper.addView(
            card,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                context.dp(66)
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
        )
        lane.addView(wrapper, gridIndex, gridLpInLane)
        refreshBypassStateAsync(animate = false)

        var skipPreDrawCount = 0
        val layoutListener = ViewTreeObserver.OnPreDrawListener {
            val relaidOut = syncBypassCardGeometry(grid, card)
            if (relaidOut && skipPreDrawCount < 3) {
                skipPreDrawCount++
                false
            } else {
                skipPreDrawCount = 0
                true
            }
        }
        grid.viewTreeObserver.addOnPreDrawListener(layoutListener)
        Log.i(ThemeEntry.TAG, "bypass power card installed below network-accelerate row")
    }

    private fun syncBypassCardGeometry(grid: ViewGroup, card: BypassPowerCardView): Boolean {
        if (grid.width <= 0 || grid.childCount < 2 || grid.isLayoutRequested) return false
        val visibleChildren = ArrayList<View>(grid.childCount)
        for (i in 0 until grid.childCount) {
            val child = grid.getChildAt(i)
            if (child.visibility == View.VISIBLE && child.width > 0 && child.height > 0) {
                visibleChildren.add(child)
            }
        }
        if (visibleChildren.isEmpty()) return false

        val bigThreshold = grid.width / 3
        val bigCards = visibleChildren.filter { it.width > bigThreshold }
        val smallItems = visibleChildren.filter { it.width <= bigThreshold }
        if (bigCards.isEmpty()) return false

        val bigRows = groupByTopRow(bigCards)
        val lastBigRow = bigRows.lastOrNull() ?: return false

        // Use the last full 2-column big-card row as the reference for width, height, and
        // left/right column metrics so an odd single-card row (e.g. 3 big cards where small
        // items share the right half of row 2) can never skew height or alignment.
        val styleRow = bigRows.lastOrNull { it.size >= 2 } ?: lastBigRow
        val cardLeft = styleRow.minOf { it.left }
        val cardRight = if (styleRow.size >= 2) {
            styleRow.maxOf { it.right }
        } else {
            maxOf(bigCards.maxOf { it.right }, visibleChildren.maxOf { it.right })
        }
        val cardWidth = cardRight - cardLeft
        if (cardWidth <= 0) return false

        val rawCardHeight = styleRow.minOf { it.height }
        val maxSaneCardHeight = (grid.width * 0.45f).toInt().coerceAtLeast(context.dp(48))
        val cardHeight = rawCardHeight.coerceAtMost(maxSaneCardHeight)
        if (cardHeight <= 0) return false

        val sortedStyleRow = styleRow.sortedBy { it.left }
        val leftStockCard = sortedStyleRow.first()
        val rightStockCard = sortedStyleRow.getOrNull(1)
        if (leftStockCard is ViewGroup) {
            card.applyStyleFromStockCards(leftStockCard, rightStockCard, cardWidth, cardHeight)
        }

        // Partition small items into:
        // 1) sameRowSmallItems: share a GridLayoutManager row with an odd single-card
        //    lastBigRow (e.g. 3 big cards in a 4-column grid). When lastBigRow already has
        //    2 big cards, no small item can share its row. Use raw item.top (never subtract
        //    lp.topMargin) so pending/rebound margin changes can never pull a below-row item
        //    into sameRowSmallItems.
        // 2) belowSmallItems: strictly in rows below lastBigRow.
        val sameRowSmallItems = ArrayList<View>()
        val belowSmallItems = ArrayList<View>()
        if (lastBigRow.size < 2) {
            val lastBigRowTop = lastBigRow.minOf { it.top }
            val sameRowCutoff = lastBigRowTop + (cardHeight / 2).coerceAtLeast(context.dp(8))
            for (item in smallItems) {
                if (item.top < sameRowCutoff) {
                    sameRowSmallItems.add(item)
                } else {
                    belowSmallItems.add(item)
                }
            }
        } else {
            belowSmallItems.addAll(smallItems)
        }

        val stockRowGap = computeStockRowGap(bigRows, belowSmallItems)
        val anchorBottom = maxOf(
            lastBigRow.maxOf { it.bottom },
            sameRowSmallItems.maxOfOrNull { it.bottom } ?: 0
        )
        val targetTop = anchorBottom + stockRowGap
        val reservedSpace = cardHeight + stockRowGap

        val firstBelowSmallRow = findFirstSmallRowByColumn(
            belowSmallItems = belowSmallItems,
            anchorBottom = anchorBottom,
            stockRowGap = stockRowGap,
            reservedSpace = reservedSpace
        )

        var needGridRelayout = false
        for (item in smallItems) {
            val lp = item.layoutParams as? ViewGroup.MarginLayoutParams ?: continue
            val origTop = origSmallItemTopMargins.getOrPut(item) {
                if (lp.topMargin >= reservedSpace / 2) 0 else lp.topMargin
            }
            val wantedTop = if (item in firstBelowSmallRow) origTop + reservedSpace else origTop
            if (lp.topMargin != wantedTop) {
                lp.topMargin = wantedTop
                item.layoutParams = lp
                needGridRelayout = true
            }
        }

        val basePaddingBottom = origGridPaddingBottom ?: grid.paddingBottom.also {
            origGridPaddingBottom = it
        }
        val wantedPaddingBottom = if (belowSmallItems.isEmpty()) {
            maxOf(basePaddingBottom, reservedSpace + stockRowGap)
        } else {
            basePaddingBottom
        }
        if (grid.paddingBottom != wantedPaddingBottom) {
            grid.setPadding(
                grid.paddingLeft,
                grid.paddingTop,
                grid.paddingRight,
                wantedPaddingBottom
            )
            needGridRelayout = true
        }
        if (needGridRelayout) {
            grid.requestLayout()
        }

        val cardLp = card.layoutParams as? FrameLayout.LayoutParams ?: return needGridRelayout
        if (card.visibility != View.VISIBLE ||
            cardLp.width != cardWidth ||
            cardLp.height != cardHeight ||
            cardLp.leftMargin != cardLeft ||
            cardLp.topMargin != targetTop
        ) {
            cardLp.width = cardWidth
            cardLp.height = cardHeight
            cardLp.leftMargin = cardLeft
            cardLp.topMargin = targetTop
            card.layoutParams = cardLp
            card.visibility = View.VISIBLE
            card.requestLayout()
        }
        return needGridRelayout
    }

    private fun hasAppliedReservedMargin(view: View, reservedSpace: Int): Boolean {
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return false
        val origTop = origSmallItemTopMargins[view] ?: 0
        return lp.topMargin >= origTop + reservedSpace / 2
    }

    /**
     * Identifies the first small-icon row strictly below the big cards by selecting
     * the topmost item in each visual column (invariant to per-item topMargin changes
     * or RecyclerView ViewHolder rebinds during item click animations).
     */
    private fun findFirstSmallRowByColumn(
        belowSmallItems: List<View>,
        anchorBottom: Int,
        stockRowGap: Int,
        reservedSpace: Int
    ): Set<View> {
        if (belowSmallItems.isEmpty()) return emptySet()
        val colTol = (belowSmallItems.minOf { it.width } / 2).coerceAtLeast(context.dp(12))
        val columns = ArrayList<ArrayList<View>>()
        for (item in belowSmallItems.sortedBy { it.left + it.width / 2 }) {
            val cx = item.left + item.width / 2
            val col = columns.firstOrNull { existing ->
                val ex = existing[0].let { it.left + it.width / 2 }
                abs(cx - ex) <= colTol
            }
            if (col != null) {
                col.add(item)
            } else {
                columns.add(arrayListOf(item))
            }
        }

        val firstRow = HashSet<View>(columns.size * 2)
        val dupMaxTop = anchorBottom + stockRowGap + reservedSpace + context.dp(16)
        for (col in columns) {
            col.sortBy { it.top }
            val topItem = col[0]
            firstRow.add(topItem)
            val topHasReserved = hasAppliedReservedMargin(topItem, reservedSpace)
            for (idx in 1 until col.size) {
                val candidate = col[idx]
                val overlapsTop = candidate.top < topItem.bottom - context.dp(4)
                val isFadingMarginedTwin = !topHasReserved &&
                    hasAppliedReservedMargin(candidate, reservedSpace) &&
                    candidate.top <= dupMaxTop
                if (overlapsTop || isFadingMarginedTwin) {
                    firstRow.add(candidate)
                } else {
                    break
                }
            }
        }
        return firstRow
    }

    private fun groupByTopRow(views: List<View>): List<List<View>> {
        val sorted = views.sortedBy { it.top }
        val tolerance = context.dp(6)
        val rows = ArrayList<ArrayList<View>>()
        for (view in sorted) {
            val last = rows.lastOrNull()
            if (last == null || view.top > last.first().top + tolerance) {
                rows.add(arrayListOf(view))
            } else {
                last.add(view)
            }
        }
        return rows
    }

    private fun computeStockRowGap(bigRows: List<List<View>>, belowSmallItems: List<View>): Int {
        val maxReasonableGap = context.dp(32)
        if (bigRows.size >= 2) {
            val gap = bigRows[1].minOf { it.top } - bigRows[0].maxOf { it.bottom }
            if (gap in 1..maxReasonableGap) return gap
        }
        if (belowSmallItems.size >= 2) {
            val colTol = (belowSmallItems.minOf { it.width } / 2).coerceAtLeast(context.dp(12))
            val cols = ArrayList<ArrayList<View>>()
            for (item in belowSmallItems.sortedBy { it.left + it.width / 2 }) {
                val cx = item.left + item.width / 2
                val col = cols.firstOrNull { abs(cx - (it[0].left + it[0].width / 2)) <= colTol }
                if (col != null) col.add(item) else cols.add(arrayListOf(item))
            }
            for (col in cols) {
                if (col.size < 2) continue
                col.sortBy { it.top }
                val gap = col[1].top - col[0].bottom
                if (gap in 1..maxReasonableGap) return gap
            }
        }
        return context.dp(10)
    }

    private fun refreshBypassStateAsync(animate: Boolean) {
        if (bypassCard == null) return
        executor.execute {
            val enabled = BypassChargeController.isEnabled(context)
            main.post {
                if (alive && !BypassChargeController.recentlyToggled()) {
                    bypassCard?.setBypassEnabled(enabled, animate = animate)
                }
            }
        }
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

        val maxNormalGap = context.dp(40)
        val gaps = ArrayList<Int>()
        for (i in 0 until rows.size - 1) {
            val gap = rows[i + 1][0] - rows[i][1]
            if (gap in 1..maxNormalGap) gaps.add(gap)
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
            if (chartMetric == ChartMetric.FPS) {
                fpsCard?.chart?.setSamples(emptyList())
            }
            return
        }
        val fps = currentFps ?: return
        val now = System.currentTimeMillis()
        if (fpsHistory.isEmpty() || now - fpsHistory.last().at >= 450L) {
            fpsHistory.addLast(FpsPoint(fps, now))
        } else {
            fpsHistory.removeLast()
            fpsHistory.addLast(FpsPoint(fps, now))
        }
        trimFpsHistory(now)
        if (chartMetric == ChartMetric.FPS) {
            fpsCard?.chart?.setSamples(fpsHistory.map { ChartSample(it.fps, it.at) })
        }
        persistFpsHistory()
    }

    private fun trimFpsHistory(now: Long) {
        while (fpsHistory.size > FPS_MAX_POINTS) fpsHistory.removeFirst()
        while (fpsHistory.size >= 2) {
            val iter = fpsHistory.iterator()
            iter.next()
            val second = iter.next()
            if (now - second.at > FPS_WINDOW_MS) {
                fpsHistory.removeFirst()
            } else {
                break
            }
        }
        while (fpsHistory.isNotEmpty() && now - fpsHistory.first().at > FPS_WINDOW_MS + FPS_ANCHOR_GRACE_MS) {
            fpsHistory.removeFirst()
        }
    }

    /**
     * Keep the 1-minute chart across sidebar hide/show and even across a
     * securitycenter:ui process restart. Samples are stored with wall-clock
     * timestamps and filtered to the last 60 seconds when restored.
     */
    private fun restoreFpsHistory() {
        if (historyRestored) return
        historyRestored = true
        historyGeneration = FpsRecorder.historyGeneration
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
            if (age in 0..(FPS_WINDOW_MS + FPS_ANCHOR_GRACE_MS)) restored.add(FpsPoint(fps, at))
        }
        if (restored.isEmpty()) return
        fpsHistory.clear()
        fpsHistory.addAll(restored)
        trimFpsHistory(now)
        if (chartMetric == ChartMetric.FPS) {
            fpsCard?.chart?.setSamples(fpsHistory.map { ChartSample(it.fps, it.at) })
        }
        Log.i(
            ThemeEntry.TAG,
            "restored FPS history: points=${fpsHistory.size} ageMs=${fpsHistory.lastOrNull()?.let { now - it.at } ?: -1}"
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
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "GPU",
                "Native GPU callback captured: cpu=$cpu gpu=$gpu memory=$memory",
                context = context
            )
        }
    }

    private fun startPolling() {
        if (poll != null) return
        poll = executor.scheduleWithFixedDelay(
            { pollOnce() },
            0L,
            1000L,
            TimeUnit.MILLISECONDS
        )
    }

    private fun stopPolling() {
        poll?.cancel(false)
        poll = null
        if (chartMetric != ChartMetric.FAN_RPM) {
            Telemetry.releaseFanSensor()
        }
    }

    private fun pollOnce() {
        try {
            val chartMode = chartMetric
            val detailed = detailedCoreUsage
            val active = visibleMetrics

            val needGpu = !detailed && SidebarMetric.GPU in active
            val needFan = (!detailed && SidebarMetric.FAN in active) || chartMode == ChartMetric.FAN_RPM
            val needSocTemp = (!detailed && SidebarMetric.SOC_TEMP in active) || chartMode == ChartMetric.SOC_TEMP
            val needBatteryTemp = (!detailed && SidebarMetric.BATTERY_TEMP in active) || chartMode == ChartMetric.BATTERY_TEMP
            val needChargePower = !detailed && SidebarMetric.CHARGE_POWER in active
            val needSignedPower = chartMode == ChartMetric.CHARGE_POWER
            val needPing = chartMode == ChartMetric.PING

            val cores = if (detailed) Telemetry.readCpuCoreUsages() else null
            val now = SystemClock.elapsedRealtime()
            val native = if (needGpu) {
                nativeGpuPercent.takeIf { nativeGpuAt > 0L && now - nativeGpuAt < 2500L }
            } else {
                null
            }
            val driver = if (needGpu && (native == null || native <= 0.0)) {
                Telemetry.readGpuSample(context)
            } else {
                null
            }
            val fan = if (needFan) {
                Telemetry.readFan(context)
            } else {
                Telemetry.releaseFanSensor()
                null
            }
            val socTemp = if (needSocTemp) Telemetry.readSocTempCelsius() else null
            val battery = if (needBatteryTemp || needChargePower || needSignedPower) {
                Telemetry.readBatteryTelemetry(
                    context = context,
                    needTemp = needBatteryTemp,
                    needPower = needChargePower,
                    needSignedPower = needSignedPower
                )
            } else {
                null
            }
            val pingMs = if (needPing) Telemetry.readPingMs() else null
            val bypassLive = if (bypassCard != null && !BypassChargeController.recentlyToggled()) {
                BypassChargeController.isEnabled(context)
            } else {
                null
            }

            main.post {
                if (!alive) return@post
                if (bypassLive != null && !BypassChargeController.recentlyToggled()) {
                    bypassCard?.setBypassEnabled(bypassLive, animate = true)
                }
                recordFpsSample()

                if (chartMode != ChartMetric.FPS && chartMode == chartMetric) {
                    renderCustomChart(
                        mode = chartMode,
                        socTemp = socTemp,
                        batteryTemp = battery?.tempCelsius,
                        chargePower = battery?.signedPowerWatts,
                        fanRpm = fan?.rpm,
                        pingMs = pingMs
                    )
                }

                if (detailed && detailedCoreUsage && cores != null) {
                    renderCpuCores(cores)
                } else if (!detailed && !detailedCoreUsage) {
                    if (needGpu) {
                        val chosen = when {
                            native != null && native > 0.0 -> native
                            driver != null && driver.percent > 0.0 -> driver.percent
                            native != null -> native
                            driver != null -> driver.percent
                            else -> null
                        }
                        if (driver != null && driver.percent > 0.0 && driver.source != lastGpuSource) {
                            lastGpuSource = driver.source
                            ModuleLogger.xposed(
                                LogEntryLevel.INFO,
                                "GPU",
                                "GPU sysfs source=${driver.source} value=${driver.percent}",
                                context = context
                            )
                        }
                        cachedGpuHadData = chosen != null && !chosen.isNaN()
                        cachedGpuHasSampled = true
                        renderGpu(chosen)
                    }
                    if (SidebarMetric.FAN in active) {
                        if (fan != null && fan.source != null && fan.source != lastFanSource) {
                            lastFanSource = fan.source
                            ModuleLogger.xposed(
                                LogEntryLevel.INFO,
                                "Fan",
                                "Fan source=${fan.source} rpm=${fan.rpm} level=${fan.targetLevel}",
                                context = context
                            )
                        }
                        cachedFanHadData = fan?.rpm != null
                        cachedFanHasSampled = true
                        renderFan(fan)
                    }
                    if (SidebarMetric.SOC_TEMP in active) {
                        cachedSocTempHadData = socTemp != null && !socTemp.isNaN()
                        cachedSocTempHasSampled = true
                        renderSocTemp(socTemp)
                    }
                    if (SidebarMetric.BATTERY_TEMP in active) {
                        val battTemp = battery?.tempCelsius
                        cachedBatteryTempHadData = battTemp != null && !battTemp.isNaN()
                        cachedBatteryTempHasSampled = true
                        renderBatteryTemp(battTemp)
                    }
                    if (SidebarMetric.CHARGE_POWER in active) {
                        val chargeWatts = battery?.chargePowerWatts
                        cachedChargePowerHadData = chargeWatts != null && !chargeWatts.isNaN()
                        cachedChargePowerHasSampled = true
                        renderChargePower(chargeWatts)
                    }
                }
            }
        } catch (t: Throwable) {
            ModuleLogger.xposed(LogEntryLevel.ERROR, "Telemetry", "Telemetry poll failed", t, context)
        }
    }

    private fun restoreCustomChartHistory(mode: ChartMetric) {
        val card = fpsCard ?: return
        val samples = ChartRecorder.getSamples(context, mode)
        card.chart.setSamples(samples)
        val latest = ChartRecorder.getLatestSample(context, mode)
        if (latest != null) {
            card.setCustomValue(formatChartValue(mode, latest.toDouble()))
        }
    }

    private fun formatChartValue(mode: ChartMetric, value: Double): String? {
        return when (mode) {
            ChartMetric.FPS -> null
            ChartMetric.SOC_TEMP,
            ChartMetric.BATTERY_TEMP -> formatMetricDecimal(value)
            ChartMetric.CHARGE_POWER -> when {
                value > 0.05 -> "+${formatMetricDecimal(value)}"
                value < -0.05 -> "-${formatMetricDecimal(abs(value))}"
                else -> "0.0"
            }
            ChartMetric.FAN_RPM -> "${Math.round(value)}"
            ChartMetric.PING -> "${Math.round(value)}"
        }
    }

    private fun renderCustomChart(
        mode: ChartMetric,
        socTemp: Double?,
        batteryTemp: Double?,
        chargePower: Double?,
        fanRpm: Int?,
        pingMs: Double?
    ) {
        val card = fpsCard ?: return
        val sample: Double? = when (mode) {
            ChartMetric.FPS -> null
            ChartMetric.SOC_TEMP -> socTemp
            ChartMetric.BATTERY_TEMP -> batteryTemp
            ChartMetric.CHARGE_POWER -> chargePower
            ChartMetric.FAN_RPM -> fanRpm?.toDouble()
            ChartMetric.PING -> pingMs
        }
        val formatted = if (sample == null || sample.isNaN()) {
            null
        } else {
            formatChartValue(mode, sample)
        }
        card.setCustomValue(formatted)

        val samples = if (sample != null && !sample.isNaN()) {
            ChartRecorder.appendSample(context, mode, sample.toFloat())
        } else {
            ChartRecorder.getSamples(context, mode)
        }
        card.chart.setSamples(samples)
    }

    private fun renderMetricLoading(
        metric: MetricViews?,
        descriptionPrefix: String,
        unitSuffix: String
    ) {
        val target = metric ?: return
        target.value.text = "0"
        target.value.alpha = 1f
        target.unit.visibility = View.VISIBLE
        target.bar.setMetric(0f, true)
        target.root.contentDescription = "$descriptionPrefix 0$unitSuffix"
    }

    private fun renderGpu(percent: Double?) {
        val metric = gpuMetric ?: return
        val view = metric.value
        val bar = metric.bar
        if (percent == null || percent.isNaN()) {
            view.text = "无数据"
            view.alpha = 0.55f
            metric.unit.visibility = View.GONE
            bar.setMetric(0f, false)
            metric.root.contentDescription = "GPU 利用率 无数据"
        } else {
            val value = percent.coerceIn(0.0, 100.0)
            view.text = "${Math.round(value)}"
            view.alpha = 1f
            metric.unit.visibility = View.VISIBLE
            bar.setMetric(value.toFloat() / 100f, true)
            metric.root.contentDescription = "GPU 利用率 ${Math.round(value)}%"
        }
    }

    private fun renderFan(state: FanState?) {
        val metric = fanMetric ?: return
        val view = metric.value
        val bar = metric.bar
        val rpm = state?.rpm
        if (rpm == null) {
            if (fanShowingNoData) return
            fanShowingNoData = true
            view.text = "无数据"
            view.alpha = 0.55f
            metric.unit.visibility = View.GONE
            bar.setMetric(0f, false)
            metric.root.contentDescription = "风扇转速 无数据"
        } else {
            fanShowingNoData = false
            view.text = "$rpm"
            view.alpha = 1f
            metric.unit.visibility = View.VISIBLE
            val targetLevel = state.targetLevel
            val fraction = if (targetLevel != null) {
                targetLevel.coerceIn(0, FAN_LEVEL_MAX) / FAN_LEVEL_MAX.toFloat()
            } else {
                rpm.toFloat() / FAN_RPM_FALLBACK_FULL_SCALE
            }
            bar.setMetric(fraction.coerceIn(0f, 1f), true)
            metric.root.contentDescription = "风扇转速 $rpm RPM"
        }
    }

    private fun renderSocTemp(celsius: Double?) {
        val metric = socTempMetric ?: return
        val view = metric.value
        val bar = metric.bar
        if (celsius == null || celsius.isNaN()) {
            if (socTempShowingNoData) return
            socTempShowingNoData = true
            view.text = "无数据"
            view.alpha = 0.55f
            metric.unit.visibility = View.GONE
            bar.setMetric(0f, false)
            metric.root.contentDescription = "SoC 温度 无数据"
        } else {
            socTempShowingNoData = false
            val text = formatMetricDecimal(celsius)
            view.text = text
            view.alpha = 1f
            metric.unit.visibility = View.VISIBLE
            val fraction = ((celsius - SOC_TEMP_MIN_C) / (SOC_TEMP_MAX_C - SOC_TEMP_MIN_C))
                .toFloat()
                .coerceIn(0f, 1f)
            bar.setMetric(fraction, true)
            metric.root.contentDescription = "SoC 温度 ${text}°C"
        }
    }

    private fun renderBatteryTemp(celsius: Double?) {
        val metric = batteryTempMetric ?: return
        val view = metric.value
        val bar = metric.bar
        if (celsius == null || celsius.isNaN()) {
            if (batteryTempShowingNoData) return
            batteryTempShowingNoData = true
            view.text = "无数据"
            view.alpha = 0.55f
            metric.unit.visibility = View.GONE
            bar.setMetric(0f, false)
            metric.root.contentDescription = "电池温度 无数据"
        } else {
            batteryTempShowingNoData = false
            val text = formatMetricDecimal(celsius)
            view.text = text
            view.alpha = 1f
            metric.unit.visibility = View.VISIBLE
            val fraction = ((celsius - BATTERY_TEMP_MIN_C) / (BATTERY_TEMP_MAX_C - BATTERY_TEMP_MIN_C))
                .toFloat()
                .coerceIn(0f, 1f)
            bar.setMetric(fraction, true)
            metric.root.contentDescription = "电池温度 ${text}°C"
        }
    }

    private fun renderChargePower(watts: Double?) {
        val metric = chargePowerMetric ?: return
        val view = metric.value
        val bar = metric.bar
        if (watts == null || watts.isNaN()) {
            if (chargePowerShowingNoData) return
            chargePowerShowingNoData = true
            view.text = "无数据"
            view.alpha = 0.55f
            metric.unit.visibility = View.GONE
            bar.setMetric(0f, false)
            metric.root.contentDescription = "充电功率 无数据"
        } else {
            chargePowerShowingNoData = false
            val text = formatMetricDecimal(watts)
            view.text = text
            view.alpha = 1f
            metric.unit.visibility = View.VISIBLE
            val fraction = (watts / CHARGE_POWER_FULL_SCALE_W).toFloat().coerceIn(0f, 1f)
            bar.setMetric(fraction, true)
            metric.root.contentDescription = "充电功率 ${text}W"
        }
    }

    private fun renderCpuCores(cores: List<CpuCoreUsage>) {
        val expanded = ensureCoreMetricsCreated(cores.size)
        if (expanded && installed && detailedCoreUsage) {
            rebuildMetricGrid()
            applyNativeBarGeometry()
            if (modeInitialized) {
                allCustomBars().forEach { it.setPerformanceMode(modeIsPerformance) }
            }
        }
        for (sample in cores) {
            val metric = coreMetrics.getOrNull(sample.coreIndex) ?: continue
            renderCoreCell(metric, sample.coreIndex, sample.percent)
        }
    }

    private fun renderCoreCell(metric: MetricViews, coreIndex: Int, percent: Double?) {
        val view = metric.value
        val bar = metric.bar
        if (percent == null || percent.isNaN()) {
            view.text = "无数据"
            view.alpha = 0.55f
            metric.unit.visibility = View.GONE
            bar.setMetric(0f, false)
            metric.root.contentDescription = "CPU$coreIndex 利用率 无数据"
        } else {
            val value = percent.coerceIn(0.0, 100.0)
            val rounded = Math.round(value)
            view.text = "$rounded"
            view.alpha = 1f
            metric.unit.visibility = View.VISIBLE
            bar.setMetric(value.toFloat() / 100f, true)
            metric.root.contentDescription = "CPU$coreIndex 利用率 ${rounded}%"
        }
    }

    private fun formatMetricDecimal(value: Double): String {
        return if (value >= 100.0) {
            "${Math.round(value)}"
        } else {
            String.format(java.util.Locale.US, "%.1f", value)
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
        val bars = allCustomBars()
        if (bars.isEmpty()) return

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
            bars.forEach { it.animateModeChange(finalSelected) }
        } else {
            bars.forEach { it.setPerformanceMode(finalSelected) }
        }
        fpsCard?.chart?.setPerformanceMode(finalSelected)
        bypassCard?.setPerformanceMode(finalSelected)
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
        private const val SOC_TEMP_MIN_C = 20.0
        private const val SOC_TEMP_MAX_C = 95.0
        private const val BATTERY_TEMP_MIN_C = 20.0
        private const val BATTERY_TEMP_MAX_C = 55.0
        private const val CHARGE_POWER_FULL_SCALE_W = 100.0
        private const val FPS_WINDOW_MS = 60_000L
        private const val FPS_ANCHOR_GRACE_MS = 5_000L
        private const val FPS_MAX_POINTS = 120
        private const val PREFS_NAME = "hgt_perftheme_history"
        private const val FPS_HISTORY_KEY = "fps_1min"

        @Volatile
        private var cachedGpuHadData: Boolean = false
        @Volatile
        private var cachedGpuHasSampled: Boolean = false

        @Volatile
        private var cachedFanHadData: Boolean = false
        @Volatile
        private var cachedFanHasSampled: Boolean = false

        @Volatile
        private var cachedSocTempHadData: Boolean = false
        @Volatile
        private var cachedSocTempHasSampled: Boolean = false

        @Volatile
        private var cachedBatteryTempHadData: Boolean = false
        @Volatile
        private var cachedBatteryTempHasSampled: Boolean = false

        @Volatile
        private var cachedChargePowerHadData: Boolean = false
        @Volatile
        private var cachedChargePowerHasSampled: Boolean = false

        private val executor: ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "hgt-perftheme").apply { isDaemon = true }
            }
    }
}
