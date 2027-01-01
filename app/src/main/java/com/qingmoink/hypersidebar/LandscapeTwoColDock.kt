package com.qingmoink.hypersidebar

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.util.Log
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Switches HyperOS's Global/Game quick-app dock strip (`TurboLayout` -> `p0` ->
 * `FadingEdgeRecyclerView`) from a single-column 72dp strip to a symmetrical
 * 2-column 132dp grid in landscape orientation, while keeping portrait strictly
 * single-column.
 *
 * Geometry (matches Xiaomi's stock 12dp grid rhythm):
 *   Stock 1-col: 12dp + 48dp + 12dp = 72dp (RecyclerView padH = 0dp)
 *   2-col:       12dp + 48dp + 12dp + 48dp + 12dp = 132dp (RecyclerView padH = 6dp,
 *                giving two 60dp cells with centered 48dp icons -> 12dp outer & center gaps).
 *   Bottom 4-square "All Apps" button already uses BOTTOM | CENTER_HORIZONTAL gravity.
 */
internal object LandscapeTwoColDock {
    private const val TAG = "HGT-TwoColDock"
    private const val SECURITY_CENTER_PKG = "com.miui.securitycenter"
    private const val TURBO_LAYOUT_CLASS = "com.miui.gamebooster.windowmanager.newbox.TurboLayout"
    private const val DOCK_RECYCLER_CLASS = "com.miui.dock.base.FadingEdgeRecyclerView"
    private const val GRID_LM_CLASS = "androidx.recyclerview.widget.GridLayoutManager"
    private const val DEFAULT_SPAN_LOOKUP_CLASS =
        "androidx.recyclerview.widget.GridLayoutManager\$DefaultSpanSizeLookup"
    private const val LINEAR_LM_CLASS = "androidx.recyclerview.widget.LinearLayoutManager"
    private const val TURBO_UTILS_CLASS = "com.miui.gamebooster.windowmanager.newbox.y2"
    private const val DOCK_DRAG_CALLBACK_CLASS = "com.miui.gamebooster.windowmanager.newbox.u0"

    private const val STOCK_DOCK_WIDTH_DP = 72f
    private const val TWO_COL_DOCK_WIDTH_DP = 132f
    private const val TWO_COL_RV_PAD_H_DP = 6f
    private const val ITEM_STEP_DP = 60f
    private const val BASE_DOCK_HEIGHT_DP = 72f
    private const val VIEW_TYPE_DIVIDER = 3

    // ItemTouchHelper.Callback.makeMovementFlags(dragFlags, 0) bit masks
    private const val FLAGS_DRAG_VERTICAL = 0x00030003 // UP | DOWN
    private const val FLAGS_DRAG_ALL_DIRS = 0x000F000F // UP | DOWN | LEFT | RIGHT

    @Volatile
    private var installed = false

    @Volatile
    private var isFeatureActive: () -> Boolean = { false }

    @Volatile
    private var hostClassLoader: ClassLoader? = null

    @Volatile
    private var dockPanelWidthResId: Int = 0

    @Volatile
    private var dockPanelWidthResolved = false

    @Volatile
    private var turboWidthField: Field? = null

    @Volatile
    private var turboWidthFieldSearched = false

    @Volatile
    private var turboGetDockLayoutMethod: Method? = null

    @Volatile
    private var gridLmCtor: Constructor<*>? = null

    @Volatile
    private var gridLmGetSpanLookupMethod: Method? = null

    @Volatile
    private var linearLmCtor: Constructor<*>? = null

    @Volatile
    private var linearLmClass: Class<*>? = null

    @Volatile
    private var rvSetLayoutManagerMethod: Method? = null

    @Volatile
    private var rvGetLayoutManagerMethod: Method? = null

    @Volatile
    private var rvGetAdapterMethod: Method? = null

    @Volatile
    private var adapterGetItemViewTypeMethod: Method? = null

    @Volatile
    private var y2FullHeightMethod: Method? = null

    private val twoColLayoutManagers = WeakHashMap<Any, Boolean>()
    private val spanLookupToRv = WeakHashMap<Any, ViewGroup>()
    private val modifiedRvPadding = WeakHashMap<ViewGroup, Boolean>()
    private val trackedTurboLayouts = WeakHashMap<ViewGroup, Boolean>()

    fun isLandscape(resources: Resources?): Boolean {
        if (resources == null) return false
        val orientation = resources.configuration.orientation
        if (orientation == Configuration.ORIENTATION_LANDSCAPE) return true
        if (orientation == Configuration.ORIENTATION_PORTRAIT) return false
        val dm = resources.displayMetrics
        return dm.widthPixels > dm.heightPixels
    }

    fun isActiveNow(resources: Resources?): Boolean {
        return isFeatureActive() && isLandscape(resources)
    }

    fun desiredDockWidthPx(resources: Resources): Int {
        val dp = if (isActiveNow(resources)) TWO_COL_DOCK_WIDTH_DP else STOCK_DOCK_WIDTH_DP
        return (dp * resources.displayMetrics.density).roundToInt()
    }

    fun install(
        xposed: XposedInterface,
        loader: ClassLoader,
        enabledProvider: () -> Boolean
    ) {
        isFeatureActive = enabledProvider
        hostClassLoader = loader
        if (installed) return
        installed = true

        resolveHostRecyclerReflection(loader)
        installResourcesDimenHook(xposed)
        installDefaultSpanSizeLookupHook(xposed, loader)
        installTurboLayoutWidthHooks(xposed, loader)
        installAdaptiveHeightHook(xposed, loader)
        installDragCallbackHook(xposed, loader)

        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "TwoColDock",
            "Landscape 2-column dock hooks installed"
        )
    }

    private fun resolveHostRecyclerReflection(loader: ClassLoader) {
        runCatching {
            val gridClass = Class.forName(GRID_LM_CLASS, false, loader)
            gridLmCtor = gridClass.getConstructor(Context::class.java, Int::class.javaPrimitiveType)
            gridLmGetSpanLookupMethod = gridClass.getMethod("getSpanSizeLookup")
        }.onFailure { Log.w(TAG, "GridLayoutManager reflection unavailable", it) }

        runCatching {
            val linClass = Class.forName(LINEAR_LM_CLASS, false, loader)
            linearLmClass = linClass
            linearLmCtor = linClass.getConstructor(Context::class.java)
        }.onFailure { Log.w(TAG, "LinearLayoutManager reflection unavailable", it) }

        runCatching {
            val rvClass = Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader)
            rvGetLayoutManagerMethod = rvClass.getMethod("getLayoutManager")
            rvSetLayoutManagerMethod = rvClass.methods.firstOrNull { m ->
                m.name == "setLayoutManager" && m.parameterCount == 1
            }
            rvGetAdapterMethod = rvClass.getMethod("getAdapter")
            val adapterClass = rvGetAdapterMethod?.returnType
            adapterGetItemViewTypeMethod = adapterClass?.getMethod(
                "getItemViewType",
                Int::class.javaPrimitiveType
            )
        }.onFailure { Log.w(TAG, "RecyclerView reflection unavailable", it) }

        runCatching {
            val turboClass = Class.forName(TURBO_LAYOUT_CLASS, false, loader)
            turboGetDockLayoutMethod = turboClass.getMethod("getDockLayout")
        }.onFailure { Log.w(TAG, "TurboLayout.getDockLayout unavailable", it) }
    }

    private fun resolveDockWidthResId(res: Resources): Int {
        if (dockPanelWidthResolved) return dockPanelWidthResId
        synchronized(this) {
            if (dockPanelWidthResolved) return dockPanelWidthResId
            val id = runCatching {
                res.getIdentifier("dock_panel_width", "dimen", SECURITY_CENTER_PKG)
            }.getOrDefault(0)
            if (id != 0) {
                dockPanelWidthResId = id
                dockPanelWidthResolved = true
            }
            return id
        }
    }

    private fun installResourcesDimenHook(xposed: XposedInterface) {
        for (methodName in listOf("getDimensionPixelOffset", "getDimensionPixelSize")) {
            runCatching {
                val m = Resources::class.java.getDeclaredMethod(
                    methodName,
                    Int::class.javaPrimitiveType
                )
                m.isAccessible = true
                xposed.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/two-col-dock-$methodName")
                    .intercept(XposedInterface.Hooker { chain ->
                        val res = chain.thisObject as? Resources
                        val id = chain.args.getOrNull(0) as? Int ?: 0
                        if (res != null && id != 0 && isActiveNow(res)) {
                            val targetId = resolveDockWidthResId(res)
                            if (targetId != 0 && id == targetId) {
                                return@Hooker (TWO_COL_DOCK_WIDTH_DP * res.displayMetrics.density)
                                    .roundToInt()
                            }
                        }
                        chain.proceed()
                    })
            }.onFailure { Log.w(TAG, "Failed to hook Resources.$methodName", it) }
        }
    }

    private fun installDefaultSpanSizeLookupHook(xposed: XposedInterface, loader: ClassLoader) {
        runCatching {
            val cls = Class.forName(DEFAULT_SPAN_LOOKUP_CLASS, false, loader)
            val m = cls.getDeclaredMethod("getSpanSize", Int::class.javaPrimitiveType)
            m.isAccessible = true
            xposed.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/two-col-dock-span-lookup")
                .intercept(XposedInterface.Hooker { chain ->
                    val lookup = chain.thisObject
                    val rv = synchronized(spanLookupToRv) { spanLookupToRv[lookup] }
                    if (rv != null) {
                        val pos = chain.args.getOrNull(0) as? Int ?: 0
                        val viewType = runCatching {
                            val adapter = rvGetAdapterMethod?.invoke(rv) ?: return@runCatching 1
                            adapterGetItemViewTypeMethod?.invoke(adapter, pos) as? Int ?: 1
                        }.getOrDefault(1)
                        if (viewType == VIEW_TYPE_DIVIDER) {
                            return@Hooker 2
                        }
                    }
                    chain.proceed()
                })
        }.onFailure { Log.w(TAG, "DefaultSpanSizeLookup hook unavailable", it) }
    }

    private fun installTurboLayoutWidthHooks(xposed: XposedInterface, loader: ClassLoader) {
        val turboClass = runCatching {
            Class.forName(TURBO_LAYOUT_CLASS, false, loader)
        }.getOrNull() ?: return

        // Sync cached dock width field (`TurboLayout.h`) whenever TurboLayout reads or computes
        // dock layout params / widths so orientation changes never leave a stale cached width.
        val syncMethodNames = listOf(
            "getNewDockLayoutParams",
            "getDockContainerWidth",
            "getBoxViewWidth"
        )
        for (name in syncMethodNames) {
            runCatching {
                val m = turboClass.getDeclaredMethod(name)
                m.isAccessible = true
                xposed.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/two-col-turbo-$name")
                    .intercept(XposedInterface.Hooker { chain ->
                        val layout = chain.thisObject as? ViewGroup
                        if (layout != null) {
                            syncTurboLayoutWidthField(layout)
                        }
                        chain.proceed()
                    })
            }.onFailure { Log.w(TAG, "TurboLayout.$name hook skipped", it) }
        }

        // Intercept children added to TurboLayout (p0 dock & abstract placeholder) to ensure
        // LayoutParams.width matches the current orientation immediately before first layout.
        runCatching {
            val addViewMethod = ViewGroup::class.java.getDeclaredMethod(
                "addView",
                View::class.java,
                Int::class.javaPrimitiveType,
                ViewGroup.LayoutParams::class.java
            )
            addViewMethod.isAccessible = true
            xposed.hook(addViewMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/two-col-turbo-addview")
                .intercept(XposedInterface.Hooker { chain ->
                    val parent = chain.thisObject as? ViewGroup
                    if (parent != null && turboClass.isInstance(parent)) {
                        syncTurboLayoutWidthField(parent)
                        val child = chain.args.getOrNull(0) as? View
                        val lp = chain.args.getOrNull(2) as? ViewGroup.LayoutParams
                        if (child != null && lp != null) {
                            adjustIncomingChildWidth(parent, child, lp)
                        }
                    }
                    chain.proceed()
                })
        }.onFailure { Log.w(TAG, "TurboLayout addView hook skipped", it) }
    }

    private fun installAdaptiveHeightHook(xposed: XposedInterface, loader: ClassLoader) {
        runCatching {
            val utilsClass = Class.forName(TURBO_UTILS_CLASS, false, loader)
            val heightMethod = utilsClass.getDeclaredMethod("c")
            val widthMethod = utilsClass.getDeclaredMethod("g")
            val fullHeightMethod = utilsClass.getDeclaredMethod("i")
            if (heightMethod.returnType != Int::class.javaPrimitiveType ||
                widthMethod.returnType != Int::class.javaPrimitiveType ||
                fullHeightMethod.returnType != Int::class.javaPrimitiveType
            ) {
                return
            }
            heightMethod.isAccessible = true
            fullHeightMethod.isAccessible = true
            y2FullHeightMethod = fullHeightMethod

            xposed.hook(heightMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/two-col-dock-height")
                .intercept(XposedInterface.Hooker { chain ->
                    val origHeight = chain.proceed() as? Int ?: return@Hooker 0
                    val res = Resources.getSystem()
                    // Use host app resources if we have any tracked TurboLayout; fall back to
                    // checking orientation via tracked TurboLayout context.
                    val hostRes = findAnyTrackedResources() ?: return@Hooker origHeight
                    if (!isActiveNow(hostRes)) return@Hooker origHeight

                    val fullH = runCatching {
                        fullHeightMethod.invoke(null) as? Int ?: origHeight
                    }.getOrDefault(origHeight)
                    // When >= 5 apps exist, stock returns fullHeight (flush with Game Toolbox).
                    // Only shrink when stock returned a shorter 1..4 app height so 2-col has no
                    // blank rows at the bottom.
                    if (origHeight >= fullH - 2) return@Hooker origHeight

                    val density = hostRes.displayMetrics.density.takeIf { it > 0f }
                        ?: res.displayMetrics.density
                    val baseH = (BASE_DOCK_HEIGHT_DP * density).roundToInt()
                    val stepH = (ITEM_STEP_DP * density).roundToInt().coerceAtLeast(1)
                    if (origHeight <= baseH + stepH / 2) return@Hooker origHeight

                    val inferredCount = ((origHeight - baseH) + stepH / 2) / stepH
                    if (inferredCount <= 1) return@Hooker origHeight
                    val twoColRows = (inferredCount + 1) / 2
                    val adjusted = (twoColRows * stepH + baseH).coerceAtMost(fullH)
                    adjusted
                })
        }.onFailure { Log.w(TAG, "Adaptive height hook skipped", it) }
    }

    private fun installDragCallbackHook(xposed: XposedInterface, loader: ClassLoader) {
        runCatching {
            val cbClass = Class.forName(DOCK_DRAG_CALLBACK_CLASS, false, loader)
            val rvClass = Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader)
            val vhClass = Class.forName(
                "androidx.recyclerview.widget.RecyclerView\$c0",
                false,
                loader
            ).let { it }
            val moveFlagsMethod = cbClass.declaredMethods.firstOrNull { m ->
                m.parameterCount == 2 &&
                    m.returnType == Int::class.javaPrimitiveType &&
                    m.parameterTypes[0] == rvClass &&
                    m.parameterTypes[1] == vhClass
            } ?: cbClass.declaredMethods.firstOrNull { m ->
                m.parameterCount == 2 &&
                    m.returnType == Int::class.javaPrimitiveType &&
                    m.parameterTypes[0] == rvClass
            } ?: return

            moveFlagsMethod.isAccessible = true
            xposed.hook(moveFlagsMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/two-col-dock-drag-flags")
                .intercept(XposedInterface.Hooker { chain ->
                    val flags = chain.proceed() as? Int ?: return@Hooker 0
                    if (flags != FLAGS_DRAG_VERTICAL) return@Hooker flags
                    val rv = chain.args.getOrNull(0) ?: return@Hooker flags
                    val lm = runCatching { rvGetLayoutManagerMethod?.invoke(rv) }.getOrNull()
                    val isTwoCol = lm != null && synchronized(twoColLayoutManagers) {
                        twoColLayoutManagers[lm] == true
                    }
                    if (isTwoCol) FLAGS_DRAG_ALL_DIRS else flags
                })
        }.onFailure { Log.w(TAG, "Dock drag flags hook skipped", it) }
    }

    /**
     * Called when a `TurboLayout` instance is observed (constructor / attach / config change /
     * live pref toggle). Syncs the cached dock width field and updates its dock child (`p0`).
     */
    fun syncTurboLayout(turboLayout: ViewGroup) {
        synchronized(trackedTurboLayouts) {
            trackedTurboLayouts[turboLayout] = true
        }
        syncTurboLayoutWidthField(turboLayout)
        val dock = getPrimaryDockLayout(turboLayout) ?: return
        applyToDock(dock, turboLayout)
    }

    /**
     * Called from `ThemeEntry` whenever a dock capsule is attached, laid out, or prefs change.
     * Strictly ignores the wide "All Apps" panel (`allapps/w`).
     */
    fun applyToDock(dock: ViewGroup, parentTurboLayout: ViewGroup? = dock.parent as? ViewGroup) {
        if (!isPrimaryDockStrip(dock, parentTurboLayout)) return
        if (parentTurboLayout != null) {
            synchronized(trackedTurboLayouts) {
                trackedTurboLayouts[parentTurboLayout] = true
            }
            syncTurboLayoutWidthField(parentTurboLayout)
        }

        val res = dock.resources
        val wantTwoCol = isActiveNow(res)
        val desiredW = desiredDockWidthPx(res)

        // Keep dock strip width in sync with current orientation & toggle state.
        val lp = dock.layoutParams
        if (lp != null && lp.width > 0 && lp.width != desiredW) {
            lp.width = desiredW
            dock.layoutParams = lp
        }

        val rv = findDockRecyclerView(dock) ?: return
        val currentLm = runCatching { rvGetLayoutManagerMethod?.invoke(rv) }.getOrNull()
        val isCurrentlyTwoCol = currentLm != null && synchronized(twoColLayoutManagers) {
            twoColLayoutManagers[currentLm] == true
        }

        if (wantTwoCol) {
            if (!isCurrentlyTwoCol) {
                val ctor = gridLmCtor ?: return
                val glm = runCatching { ctor.newInstance(dock.context, 2) }.getOrNull() ?: return
                synchronized(twoColLayoutManagers) {
                    twoColLayoutManagers[glm] = true
                }
                val lookup = runCatching { gridLmGetSpanLookupMethod?.invoke(glm) }.getOrNull()
                if (lookup != null) {
                    synchronized(spanLookupToRv) {
                        spanLookupToRv[lookup] = rv
                    }
                }
                runCatching { rvSetLayoutManagerMethod?.invoke(rv, glm) }
                syncDockHelperLayoutManager(dock, glm)
            }
            val padH = (TWO_COL_RV_PAD_H_DP * res.displayMetrics.density).roundToInt()
            if (rv.paddingLeft != padH || rv.paddingRight != padH) {
                rv.setPadding(padH, rv.paddingTop, padH, rv.paddingBottom)
            }
            synchronized(modifiedRvPadding) {
                modifiedRvPadding[rv] = true
            }
        } else {
            if (isCurrentlyTwoCol) {
                val ctor = linearLmCtor
                if (ctor != null) {
                    val llm = runCatching { ctor.newInstance(dock.context) }.getOrNull()
                    if (llm != null) {
                        runCatching { rvSetLayoutManagerMethod?.invoke(rv, llm) }
                        syncDockHelperLayoutManager(dock, llm)
                    }
                }
            }
            val hadPad = synchronized(modifiedRvPadding) { modifiedRvPadding.remove(rv) == true }
            if (hadPad && (rv.paddingLeft != 0 || rv.paddingRight != 0)) {
                rv.setPadding(0, rv.paddingTop, 0, rv.paddingBottom)
            }
        }
    }

    /**
     * Re-applies layout across all live tracked `TurboLayout` instances when the user toggles
     * the setting or master switch.
     */
    fun reapplyAllTracked() {
        val snapshot = synchronized(trackedTurboLayouts) {
            trackedTurboLayouts.keys.toList()
        }
        for (turbo in snapshot) {
            runCatching { syncTurboLayout(turbo) }
        }
    }

    private fun getPrimaryDockLayout(turboLayout: ViewGroup): ViewGroup? {
        val m = turboGetDockLayoutMethod ?: return null
        return runCatching { m.invoke(turboLayout) as? ViewGroup }.getOrNull()
    }

    private fun isPrimaryDockStrip(dock: ViewGroup, parentTurbo: ViewGroup?): Boolean {
        val clsName = dock.javaClass.name
        if (clsName.contains("allapps", ignoreCase = true)) return false
        if (parentTurbo != null && parentTurbo.javaClass.name == TURBO_LAYOUT_CLASS) {
            val primary = getPrimaryDockLayout(parentTurbo)
            if (primary != null) {
                return dock === primary
            }
        }
        return clsName.startsWith("com.miui.gamebooster.windowmanager.newbox.")
    }

    private fun findDockRecyclerView(group: ViewGroup, depth: Int = 3): ViewGroup? {
        if (depth <= 0) return null
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is ViewGroup) {
                if (child.javaClass.name == DOCK_RECYCLER_CLASS) return child
                val nested = findDockRecyclerView(child, depth - 1)
                if (nested != null) return nested
            }
        }
        return null
    }

    private fun syncTurboLayoutWidthField(turboLayout: ViewGroup) {
        val res = turboLayout.resources ?: return
        val field = resolveTurboWidthField(turboLayout, res) ?: return
        val desiredW = desiredDockWidthPx(res)
        runCatching {
            if (field.getInt(turboLayout) != desiredW) {
                field.setInt(turboLayout, desiredW)
            }
        }
    }

    private fun resolveTurboWidthField(turboLayout: ViewGroup, res: Resources): Field? {
        if (turboWidthFieldSearched) return turboWidthField
        val density = res.displayMetrics.density
        val stockPx = (STOCK_DOCK_WIDTH_DP * density).roundToInt()
        val twoColPx = (TWO_COL_DOCK_WIDTH_DP * density).roundToInt()
        for (f in turboLayout.javaClass.declaredFields) {
            if (f.type != Int::class.javaPrimitiveType) continue
            runCatching {
                f.isAccessible = true
                val v = f.getInt(turboLayout)
                if (kotlin.math.abs(v - stockPx) <= 2 || kotlin.math.abs(v - twoColPx) <= 2) {
                    turboWidthField = f
                    turboWidthFieldSearched = true
                    return f
                }
            }
        }
        return null
    }

    private fun adjustIncomingChildWidth(
        turboLayout: ViewGroup,
        child: View,
        lp: ViewGroup.LayoutParams
    ) {
        val res = turboLayout.resources ?: return
        val density = res.displayMetrics.density
        val stockPx = (STOCK_DOCK_WIDTH_DP * density).roundToInt()
        val twoColPx = (TWO_COL_DOCK_WIDTH_DP * density).roundToInt()
        val isDockSized = kotlin.math.abs(lp.width - stockPx) <= 2 ||
            kotlin.math.abs(lp.width - twoColPx) <= 2
        if (!isDockSized) return
        val clsName = child.javaClass.name
        if (clsName.contains("allapps", ignoreCase = true)) return
        lp.width = desiredDockWidthPx(res)
    }

    /**
     * If `p0` already initialized its edit-mode helper (`p0.k`, class `y`), update any
     * `LinearLayoutManager`-typed field on that helper so it points to the active LayoutManager.
     */
    private fun syncDockHelperLayoutManager(dock: ViewGroup, newLm: Any) {
        val linCls = linearLmClass ?: return
        if (!linCls.isInstance(newLm)) return
        runCatching {
            for (f in dock.javaClass.declaredFields) {
                if (f.type.isPrimitive) continue
                f.isAccessible = true
                val helper = f.get(dock) ?: continue
                if (!helper.javaClass.name.startsWith("com.miui.gamebooster.windowmanager.newbox.")) {
                    continue
                }
                for (hf in helper.javaClass.declaredFields) {
                    if (hf.type == linCls) {
                        hf.isAccessible = true
                        hf.set(helper, newLm)
                    }
                }
            }
        }
    }

    private fun findAnyTrackedResources(): Resources? {
        synchronized(trackedTurboLayouts) {
            for (turbo in trackedTurboLayouts.keys) {
                val r = turbo.resources
                if (r != null) return r
            }
        }
        return null
    }
}
