package com.qingmoink.hypersidebar

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * Entry point for the add-on theme.
 *
 * The host game toolbox is a floating overlay in com.miui.securitycenter:ui.
 * Its content view, GameToolboxMainView, is handed its root container through
 * setRootView(<version-specific container>).  Hooking that method is much less
 * version-sensitive than hooking the obfuscated container class itself.
 */
class ThemeEntry : XposedModule() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessions = WeakHashMap<ViewGroup, PanelTheme>()
    private var remotePrefs: SharedPreferences? = null
    @Volatile
    private var themeEnabled = true
    private val backgroundGeneration = WeakHashMap<ViewGroup, Int>()
    private val previewCaptureKeys = WeakHashMap<ViewGroup, String>()

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return
        initRemotePreferences()

        val contentClass = try {
            Class.forName(CONTENT_CLASS, false, param.classLoader)
        } catch (t: Throwable) {
            Log.w(TAG, "GameToolboxMainView not present on this ROM", t)
            return
        }

        val setRootView: Method = contentClass.declaredMethods.firstOrNull {
            it.name == "setRootView" && it.parameterCount == 1
        } ?: run {
            Log.w(TAG, "GameToolboxMainView.setRootView(...) not found; this theme needs OS3/OS4 Game Turbo")
            return
        }
        setRootView.isAccessible = true

        try {
            hook(setRootView)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/root")
                .intercept(XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val root = chain.thisObject as? ViewGroup
                    val prefs = currentPrefs()
                    themeEnabled = prefs?.getBoolean(ThemePrefs.KEY_ENABLED, true) ?: themeEnabled
                    if (root != null && themeEnabled) {
                        mainHandler.post { ensureSession(root) }
                    } else if (root != null) {
                        mainHandler.post {
                            FpsRecorder.reset(root.context)
                        }
                    }
                    result
                })
            Log.i(TAG, "performance theme hook installed")
        } catch (t: Throwable) {
            Log.e(TAG, "failed to install performance theme hook", t)
        }

        installGameContextHook(setRootView.parameterTypes[0], param.classLoader)
        installGpuCallbackHooks(param.classLoader)
        installModeSwitchHook(param.classLoader)
        installFrameRatePersistenceHooks(param.classLoader)
        installFrameRatePointHook(param.classLoader)
    }

    private fun initRemotePreferences() {
        try {
            val prefs = getRemotePreferences(ThemePrefs.GROUP)
            remotePrefs = prefs
            themeEnabled = prefs.getBoolean(ThemePrefs.KEY_ENABLED, true)
            prefs.registerOnSharedPreferenceChangeListener { _, key ->
                when (key) {
                    ThemePrefs.KEY_ENABLED, null -> {
                        themeEnabled = prefs.getBoolean(ThemePrefs.KEY_ENABLED, true)
                        mainHandler.post { reapplyTheming() }
                    }
                    ThemePrefs.KEY_BACKGROUND_ENABLED,
                    ThemePrefs.KEY_BACKGROUND_OPACITY,
                    ThemePrefs.KEY_BACKGROUND_REVISION -> {
                        mainHandler.post { reapplyBackgrounds() }
                    }
                }
            }
            Log.i(TAG, "remote preferences connected: enabled=$themeEnabled")
        } catch (t: Throwable) {
            Log.w(TAG, "remote preferences unavailable; module stays enabled by default", t)
        }
    }

    private fun currentPrefs(): SharedPreferences? {
        return try {
            getRemotePreferences(ThemePrefs.GROUP).also { remotePrefs = it }
        } catch (_: Throwable) {
            remotePrefs
        }
    }

    private fun reapplyTheming() {
        if (!themeEnabled) {
            FpsRecorder.reset(sessions.keys.firstOrNull()?.context)
            return
        }
        sessions.keys.forEach { root -> applySidebarBackground(root) }
    }

    private fun reapplyBackgrounds() {
        sessions.keys.forEach { root -> applySidebarBackground(root) }
    }

    private fun applySidebarBackground(root: ViewGroup) {
        val prefs = currentPrefs()
        val backgroundEnabled = themeEnabled &&
            prefs?.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false) == true
        if (!backgroundEnabled) {
            backgroundGeneration[root] = (backgroundGeneration[root] ?: 0) + 1
            SidebarBackground.clear(root)
            return
        }

        val orientation = root.resources.configuration.orientation
        val fileName = if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ThemePrefs.LANDSCAPE_FILE
        } else {
            ThemePrefs.PORTRAIT_FILE
        }
        val opacity = prefs.getFloat(
            ThemePrefs.KEY_BACKGROUND_OPACITY,
            ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        )
        val generation = (backgroundGeneration[root] ?: 0) + 1
        backgroundGeneration[root] = generation

        Thread {
            val bitmap = loadRemoteBitmap(fileName)
            mainHandler.post {
                if (backgroundGeneration[root] != generation) return@post
                val stillEnabled = themeEnabled &&
                    currentPrefs()?.getBoolean(ThemePrefs.KEY_BACKGROUND_ENABLED, false) == true
                if (stillEnabled && bitmap != null) {
                    SidebarBackground.apply(root, bitmap, opacity)
                } else {
                    SidebarBackground.clear(root)
                }
            }
        }.start()
    }

    private fun loadRemoteBitmap(name: String): Bitmap? {
        return try {
            val descriptor = openRemoteFile(name)
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                BitmapFactory.decodeStream(input)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "sidebar background $name unavailable", t)
            null
        }
    }

    /**
     * The host container constructor receives the current game package:
     * (Context, String gamePackage, int, boolean, boolean).  Use it to give
     * each game its own FPS history instead of showing the previous game's
     * curve in a newly opened game.
     */
    private fun installGameContextHook(hostClass: Class<*>, loader: ClassLoader) {
        val constructors = hostClass.declaredConstructors
        val gameCtor = constructors.firstOrNull {
            val t = it.parameterTypes
            t.size >= 2 &&
                t[0] == Context::class.java &&
                t[1] == String::class.java &&
                (t.size == 5 || t.size == 2)
        } ?: constructors.firstOrNull {
            val t = it.parameterTypes
            t.size >= 2 && t[0] == Context::class.java && t[1] == String::class.java
        }
        if (gameCtor == null) {
            Log.w(TAG, "host game-context constructor not found; FPS history cannot be split by game")
            return
        }
        gameCtor.isAccessible = true
        try {
            hook(gameCtor)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/game-context")
                .intercept(XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val context = chain.getArg(0) as? Context
                    val game = chain.getArg(1) as? String
                    if (themeEnabled && context != null && game != null && GAME_PACKAGE.matches(game)) {
                        mainHandler.post { FpsRecorder.onGameContext(context, game) }
                    }
                    result
                })
            Log.i(TAG, "game-context hook installed for per-game FPS history")
        } catch (t: Throwable) {
            Log.w(TAG, "failed to install game-context hook", t)
        }
    }

    private fun installFrameRatePointHook(loader: ClassLoader) {
        try {
            val viewClass = Class.forName(
                "com.miui.gamebooster.framerate.FrameRateView",
                false,
                loader
            )
            val setters = viewClass.declaredMethods.filter {
                it.name == "g" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == IntArray::class.java
            }
            for (setter in setters) {
                setter.isAccessible = true
                hook(setter)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/fps-points-${setter.name}")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        if (themeEnabled) FpsRecorder.onPoints(chain.getArg(0) as? IntArray)
                        result
                    })
                Log.i(TAG, "FrameRateView point-array hook installed")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "FrameRateView point-array hook unavailable", t)
        }
    }

    /**
     * The host's mode switch starts its own bar pop animation inside
     * PerformancePanelViewNew.onCheckedChanged. Notify the active theme
     * synchronously after the original call so our GPU/fan bars start the
     * same 800ms pop instead of waiting for the 250ms fallback poll.
     */
    private fun installModeSwitchHook(loader: ClassLoader) {
        try {
            val panelClass = Class.forName(PERFORMANCE_PANEL_CLASS, false, loader)
            val method = panelClass.declaredMethods.firstOrNull {
                it.name == "onCheckedChanged" &&
                    it.parameterCount == 2 &&
                    it.returnType == Void.TYPE
            } ?: run {
                Log.w(TAG, "PerformancePanelViewNew.onCheckedChanged(RadioGroup,int) not found")
                return
            }
            method.isAccessible = true
            hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/mode-switch")
                .intercept(XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    val panel = chain.thisObject as? View
                    if (themeEnabled && panel != null) dispatchModeChanged(panel)
                    result
                })
            Log.i(TAG, "mode-switch hook installed")
        } catch (t: Throwable) {
            Log.w(TAG, "failed to install mode-switch hook", t)
        }
    }

    private fun dispatchModeChanged(panel: View) {
        var current: View? = panel
        while (current != null) {
            if (current is ViewGroup) {
                sessions[current]?.onHostModeChanged()
            }
            current = current.parent as? View
        }
    }

    /**
     * The stock FrameRateViewController release path pauses/stops its data
     * service and releases the view. Keeping exactly one controller/view alive
     * lets the host service continue sampling after the sidebar is closed.
     * Extra controllers created when the sidebar reopens are detached without
     * pausing the service; the persistent one remains the background recorder.
     */
    private fun installFrameRatePersistenceHooks(loader: ClassLoader) {
        try {
            val controllerClass = Class.forName(
                "com.miui.gamebooster.framerate.FrameRateViewController",
                false,
                loader
            )
            val release = controllerClass.declaredMethods.firstOrNull {
                it.name == "g" && it.parameterCount == 0 && it.returnType == Void.TYPE
            }
            if (release == null) {
                Log.w(TAG, "FrameRateViewController.g() not found; background FPS recording unavailable")
            } else {
                release.isAccessible = true
                hook(release)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/fps-release")
                    .intercept(XposedInterface.Hooker { chain ->
                        if (!themeEnabled) {
                            chain.proceed()
                        } else {
                            val controller = chain.thisObject
                            val decision = try {
                                FpsRecorder.onControllerRelease(controller)
                            } catch (t: Throwable) {
                                Log.w(TAG, "FPS release hook failed; letting host release run", t)
                                FpsRecorder.ReleaseDecision(skipOriginal = false, contextForRestart = null)
                            }
                            if (decision.skipOriginal) {
                                null
                            } else {
                                val result = chain.proceed()
                                FpsRecorder.afterHostRelease(decision.contextForRestart)
                                result
                            }
                        }
                    })
                Log.i(TAG, "persistent FPS recorder hook installed on FrameRateViewController")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "FrameRateViewController unavailable; background FPS recording disabled", t)
        }

        try {
            val dockClass = Class.forName(
                "com.miui.gamebooster.service.DockWindowManagerService",
                false,
                loader
            )
            val destroy = dockClass.declaredMethods.firstOrNull {
                it.name == "onDestroy" && it.parameterCount == 0
            } ?: return
            destroy.isAccessible = true
            hook(destroy)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/dock-destroy")
                .intercept(XposedInterface.Hooker { chain ->
                    val result = chain.proceed()
                    FpsRecorder.reset(chain.thisObject as? Context)
                    result
                })
            Log.i(TAG, "persistent FPS recorder reset hook installed on DockWindowManagerService")
        } catch (t: Throwable) {
            Log.w(TAG, "DockWindowManagerService.onDestroy unavailable", t)
        }
    }

    /**
     * PerformancePanelViewNew receives host-computed CPU/GPU/memory
     * percentages in void callback methods shaped like (int,int,int).
     * HyperGameTools uses the same callbacks as its "原厂 GPU 使用率回调"
     * source.  Hooking them here is the only way to get a real GPU percentage
     * on ROMs where the kgsl sysfs node exists but is stuck at 0.
     */
    private fun installGpuCallbackHooks(loader: ClassLoader) {
        val panelClass = try {
            Class.forName(PERFORMANCE_PANEL_CLASS, false, loader)
        } catch (t: Throwable) {
            Log.w(TAG, "PerformancePanelViewNew unavailable; GPU uses kgsl fallback", t)
            return
        }
        val intType = Int::class.javaPrimitiveType
        val callbacks = panelClass.declaredMethods.filter { method ->
            method.returnType == Void.TYPE &&
                method.parameterTypes.size == 3 &&
                method.parameterTypes.all { it == intType }
        }
        if (callbacks.isEmpty()) {
            Log.w(TAG, "no (int,int,int) GPU callbacks in PerformancePanelViewNew; using kgsl fallback")
            return
        }
        for (method in callbacks) {
            method.isAccessible = true
            try {
                hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("hgt-perftheme/gpu-${method.name}")
                    .intercept(XposedInterface.Hooker { chain ->
                        val result = chain.proceed()
                        val gpu = chain.getArg(1) as? Int
                        val view = chain.thisObject as? View
                        if (themeEnabled && gpu != null && view != null) {
                            val cpu = chain.getArg(0) as? Int
                            val memory = chain.getArg(2) as? Int
                            mainHandler.post {
                                dispatchNativeGpu(view, cpu, gpu, memory)
                            }
                        }
                        result
                    })
                Log.i(TAG, "host GPU callback hook installed: ${panelClass.simpleName}.${method.name}(int,int,int)")
            } catch (t: Throwable) {
                Log.w(TAG, "failed to hook GPU callback ${method.name}", t)
            }
        }
    }

    private fun dispatchNativeGpu(view: View, cpu: Int?, gpu: Int, memory: Int?) {
        if (gpu !in 0..100) return
        if (cpu != null && cpu !in -1..100) return
        if (memory != null && memory !in -1..100) return
        var current: Any? = view
        while (current is View) {
            sessions[current as? ViewGroup]?.onNativeGpuSample(cpu, gpu, memory)
            current = current.parent
        }
    }

    private fun ensureSession(root: ViewGroup) {
        if (!themeEnabled || sessions[root] != null) return
        val session = PanelTheme(root)
        sessions[root] = session
        root.addOnAttachStateChangeListener(session)
        if (root.isAttachedToWindow) {
            session.onViewAttachedToWindow(root)
        }
        root.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            if (r - l > 0 && b - t > 0) {
                schedulePreviewCapture(v as ViewGroup, 350L)
            }
        }
        applySidebarBackground(root)
        schedulePreviewCapture(root, 800L)
        root.postDelayed({
            if (root.isAttachedToWindow && root.width > 0 && root.height > 0) {
                capturePreviewIfNeeded(root, force = true)
            }
        }, 2600L)
    }

    private fun schedulePreviewCapture(root: ViewGroup, delayMs: Long) {
        root.postDelayed({
            if (root.width > 0 && root.height > 0) {
                capturePreviewIfNeeded(root)
            }
        }, delayMs)
    }

    private fun capturePreviewIfNeeded(root: ViewGroup, force: Boolean = false) {
        val orientation = if (
            root.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        ) "landscape" else "portrait"
        val density = root.resources.displayMetrics.density
        val key = "$orientation-${root.width}x${root.height}-$density"
        if (!force && previewCaptureKeys[root] == key) return

        val scale = minOf(1f, 2400f / maxOf(root.width, root.height))
        val currentBackground = root.background
        val defaultBackground = if (SidebarBackground.hasTrackedBackground(root)) {
            SidebarBackground.originalBackground(root)
        } else {
            currentBackground
        }
        val uiBitmap = renderSidebarPreview(root, ColorDrawable(Color.TRANSPARENT), scale)
        val defaultBitmap = renderSidebarPreview(root, defaultBackground, scale)
        if (uiBitmap == null && defaultBitmap == null) return
        previewCaptureKeys[root] = key

        val uiUri = previewUri(root, orientation, suffix = "")
        val defaultUri = previewUri(root, orientation, suffix = "_default")
        val resolver = root.context.contentResolver
        Thread {
            try {
                if (uiBitmap != null) {
                    resolver.openOutputStream(uiUri, "w")?.use { output ->
                        uiBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                    }
                }
                if (defaultBitmap != null) {
                    resolver.openOutputStream(defaultUri, "w")?.use { output ->
                        defaultBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "sidebar preview write failed", t)
            } finally {
                uiBitmap?.recycle()
                defaultBitmap?.recycle()
            }
        }.start()
    }

    private fun renderSidebarPreview(
        root: ViewGroup,
        background: Drawable?,
        scale: Float
    ): Bitmap? {
        val originalBackground = root.background
        return try {
            val width = (root.width * scale).toInt().coerceAtLeast(1)
            val height = (root.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            root.background = background
            root.draw(canvas)
            bitmap
        } catch (t: Throwable) {
            Log.w(TAG, "sidebar preview capture failed", t)
            null
        } finally {
            root.background = originalBackground
        }
    }

    private fun previewUri(root: ViewGroup, orientation: String, suffix: String): Uri {
        return Uri.Builder()
            .scheme("content")
            .authority(PreviewProvider.AUTHORITY)
            .appendPath("sidebar")
            .appendPath(orientation + suffix)
            .appendQueryParameter("w", root.width.toString())
            .appendQueryParameter("h", root.height.toString())
            .appendQueryParameter("density", root.resources.displayMetrics.density.toString())
            .build()
    }

    companion object {
        const val TAG = "HGT-PerfTheme"
        const val TARGET_PACKAGE = "com.miui.securitycenter"
        const val CONTENT_CLASS = "com.miui.gamebooster.windowmanager.newbox.GameToolboxMainView"
        const val PERFORMANCE_PANEL_CLASS =
            "com.miui.gamebooster.windowmanager.newbox.newpanel.PerformancePanelViewNew"
        val GAME_PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
    }
}
