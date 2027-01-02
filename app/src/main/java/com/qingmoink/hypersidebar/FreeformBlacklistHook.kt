package com.qingmoink.hypersidebar

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.widget.ImageView
import io.github.libxposed.api.XposedInterface
import org.json.JSONObject
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * Unlocks MIUI / HyperOS freeform (small window) app blacklist and resizeability
 * restrictions across both:
 *
 * 1. `system_server` (`android` scope): filters `MiuiMultiWindowAdapter` /
 *    `MiuiMultiWindowUtils` freeform blacklists down to core non-window/shell
 *    system components and admits regular apps through `inFreeformWhiteList` /
 *    `inFreeformWhiteListInSystem` / `packageSupportFreeform`.
 *
 * 2. `com.miui.securitycenter` (sidebar UI process): applies the same hooks
 *    locally so the sidebar's `AllAppsRepository` / `calFreeformSuggestionList`
 *    lists previously blacklisted apps (such as Settings) WITHOUT leaking
 *    windowless background system packages.
 *
 * Important detail from `MiuiMultiWindowAdapter.calFreeformSuggestionList`:
 * its `getInstalledPackages` loop jumps directly to `inFreeformWhiteListInSystem`
 * even when `pkgHasIcon(ctx, pkg)` is false. Therefore, whenever we are inside
 * `calFreeformSuggestionList` or `packageSupportFreeform`, we ONLY admit packages
 * that actually declare a launcher icon (`ACTION_MAIN` + `CATEGORY_LAUNCHER`) and
 * are not in `EXCLUDED_SYSTEM_PACKAGES`.
 */
internal object FreeformBlacklistHook {
    private const val TAG = "HGT-FreeformBL"
    private const val ADAPTER_CLASS = "android.util.MiuiMultiWindowAdapter"
    private const val UTILS_CLASS = "android.util.MiuiMultiWindowUtils"
    private const val SHORTCUT_COROUTINE_CLASS =
        "com.miui.dock.allapps.AllAppsRepository\$getShortcuts\$2"
    private const val MODEL_SHORTCUT_CLASS = "com.miui.dock.allapps.Model\$Shortcut"
    private const val IMAGE_LOADER_CLASS = "com.miui.common.utils.w0"
    private const val DIALER_SHORTCUT_ID = "hypersidebar_dialer"
    private const val DIALER_PACKAGE = "com.android.contacts"
    private const val DIALER_ACTIVITY = "com.android.contacts.activities.TwelveKeyDialer"
    private const val DIALER_ICON_URI =
        "hypersidebar_icon://$DIALER_PACKAGE/$DIALER_ACTIVITY"

    private val EXCLUDED_SYSTEM_PACKAGES = setOf(
        "android",
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.mi.android.globallauncher-poco",
        "com.android.systemui",
        "com.android.launcher",
        "com.android.launcher3",
        "com.android.provision",
        "com.miui.personalassistant",
        "com.miui.aod",
        "com.android.incallui",
        "com.android.phone",
        "com.android.keyguard",
        "com.xiaomi.misubscreenui",
        "com.miui.securityadd",
        "com.miui.securitycore",
        "com.lbe.security.miui",
        "com.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.android.intentresolver",
        "com.android.printspooler",
        "com.android.bluetooth",
        "com.xiaomi.bluetooth",
        "com.miui.mishare.connectivity",
        "com.xiaomi.mibrain.speech",
        "com.miui.voiceassist",
        "com.miui.voiceassistProxy",
        "com.android.stk"
    )

    /**
     * Active context while executing `MiuiMultiWindowAdapter.calFreeformSuggestionList`,
     * used to verify that candidate packages actually have a launcher icon before
     * admitting them through `inFreeformWhiteListInSystem`.
     */
    private val suggestionContext = ThreadLocal<Context?>()

    @Volatile
    private var pkgHasIconMethod: Method? = null
    @Volatile
    private var cachedDialerIconDrawable: Drawable? = null
    @Volatile
    private var cachedDialerIconBitmap: Bitmap? = null

    fun installInSystemServer(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        isUnlockEnabled: () -> Boolean
    ) {
        val count = installCommonHooks(
            xposed = xposed,
            classLoader = classLoader,
            idPrefix = "hgt-perftheme/sys-freeform",
            isUnlockEnabled = isUnlockEnabled
        )
        Log.i(TAG, "Installed $count freeform blacklist hooks in system_server")
    }

    fun installInSecurityCenter(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        isUnlockEnabled: () -> Boolean
    ) {
        val count = installCommonHooks(
            xposed = xposed,
            classLoader = classLoader,
            idPrefix = "hgt-perftheme/sc-freeform",
            isUnlockEnabled = isUnlockEnabled
        )
        val dialerHooks = installDialerShortcutHooks(xposed, classLoader, isUnlockEnabled)
        if (count > 0 || dialerHooks > 0) {
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "FreeformBlacklist",
                "Installed $count freeform blacklist hooks & $dialerHooks dialer shortcut hooks in SecurityCenter"
            )
        }
    }

    /**
     * Injects a dedicated "Phone" (Dialer: `com.android.contacts/.activities.TwelveKeyDialer`)
     * shortcut into the sidebar's "All Apps / Quick Functions" list (`AllAppsRepository.getShortcuts`)
     * and serves its authentic Xiaomi Phone icon through the sidebar image loader (`w0`),
     * because `com.android.contacts` shares one package name across both Contacts (`PeopleActivity`)
     * and Phone (`TwelveKeyDialer`) and the stock app picker only picks the first launcher entry.
     */
    private fun installDialerShortcutHooks(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        isUnlockEnabled: () -> Boolean
    ): Int {
        var hooked = 0

        // 1. Intercept sidebar icon loader for our synthetic dialer icon URI (always active
        //    so a pinned Phone shortcut continues rendering its icon even across restarts).
        val loaderClass = runCatching {
            Class.forName(IMAGE_LOADER_CLASS, false, classLoader)
        }.getOrNull()
        if (loaderClass != null) {
            for (method in loaderClass.declaredMethods) {
                val params = method.parameterTypes
                if (params.size >= 2 &&
                    params[0] == String::class.java &&
                    ImageView::class.java.isAssignableFrom(params[1])
                ) {
                    runCatching {
                        method.isAccessible = true
                        xposed.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .setId("hgt-perftheme/sc-dialer-icon-iv-${method.name}-${params.size}")
                            .intercept(XposedInterface.Hooker { chain ->
                                val uri = chain.args.getOrNull(0) as? String
                                val iv = chain.args.getOrNull(1) as? ImageView
                                if (uri == DIALER_ICON_URI && iv != null) {
                                    val drawable = resolveDialerIconDrawable(iv.context)
                                    if (drawable != null) {
                                        iv.setImageDrawable(drawable)
                                        return@Hooker null
                                    }
                                }
                                chain.proceed()
                            })
                        hooked++
                    }.onFailure {
                        Log.w(TAG, "Failed to hook $IMAGE_LOADER_CLASS.${method.name}", it)
                    }
                } else if (
                    params.isNotEmpty() &&
                    params[0] == String::class.java &&
                    method.returnType == Bitmap::class.java
                ) {
                    runCatching {
                        method.isAccessible = true
                        xposed.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .setId("hgt-perftheme/sc-dialer-icon-bmp-${method.name}-${params.size}")
                            .intercept(XposedInterface.Hooker { chain ->
                                val uri = chain.args.getOrNull(0) as? String
                                if (uri == DIALER_ICON_URI) {
                                    val ctx = currentApplicationContext()
                                    if (ctx != null) {
                                        val bmp = resolveDialerIconBitmap(ctx)
                                        if (bmp != null) return@Hooker bmp
                                    }
                                }
                                chain.proceed()
                            })
                        hooked++
                    }.onFailure {
                        Log.w(TAG, "Failed to hook $IMAGE_LOADER_CLASS.${method.name}", it)
                    }
                }
            }
        }

        // 2. Inject the Dialer Model$Shortcut into AllAppsRepository$getShortcuts$2.invokeSuspend.
        val coroutineClass = runCatching {
            Class.forName(SHORTCUT_COROUTINE_CLASS, false, classLoader)
        }.getOrNull() ?: return hooked
        val shortcutModelClass = runCatching {
            Class.forName(MODEL_SHORTCUT_CLASS, false, classLoader)
        }.getOrNull() ?: return hooked

        val shortcutCtor: Constructor<*> = shortcutModelClass.declaredConstructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            p.size == 3 && p[1] == Boolean::class.javaPrimitiveType && p[2].isEnum
        }?.apply { isAccessible = true } ?: return hooked

        val quickInfoClass = shortcutCtor.parameterTypes[0]
        val editStateEnumClass = shortcutCtor.parameterTypes[2]
        val quickInfoCtor = runCatching {
            quickInfoClass.getDeclaredConstructor().apply { isAccessible = true }
        }.getOrNull() ?: return hooked
        val parseJsonMethod = quickInfoClass.declaredMethods.firstOrNull { m ->
            m.parameterCount == 1 && m.parameterTypes[0] == JSONObject::class.java
        }?.apply { isAccessible = true } ?: return hooked
        val getQuickInfoMethod = shortcutModelClass.declaredMethods.firstOrNull { m ->
            m.parameterCount == 0 && m.returnType == quickInfoClass
        }?.apply { isAccessible = true }
        val quickInfoIdField = runCatching {
            quickInfoClass.getDeclaredField("a").apply { isAccessible = true }
        }.getOrNull()
        val defaultEditState = editStateEnumClass.enumConstants?.firstOrNull {
            (it as? Enum<*>)?.name == "NONE"
        } ?: editStateEnumClass.enumConstants?.firstOrNull() ?: return hooked

        val invokeSuspend = runCatching {
            coroutineClass.getDeclaredMethod("invokeSuspend", Any::class.java).apply {
                isAccessible = true
            }
        }.getOrNull() ?: return hooked

        runCatching {
            xposed.hook(invokeSuspend)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/sc-dialer-shortcuts")
                .intercept(XposedInterface.Hooker { chain ->
                    val original = chain.proceed()
                    val baseList = original as? List<*> ?: return@Hooker original
                    if (!runCatching { isUnlockEnabled() }.getOrDefault(false)) {
                        return@Hooker original
                    }
                    val ctx = resolveRepoContext(chain.thisObject) ?: currentApplicationContext()
                        ?: return@Hooker original
                    val dialerLabel = resolveDialerLabel(ctx) ?: return@Hooker original

                    // Avoid duplicates if already injected
                    val alreadyPresent = baseList.any { item ->
                        if (item == null || getQuickInfoMethod == null || quickInfoIdField == null) {
                            false
                        } else {
                            runCatching {
                                val qi = getQuickInfoMethod.invoke(item)
                                qi != null && quickInfoIdField.get(qi) == DIALER_SHORTCUT_ID
                            }.getOrDefault(false)
                        }
                    }
                    if (alreadyPresent) return@Hooker original

                    val dialerShortcut = runCatching {
                        val quickInfo = quickInfoCtor.newInstance()
                        val json = JSONObject().apply {
                            put("id", DIALER_SHORTCUT_ID)
                            put("icon", DIALER_ICON_URI)
                            put("name", dialerLabel)
                            put("title", dialerLabel)
                            put("action", "native")
                            put("uri", "")
                            put("packageName", DIALER_PACKAGE)
                            put("className", DIALER_ACTIVITY)
                        }
                        parseJsonMethod.invoke(quickInfo, json)
                        shortcutCtor.newInstance(quickInfo, false, defaultEditState)
                    }.onFailure {
                        Log.w(TAG, "Failed to build Dialer shortcut model", it)
                    }.getOrNull() ?: return@Hooker original

                    val merged = ArrayList<Any?>(baseList.size + 1)
                    merged.add(dialerShortcut)
                    merged.addAll(baseList)
                    ModuleLogger.xposed(
                        LogEntryLevel.INFO,
                        "FreeformBlacklist",
                        "Injected Dialer ($dialerLabel) shortcut into sidebar AllApps (total=${merged.size})",
                        context = ctx
                    )
                    merged
                })
            hooked++
        }.onFailure {
            Log.w(TAG, "Failed to hook $SHORTCUT_COROUTINE_CLASS.invokeSuspend", it)
        }

        return hooked
    }

    private fun resolveRepoContext(coroutineObj: Any?): Context? {
        if (coroutineObj == null) return null
        return runCatching {
            val repo = coroutineObj.javaClass.declaredFields.firstOrNull { f ->
                f.type.name == "com.miui.dock.allapps.AllAppsRepository"
            }?.apply { isAccessible = true }?.get(coroutineObj) ?: return@runCatching null
            repo.javaClass.declaredFields.firstOrNull { f ->
                Context::class.java.isAssignableFrom(f.type)
            }?.apply { isAccessible = true }?.get(repo) as? Context
        }.getOrNull()
    }

    private fun currentApplicationContext(): Context? {
        return runCatching {
            val at = Class.forName("android.app.ActivityThread")
            at.getDeclaredMethod("currentApplication").invoke(null) as? Context
        }.getOrNull()
    }

    private fun resolveDialerLabel(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val comp = ComponentName(DIALER_PACKAGE, DIALER_ACTIVITY)
            val info = pm.getActivityInfo(comp, 0)
            info.loadLabel(pm).toString().trim().ifBlank { "电话" }
        }.getOrNull()
    }

    private fun resolveDialerIconDrawable(context: Context): Drawable? {
        cachedDialerIconDrawable?.let { return it }
        return runCatching {
            val pm = context.packageManager
            val comp = ComponentName(DIALER_PACKAGE, DIALER_ACTIVITY)
            pm.getActivityIcon(comp).also { cachedDialerIconDrawable = it }
        }.getOrNull()
    }

    private fun resolveDialerIconBitmap(context: Context): Bitmap? {
        cachedDialerIconBitmap?.let { return it }
        val drawable = resolveDialerIconDrawable(context) ?: return null
        return runCatching {
            val bmp = if (drawable is BitmapDrawable && drawable.bitmap != null) {
                drawable.bitmap
            } else {
                val w = drawable.intrinsicWidth.coerceAtLeast(144)
                val h = drawable.intrinsicHeight.coerceAtLeast(144)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { created ->
                    val canvas = Canvas(created)
                    drawable.setBounds(0, 0, canvas.width, canvas.height)
                    drawable.draw(canvas)
                }
            }
            cachedDialerIconBitmap = bmp
            bmp
        }.getOrNull()
    }

    private fun installCommonHooks(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        idPrefix: String,
        isUnlockEnabled: () -> Boolean
    ): Int {
        var hooked = 0

        val utilsClass = try {
            Class.forName(UTILS_CLASS, false, classLoader)
        } catch (_: ClassNotFoundException) {
            null
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load $UTILS_CLASS", t)
            null
        }

        if (utilsClass != null && pkgHasIconMethod == null) {
            pkgHasIconMethod = runCatching {
                utilsClass.getDeclaredMethod(
                    "pkgHasIcon",
                    Context::class.java,
                    String::class.java
                ).apply { isAccessible = true }
            }.getOrNull()
        }

        val adapterClass = try {
            Class.forName(ADAPTER_CLASS, false, classLoader)
        } catch (_: ClassNotFoundException) {
            null
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load $ADAPTER_CLASS", t)
            null
        }

        if (adapterClass != null) {
            val blacklistMethods = setOf(
                "getFreeformBlackList",
                "getFreeformBlackListFromCloud",
                "getAbnormalFreeformBlackList",
                "getAbnormalFreeformBlackListFromCloud"
            )
            for (method in adapterClass.declaredMethods) {
                if (method.name in blacklistMethods && List::class.java.isAssignableFrom(method.returnType)) {
                    if (hookReturnMinimalBlacklist(xposed, method, "$idPrefix-adapter-${method.name}-${method.parameterCount}", isUnlockEnabled)) {
                        hooked++
                    }
                } else if (
                    method.name == "calFreeformSuggestionList" &&
                    method.parameterCount >= 1 &&
                    Context::class.java.isAssignableFrom(method.parameterTypes[0])
                ) {
                    if (hookSuggestionScope(xposed, method, "$idPrefix-adapter-calSuggestion-${method.parameterCount}")) {
                        hooked++
                    }
                } else if (
                    (method.name == "inFreeformWhiteList" || method.name == "inFreeformWhiteListInSystem") &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == String::class.java
                ) {
                    if (hookWhitelistCheck(
                            xposed = xposed,
                            method = method,
                            hookId = "$idPrefix-adapter-${method.name}",
                            ctxArgIndex = -1,
                            pkgArgIndex = 0,
                            isUnlockEnabled = isUnlockEnabled
                        )
                    ) {
                        hooked++
                    }
                }
            }
        }

        if (utilsClass != null) {
            for (method in utilsClass.declaredMethods) {
                if (
                    (method.name == "getFreeformBlackList" || method.name == "getAbnormalFreeformBlackList") &&
                    List::class.java.isAssignableFrom(method.returnType)
                ) {
                    if (hookReturnMinimalBlacklist(xposed, method, "$idPrefix-utils-${method.name}-${method.parameterCount}", isUnlockEnabled)) {
                        hooked++
                    }
                } else if (
                    method.name == "packageSupportFreeform" &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 2 &&
                    method.parameterTypes[0] == Context::class.java &&
                    method.parameterTypes[1] == String::class.java
                ) {
                    if (hookWhitelistCheck(
                            xposed = xposed,
                            method = method,
                            hookId = "$idPrefix-utils-pkgSupport",
                            ctxArgIndex = 0,
                            pkgArgIndex = 1,
                            isUnlockEnabled = isUnlockEnabled
                        )
                    ) {
                        hooked++
                    }
                }
            }
        }

        return hooked
    }

    private fun hookSuggestionScope(
        xposed: XposedInterface,
        method: Method,
        hookId: String
    ): Boolean {
        return runCatching {
            method.isAccessible = true
            xposed.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId(hookId)
                .intercept(XposedInterface.Hooker { chain ->
                    val ctx = chain.args.getOrNull(0) as? Context
                    val prev = suggestionContext.get()
                    suggestionContext.set(ctx)
                    try {
                        chain.proceed()
                    } finally {
                        if (prev == null) {
                            suggestionContext.remove()
                        } else {
                            suggestionContext.set(prev)
                        }
                    }
                })
            true
        }.onFailure {
            Log.w(TAG, "Failed to hook ${method.declaringClass.simpleName}.${method.name}", it)
        }.getOrDefault(false)
    }

    private fun hookReturnMinimalBlacklist(
        xposed: XposedInterface,
        method: Method,
        hookId: String,
        isUnlockEnabled: () -> Boolean
    ): Boolean {
        return runCatching {
            method.isAccessible = true
            xposed.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId(hookId)
                .intercept(XposedInterface.Hooker { chain ->
                    val enabled = runCatching { isUnlockEnabled() }.getOrDefault(false)
                    if (enabled) {
                        ArrayList(EXCLUDED_SYSTEM_PACKAGES)
                    } else {
                        chain.proceed()
                    }
                })
            true
        }.onFailure {
            Log.w(TAG, "Failed to hook ${method.declaringClass.simpleName}.${method.name}", it)
        }.getOrDefault(false)
    }

    private fun hookWhitelistCheck(
        xposed: XposedInterface,
        method: Method,
        hookId: String,
        ctxArgIndex: Int,
        pkgArgIndex: Int,
        isUnlockEnabled: () -> Boolean
    ): Boolean {
        return runCatching {
            method.isAccessible = true
            xposed.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId(hookId)
                .intercept(XposedInterface.Hooker { chain ->
                    val enabled = runCatching { isUnlockEnabled() }.getOrDefault(false)
                    if (enabled) {
                        val rawPkg = chain.args.getOrNull(pkgArgIndex) as? String
                        val pkg = normalizePackage(rawPkg)
                        if (pkg != null && pkg !in EXCLUDED_SYSTEM_PACKAGES) {
                            val checkCtx = if (ctxArgIndex >= 0) {
                                chain.args.getOrNull(ctxArgIndex) as? Context
                            } else {
                                suggestionContext.get()
                            }
                            if (checkCtx != null) {
                                // Building app list / querying package support: require a real
                                // launcher activity so windowless system components never appear.
                                if (hasLauncherIcon(checkCtx, pkg)) {
                                    return@Hooker true
                                }
                            } else {
                                // Runtime task / activity launch in system_server:
                                // allow non-excluded apps to open in freeform.
                                return@Hooker true
                            }
                        }
                    }
                    chain.proceed()
                })
            true
        }.onFailure {
            Log.w(TAG, "Failed to hook ${method.declaringClass.simpleName}.${method.name}", it)
        }.getOrDefault(false)
    }

    private fun normalizePackage(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val pkg = raw.substringBefore('/')
        if (pkg.isBlank() || pkg == "null") return null
        return pkg
    }

    private fun hasLauncherIcon(context: Context, pkg: String): Boolean {
        val m = pkgHasIconMethod
        if (m != null) {
            val res = runCatching { m.invoke(null, context, pkg) as? Boolean }.getOrNull()
            if (res != null) return res
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setPackage(pkg)
            }
            context.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
        }.getOrDefault(false)
    }
}
