package com.qingmoink.hypersidebar

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.reflect.Method

/**
 * Controls Xiaomi HyperOS hardware "直驱供电" (Bypass Charging) directly via
 * IMiCharge's `smart_chg` channel 0x400 (1024 = OFF, 1025 = ON).
 *
 * Unlike toggling Settings.Secure `key_security_side_road_charge_state` (which
 * only changes the system's automatic bypass preference and requires SoC >= 40%
 * to trigger), writing `smart_chg` directly takes effect immediately at any
 * battery level while leaving the system's automatic bypass setting untouched.
 * When turning OFF, we also notify PowerSaveService with the session-only
 * STOP_SIDE_ROAD_CHARGE action (NOT STOP_SIDE_ROAD_CHARGE_WITH_UI) so
 * SideRoadChargeManager cancels any active bypass notification for this session
 * without disabling the user's system auto-bypass setting.
 */
internal object BypassChargeController {
    private const val TAG = "HGT-PerfTheme"
    private const val SECURITY_CENTER_PKG = "com.miui.securitycenter"
    private const val POWER_SAVE_SERVICE = "com.miui.powercenter.provider.PowerSaveService"
    private const val CHARGE_FEATURE_ACTIVITY = "com.miui.powercenter.charge.ChargeFeatureActivity"
    const val ACTION_STOP_BYPASS_SESSION = "com.miui.powercenter.action.STOP_SIDE_ROAD_CHARGE"
    private const val NOTIF_CHANNEL_ID = "com.miui.powercenter.high"
    private const val FALLBACK_NOTIF_ID = 0x7f121341
    private const val SETTING_KEY = "key_security_side_road_charge_state"
    private const val PROP_SMART_BYPASS = "persist.vendor.smart.bypass.plus"
    private const val SMART_CHG_PATH = "smart_chg"
    private const val SMART_CHG_BYPASS_ON = "1025"  // 0x400 | 1
    private const val SMART_CHG_BYPASS_OFF = "1024" // 0x400 | 0

    private var miChargeProbed = false
    private var miChargeInstance: Any? = null
    private var miChargeGetMethod: Method? = null
    private var miChargeSetMethod: Method? = null
    private var loggedReadFormat = false

    @Volatile
    private var manualForcedOn = false

    @Volatile
    private var lastAppliedState: Boolean? = null

    @Volatile
    private var lastToggleElapsedMs = 0L

    private const val HEADSUP_RETRACT_DELAY_MS = 4_500L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val retractLock = Any()
    private var pendingRetractRunnable: Runnable? = null

    @Volatile
    private var notifGeneration = 0L

    fun isSupported(context: Context): Boolean {
        val prop = readSystemProperty(PROP_SMART_BYPASS)
        if (!prop.isNullOrBlank()) return true
        val existing = runCatching {
            Settings.Secure.getInt(context.contentResolver, SETTING_KEY, -1)
        }.getOrDefault(-1)
        if (existing != -1) return true
        return ensureMiCharge() && miChargeSetMethod != null
    }

    fun isEnabled(context: Context? = null): Boolean {
        val raw = readSmartChgRaw()
        if (!loggedReadFormat && raw != null) {
            loggedReadFormat = true
            Log.i(TAG, "smart_chg initial readback: raw='$raw'")
        }
        val hw = parseSmartChgBypassActive(raw)
        if (hw != null) {
            if (!hw && manualForcedOn && !recentlyToggled()) {
                manualForcedOn = false
                lastAppliedState = false
                if (context != null) {
                    cancelBypassNotification(context)
                }
            }
            return hw
        }
        return lastAppliedState ?: false
    }

    fun recentlyToggled(): Boolean =
        lastToggleElapsedMs > 0L && SystemClock.elapsedRealtime() - lastToggleElapsedMs < 1_800L

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        lastToggleElapsedMs = SystemClock.elapsedRealtime()
        lastAppliedState = enabled
        val appCtx = context.applicationContext ?: context
        if (!enabled) {
            manualForcedOn = false
            cancelBypassNotification(appCtx)
            // Tell SideRoadChargeManager to stop bypass for THIS charge session only
            // (preserves key_security_side_road_charge_state so auto-bypass stays intact).
            runCatching {
                val intent = Intent().apply {
                    setClassName(SECURITY_CENTER_PKG, POWER_SAVE_SERVICE)
                    action = ACTION_STOP_BYPASS_SESSION
                }
                appCtx.startService(intent)
            }.onFailure {
                Log.w(TAG, "session stop broadcast failed", it)
            }
        }
        val value = if (enabled) SMART_CHG_BYPASS_ON else SMART_CHG_BYPASS_OFF
        val written = writeSmartChg(value)
        val readback = readSmartChgRaw()
        val activeNow = parseSmartChgBypassActive(readback)
        if (enabled && written && activeNow != false) {
            manualForcedOn = true
            showBypassNotification(appCtx)
        } else if (!enabled) {
            cancelBypassNotification(appCtx)
        }
        Log.i(
            TAG,
            "hardware bypass charge toggled: enabled=$enabled value=$value written=$written readback='$readback'"
        )
        return written
    }

    /**
     * Called from our PowerSaveService.onStartCommand hook when the user taps
     * the "关闭" action button on the "智能充电生效中" notification.
     */
    fun onNotificationStopRequested(context: Context) {
        val appCtx = context.applicationContext ?: context
        manualForcedOn = false
        lastAppliedState = false
        lastToggleElapsedMs = SystemClock.elapsedRealtime()
        cancelBypassNotification(appCtx)
        Thread {
            val restored = writeSmartChg(SMART_CHG_BYPASS_OFF)
            Log.i(TAG, "bypass stopped via notification button (smart_chg=$SMART_CHG_BYPASS_OFF, ok=$restored)")
        }.start()
    }

    /**
     * When the user manually forced hardware bypass ON (e.g. below the system's
     * auto-trigger SoC threshold) and then leaves the game, restore normal
     * charging and dismiss the notification so the phone charges normally.
     */
    fun onGameSessionEnded(context: Context?) {
        if (!manualForcedOn) return
        manualForcedOn = false
        lastAppliedState = false
        val appCtx = context?.applicationContext ?: context
        if (appCtx != null) {
            cancelBypassNotification(appCtx)
        }
        Thread {
            val restored = writeSmartChg(SMART_CHG_BYPASS_OFF)
            Log.i(TAG, "restored normal charging on game exit (smart_chg=$SMART_CHG_BYPASS_OFF, ok=$restored)")
        }.start()
    }

    private fun resolveNotificationId(context: Context): Int {
        val id = context.resources.getIdentifier(
            "pc_side_road_charge_notifiy_on_time_title",
            "string",
            SECURITY_CENTER_PKG
        )
        return if (id != 0) id else FALLBACK_NOTIF_ID
    }

    private fun showBypassNotification(context: Context) {
        val postedAtMs = System.currentTimeMillis()
        val generation = ++notifGeneration
        cancelPendingRetract()
        val usedFullScreenIntent = postBypassNotification(
            context = context,
            postedAtMs = postedAtMs,
            allowFloatingBanner = true
        )
        if (usedFullScreenIntent) {
            val appCtx = context.applicationContext ?: context
            val retract = Runnable {
                if (notifGeneration != generation || !manualForcedOn) return@Runnable
                val nm = appCtx.getSystemService(NotificationManager::class.java) ?: return@Runnable
                val notifId = resolveNotificationId(appCtx)
                val stillActive = runCatching {
                    nm.activeNotifications.any { it.id == notifId }
                }.getOrDefault(false)
                if (!stillActive) return@Runnable
                // Re-post the same notification ID without fullScreenIntent so
                // HeadsUpManager clears sticky status and smoothly retracts the
                // floating banner into the notification shade.
                postBypassNotification(
                    context = appCtx,
                    postedAtMs = postedAtMs,
                    allowFloatingBanner = false
                )
            }
            synchronized(retractLock) {
                if (notifGeneration == generation && manualForcedOn) {
                    pendingRetractRunnable?.let { mainHandler.removeCallbacks(it) }
                    pendingRetractRunnable = retract
                    mainHandler.postDelayed(retract, HEADSUP_RETRACT_DELAY_MS)
                }
            }
        }
    }

    private fun cancelPendingRetract() {
        synchronized(retractLock) {
            pendingRetractRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingRetractRunnable = null
        }
    }

    private fun postBypassNotification(
        context: Context,
        postedAtMs: Long,
        allowFloatingBanner: Boolean
    ): Boolean {
        var attachedFsi = false
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            val res = context.resources

            val channelNameId = res.getIdentifier(
                "battery_and_property_important_notify",
                "string",
                SECURITY_CENTER_PKG
            )
            val channelName = if (channelNameId != 0) {
                context.getString(channelNameId)
            } else {
                "电池重要通知"
            }
            if (nm.getNotificationChannel(NOTIF_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    NOTIF_CHANNEL_ID,
                    channelName,
                    NotificationManager.IMPORTANCE_HIGH
                )
                nm.createNotificationChannel(channel)
            }

            val titleId = res.getIdentifier(
                "pc_side_road_charge_notifiy_on_time_title",
                "string",
                SECURITY_CENTER_PKG
            )
            val summaryId = res.getIdentifier(
                "pc_side_road_charge_notifiy_ontime_summary",
                "string",
                SECURITY_CENTER_PKG
            )
            val buttonId = res.getIdentifier(
                "pc_side_road_charge_notifiy_ontime_button_text",
                "string",
                SECURITY_CENTER_PKG
            )
            val title = if (titleId != 0) context.getString(titleId) else "智能充电生效中"
            val summary = if (summaryId != 0) {
                context.getString(summaryId)
            } else {
                "已放缓充电速度，避免设备发热、卡顿或掉帧"
            }
            val buttonText = if (buttonId != 0) context.getString(buttonId) else "关闭"

            val batteryIconId = res.getIdentifier(
                "ic_powercenter_battery_health",
                "drawable",
                SECURITY_CENTER_PKG
            )
            val globalIconId = res.getIdentifier(
                "ic_performance_notification_global",
                "drawable",
                SECURITY_CENTER_PKG
            )
            val isInternational = isInternationalMiuiBuild()
            val smallIconId = (if (isInternational && globalIconId != 0) globalIconId else batteryIconId)
                .takeIf { it != 0 }
                ?: globalIconId.takeIf { it != 0 }
                ?: android.R.drawable.ic_lock_idle_charging

            val contentIntent = Intent().apply {
                setClassName(SECURITY_CENTER_PKG, CHARGE_FEATURE_ACTIVITY)
                putExtra("from_notification", "SideRoadChargeManager")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val contentPi = PendingIntent.getActivity(
                context,
                1,
                contentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val stopIntent = Intent().apply {
                setClassName(SECURITY_CENTER_PKG, POWER_SAVE_SERVICE)
                action = ACTION_STOP_BYPASS_SESSION
            }
            val stopPi = PendingIntent.getService(
                context,
                0,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // Match HyperOS SecurityCenter's CommonNotification (com.miui.common.tools.b.I):
            // attach miui.appIcon + miui.showAction in extras, keep ongoing=false,
            // and enable floating heads-up via Notification.extraNotification.setEnableFloat(true).
            val miuiExtras = Bundle().apply {
                if (batteryIconId != 0) {
                    putParcelable("miui.appIcon", Icon.createWithResource(context, batteryIconId))
                }
                putBoolean("miui.showAction", true)
                if (!allowFloatingBanner) {
                    putInt("miui.floatTime", 1)
                }
            }

            @Suppress("DEPRECATION")
            val builder = Notification.Builder(context, NOTIF_CHANNEL_ID)
                .setWhen(postedAtMs)
                .setPriority(NotificationManager.IMPORTANCE_HIGH)
                .setSmallIcon(smallIconId)
                .setContentIntent(contentPi)
                .setContentTitle(title)
                .setContentText(summary)
                .addAction(
                    Notification.Action.Builder(null, buttonText, stopPi).build()
                )
                .setExtras(miuiExtras)
                .setOngoing(false)
                .setOnlyAlertOnce(!allowFloatingBanner)
                .setAutoCancel(false)

            // When Game Turbo "弹幕通知" (gb_bullet_chat=1) is enabled, HyperOS SystemUI's
            // VisualInterruptionDecisionProviderImplInjector.shouldPeek() suppresses normal
            // heads-up banners in game scene ("f,miui barrage in game scene") unless
            // fullScreenIntent != null (which routes to "t,miui smart suspension" -> heads-up
            // banner while awake/unlocked). Because fullScreenIntent makes AOSP HeadsUpManager
            // mark the HUN sticky, we silently re-post without fullScreenIntent after ~4.5s
            // so the banner retracts automatically into the notification shade.
            if (allowFloatingBanner) {
                val pm = context.getSystemService(PowerManager::class.java)
                val km = context.getSystemService(KeyguardManager::class.java)
                if (pm?.isInteractive == true && km?.isKeyguardLocked == false) {
                    val noopIntent = Intent("com.qingmoink.hypersidebar.NOOP_BYPASS_HEADSUP").apply {
                        setPackage(SECURITY_CENTER_PKG)
                    }
                    val noopFsiPi = PendingIntent.getBroadcast(
                        context,
                        1025,
                        noopIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    builder.setFullScreenIntent(noopFsiPi, true)
                    attachedFsi = true
                }
            }

            val notification = builder.build()

            applyMiuiExtraNotification(
                notification = notification,
                enableFloat = allowFloatingBanner,
                enableKeyguard = false,
                customizedIcon = true
            )

            val notifId = resolveNotificationId(context)
            nm.notify(notifId, notification)
            Log.i(
                TAG,
                "bypass notification posted (id=$notifId, float=$allowFloatingBanner, fsi=$attachedFsi)"
            )
        }.onFailure {
            Log.w(TAG, "postBypassNotification failed", it)
        }
        return attachedFsi
    }

    private fun applyMiuiExtraNotification(
        notification: Notification,
        enableFloat: Boolean,
        enableKeyguard: Boolean,
        customizedIcon: Boolean
    ) {
        runCatching {
            val extraField = notification.javaClass.getDeclaredField("extraNotification").apply {
                isAccessible = true
            }
            val extra = extraField.get(notification) ?: return
            val extraClass = extra.javaClass
            invokeExtraBool(extraClass, extra, "setEnableFloat", enableFloat)
            invokeExtraBool(extraClass, extra, "setEnableKeyguard", enableKeyguard)
            invokeExtraBool(extraClass, extra, "setCustomizedIcon", customizedIcon)
        }.onFailure {
            Log.w(TAG, "applyMiuiExtraNotification failed", it)
        }
    }

    private fun invokeExtraBool(clazz: Class<*>, target: Any, methodName: String, value: Boolean) {
        runCatching {
            val method = runCatching {
                clazz.getDeclaredMethod(methodName, Boolean::class.javaPrimitiveType)
            }.getOrElse {
                clazz.getMethod(methodName, Boolean::class.javaPrimitiveType)
            }
            method.isAccessible = true
            method.invoke(target, value)
        }.onFailure {
            Log.w(TAG, "extraNotification.$methodName($value) failed", it)
        }
    }

    private fun isInternationalMiuiBuild(): Boolean {
        return runCatching {
            val clazz = Class.forName("miui.os.Build")
            clazz.getField("IS_INTERNATIONAL_BUILD").getBoolean(null)
        }.getOrDefault(false)
    }

    private fun cancelBypassNotification(context: Context) {
        notifGeneration++
        cancelPendingRetract()
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.cancel(resolveNotificationId(context))
        }.onFailure {
            Log.w(TAG, "cancelBypassNotification failed", it)
        }
    }

    private fun ensureMiCharge(): Boolean {
        if (miChargeProbed) return miChargeInstance != null
        synchronized(this) {
            if (miChargeProbed) return miChargeInstance != null
            miChargeProbed = true
            runCatching {
                val clazz = Class.forName("miui.util.IMiCharge")
                val instance = clazz.getMethod("getInstance").invoke(null) ?: return@runCatching
                miChargeInstance = instance
                miChargeGetMethod = runCatching {
                    clazz.getMethod("getMiChargePath", String::class.java)
                }.getOrNull()
                miChargeSetMethod = runCatching {
                    clazz.getMethod("setMiChargePath", String::class.java, String::class.java)
                }.getOrNull()
            }.onFailure {
                Log.w(TAG, "IMiCharge init failed for bypass controller", it)
            }
        }
        return miChargeInstance != null
    }

    private fun readSmartChgRaw(): String? {
        if (!ensureMiCharge()) return null
        val instance = miChargeInstance ?: return null
        val getter = miChargeGetMethod ?: return null
        return runCatching {
            (getter.invoke(instance, SMART_CHG_PATH) as? String)?.trim()
        }.getOrNull()
    }

    private fun writeSmartChg(value: String): Boolean {
        if (!ensureMiCharge()) return false
        val instance = miChargeInstance ?: return false
        val setter = miChargeSetMethod ?: return false
        return runCatching {
            val res = setter.invoke(instance, SMART_CHG_PATH, value)
            (res as? Boolean) ?: true
        }.onFailure {
            Log.w(TAG, "setMiChargePath($SMART_CHG_PATH, $value) failed", it)
        }.getOrDefault(false)
    }

    private fun parseSmartChgBypassActive(raw: String?): Boolean? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val token = text.split(Regex("""[\s,]+""")).firstOrNull()?.trim().orEmpty()
        if (token.isEmpty()) return null
        val parsed = if (token.startsWith("0x", ignoreCase = true)) {
            token.substring(2).toIntOrNull(16)
        } else {
            token.toIntOrNull()
        } ?: return null
        // smart_chg write format is (channelBit | enableBit): 1025 (0x401) sets bit 0x400,
        // 1024 (0x400) clears bit 0x400. Readback returns the active channel bitmask,
        // so bit 0x400 (1024) being set means bypass charging is ON.
        return (parsed and 0x400) != 0 || parsed == 1
    }

    private fun readSystemProperty(key: String): String? {
        return runCatching {
            val sp = Class.forName("android.os.SystemProperties")
            val get = sp.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, key, "") as? String)?.trim()
        }.getOrNull()
    }
}

/**
 * Full-width long card inserted directly below the "网络加速 / 内存优化" card row.
 *
 * Left half mirrors the stock "网络加速" card pixel-for-pixel ("直驱供电" + "绕过电池直接供电"
 * on the left, plus a white power-plug icon aligned with the chip/globe column above);
 * right half mirrors the "内存优化" column and houses the nested pill-capsule toggle
 * ("关闭" / "开启") styled after the "均衡模式 / 狂暴模式" capsule.
 */
internal class BypassPowerCardView(
    context: Context,
    private val onToggle: (Boolean) -> Unit
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private val textColumn: LinearLayout
    private val titleView: TextView
    private val subtitleView: TextView
    private val plugIcon: BypassPlugIconView
    private val capsule: BypassCapsuleSwitch
    private var enabledState: Boolean = false
    private var backgroundApplied: Boolean = false
    private var lastLayoutKey: String = ""

    init {
        isClickable = true
        isFocusable = false
        clipChildren = false
        clipToPadding = false
        setPadding(0, 0, 0, 0)
        background = createFallbackCardBackground()

        textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            clipChildren = false
            clipToPadding = false
        }
        titleView = TextView(context).apply {
            text = "直驱供电"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subtitleView = TextView(context).apply {
            text = "绕过电池直接供电"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(Color.argb(145, 255, 255, 255))
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
            }
        }
        textColumn.addView(titleView)
        textColumn.addView(subtitleView)

        plugIcon = BypassPlugIconView(context)

        capsule = BypassCapsuleSwitch(context) { targetEnabled ->
            if (targetEnabled != enabledState) {
                enabledState = targetEnabled
                onToggle(targetEnabled)
            }
        }

        addView(
            textColumn,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                leftMargin = dp(12)
            }
        )
        addView(
            plugIcon,
            LayoutParams(dp(24), dp(24)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
            }
        )
        addView(
            capsule,
            LayoutParams(dp(116), dp(32)).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
            }
        )
    }

    fun applyStyleFromStockCards(
        leftStockCard: ViewGroup,
        rightStockCard: View?,
        cardWidthPx: Int,
        cardHeightPx: Int
    ) {
        if (cardWidthPx <= 0 || cardHeightPx <= 0) return
        if (!backgroundApplied) {
            val stockBg = leftStockCard.background?.constantState?.newDrawable(resources)?.mutate()
            if (stockBg != null) {
                background = stockBg
            }
            backgroundApplied = true
        }

        val texts = collectTextViews(leftStockCard)
        val stockTitle = texts.maxByOrNull { it.textSize }
        val stockSub = texts.firstOrNull { it !== stockTitle }
        val stockIcon = collectIconView(leftStockCard)

        val titlePx = stockTitle?.textSize ?: titleView.textSize
        val subPx = stockSub?.textSize ?: subtitleView.textSize
        val leftHalfWidth = leftStockCard.width.takeIf { it > 0 } ?: (cardWidthPx * 0.485f).toInt()
        val rightStart = if (rightStockCard != null && rightStockCard.left > leftStockCard.left) {
            rightStockCard.left - leftStockCard.left
        } else {
            leftHalfWidth + dp(8)
        }

        val titleLeft = if (stockTitle != null && stockTitle.width > 0) {
            offsetLeftRelativeTo(leftStockCard, stockTitle).coerceIn(dp(6), leftHalfWidth / 2)
        } else {
            leftStockCard.paddingLeft.takeIf { it > 0 } ?: dp(12)
        }

        val fallbackIconSize = (cardHeightPx * 0.46f).toInt().coerceIn(dp(18), dp(28))
        val iconW = stockIcon?.width?.takeIf { it > 0 } ?: fallbackIconSize
        val iconH = stockIcon?.height?.takeIf { it > 0 } ?: fallbackIconSize
        val iconLeft = if (stockIcon != null && stockIcon.width > 0) {
            offsetLeftRelativeTo(leftStockCard, stockIcon).coerceIn(titleLeft + dp(40), leftHalfWidth - iconW)
        } else {
            (leftHalfWidth - iconW - dp(10)).coerceAtLeast(titleLeft + dp(56))
        }
        val rightEdgePad = (leftHalfWidth - (iconLeft + iconW)).coerceIn(dp(8), dp(14))

        val subTopGap = if (stockTitle != null && stockSub != null && stockTitle.height > 0) {
            val tTop = offsetTopRelativeTo(leftStockCard, stockTitle)
            val sTop = offsetTopRelativeTo(leftStockCard, stockSub)
            (sTop - (tTop + stockTitle.height)).coerceIn(0, dp(4))
        } else {
            (cardHeightPx * 0.04f).toInt().coerceIn(dp(1), dp(3))
        }

        val key = "$cardWidthPx|$cardHeightPx|$titlePx|$subPx|$titleLeft|$iconLeft|$iconW|$iconH|$rightStart|$subTopGap"
        if (key == lastLayoutKey) return
        lastLayoutKey = key

        if (stockTitle != null) {
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, stockTitle.textSize)
            titleView.setTextColor(stockTitle.currentTextColor)
            titleView.typeface = stockTitle.typeface
            titleView.includeFontPadding = stockTitle.includeFontPadding
            titleView.letterSpacing = stockTitle.letterSpacing
        }
        if (stockSub != null) {
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, stockSub.textSize)
            subtitleView.setTextColor(stockSub.currentTextColor)
            subtitleView.typeface = stockSub.typeface
            subtitleView.includeFontPadding = stockSub.includeFontPadding
            subtitleView.letterSpacing = stockSub.letterSpacing
        }

        val subLp = subtitleView.layoutParams as? LinearLayout.LayoutParams
        if (subLp != null && subLp.topMargin != subTopGap) {
            subLp.topMargin = subTopGap
            subtitleView.layoutParams = subLp
        }

        val textMaxWidth = (iconLeft - titleLeft - dp(2)).coerceAtLeast(dp(56))
        val textLp = textColumn.layoutParams as? LayoutParams
        if (textLp != null &&
            (textLp.leftMargin != titleLeft || textLp.width != textMaxWidth)
        ) {
            textLp.leftMargin = titleLeft
            textLp.width = textMaxWidth
            textLp.height = LayoutParams.WRAP_CONTENT
            textLp.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            textColumn.layoutParams = textLp
        }

        val iconLp = plugIcon.layoutParams as? LayoutParams
        if (iconLp != null &&
            (iconLp.leftMargin != iconLeft || iconLp.width != iconW || iconLp.height != iconH)
        ) {
            iconLp.leftMargin = iconLeft
            iconLp.width = iconW
            iconLp.height = iconH
            iconLp.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            plugIcon.layoutParams = iconLp
        }

        val capsuleLeft = rightStart.coerceAtLeast(iconLeft + iconW + dp(8))
        val capsuleWidth = (cardWidthPx - capsuleLeft - rightEdgePad).coerceAtLeast(dp(72))
        val targetCapsuleHeight = (cardHeightPx * 0.64f)
            .toInt()
            .coerceIn(dp(24), dp(36))
            .coerceAtMost((cardHeightPx - dp(8)).coerceAtLeast(dp(22)))

        val capsuleLp = capsule.layoutParams as? LayoutParams
        if (capsuleLp != null &&
            (capsuleLp.leftMargin != capsuleLeft ||
                capsuleLp.width != capsuleWidth ||
                capsuleLp.height != targetCapsuleHeight)
        ) {
            capsuleLp.leftMargin = capsuleLeft
            capsuleLp.width = capsuleWidth
            capsuleLp.height = targetCapsuleHeight
            capsuleLp.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            capsule.layoutParams = capsuleLp
        }

        val scaledCapsuleTextPx = (targetCapsuleHeight * 0.36f)
            .coerceAtLeast(sp(9.5f))
            .coerceAtMost(sp(12.5f))
            .coerceAtMost(titlePx * 0.90f)
        capsule.setLabelTextSizePx(scaledCapsuleTextPx)
    }

    fun setBypassEnabled(enabled: Boolean, animate: Boolean) {
        enabledState = enabled
        capsule.setChecked(enabled, animate)
    }

    fun setPerformanceMode(performance: Boolean) {
        capsule.setPerformanceMode(performance)
    }

    fun applyAppearance(palette: SidebarPalette?, typeface: Typeface?) {
        val titleTf = typeface?.let { Typeface.create(it, Typeface.BOLD) }
            ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val subTf = typeface ?: Typeface.DEFAULT
        titleView.typeface = titleTf
        subtitleView.typeface = subTf
        if (palette != null) {
            titleView.setTextColor(palette.primaryText)
            subtitleView.setTextColor(palette.secondaryText)
            val shadowR = if (palette.needsContrastShadow) 3.5f else 0f
            val shadowC = if (palette.needsContrastShadow) palette.shadowColor else Color.TRANSPARENT
            titleView.setShadowLayer(shadowR, 0f, 1f, shadowC)
            subtitleView.setShadowLayer(shadowR, 0f, 1f, shadowC)
            plugIcon.setTintColor(if (enabledState) palette.iconActive else palette.iconNormal)
        } else {
            titleView.setTextColor(Color.WHITE)
            subtitleView.setTextColor(Color.argb(145, 255, 255, 255))
            titleView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            subtitleView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            plugIcon.setTintColor(Color.WHITE)
        }
        capsule.applyAppearance(palette, typeface)
    }

    private fun createFallbackCardBackground(): Drawable {
        return GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(Color.argb(42, 255, 255, 255))
        }
    }

    private fun collectTextViews(group: ViewGroup): List<TextView> {
        val result = ArrayList<TextView>()
        fun visit(v: View) {
            if (v is TextView) result.add(v)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) visit(v.getChildAt(i))
            }
        }
        visit(group)
        return result
    }

    private fun collectIconView(group: ViewGroup): ImageView? {
        var best: ImageView? = null
        fun visit(v: View) {
            if (v is ImageView && v.visibility == View.VISIBLE && v.width > 0 && v.height > 0) {
                if (best == null || v.width * v.height > best!!.width * best!!.height) {
                    best = v
                }
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) visit(v.getChildAt(i))
            }
        }
        visit(group)
        return best
    }

    private fun offsetLeftRelativeTo(ancestor: View, descendant: View): Int {
        var x = 0
        var cur: View? = descendant
        while (cur != null && cur !== ancestor) {
            x += cur.left
            cur = cur.parent as? View
        }
        return x
    }

    private fun offsetTopRelativeTo(ancestor: View, descendant: View): Int {
        var y = 0
        var cur: View? = descendant
        while (cur != null && cur !== ancestor) {
            y += cur.top
            cur = cur.parent as? View
        }
        return y
    }

    private fun dp(value: Int): Int = (value * density + 0.5f).toInt()

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)
}

/**
 * Crisp white minimal power-plug glyph matching the stock HyperOS Game Turbo
 * feature card icons (chip, hand, globe, rocket).
 */
internal class BypassPlugIconView(context: Context) : View(context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val rect = RectF()
    private val bodyPath = Path()

    fun setTintColor(color: Int) {
        if (fillPaint.color == color) return
        fillPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val size = minOf(w, h)
        if (size <= 2f) return

        // Map a 24x24 design viewport centered inside the ImageView bounds.
        val scale = size / 24f
        val ox = (w - size) / 2f
        val oy = (h - size) / 2f
        fun sx(v: Float) = ox + v * scale
        fun sy(v: Float) = oy + v * scale

        // Left & right prongs (upright rounded pins).
        val prongRadius = 1.05f * scale
        rect.set(sx(7.8f), sy(2.8f), sx(10.0f), sy(8.4f))
        canvas.drawRoundRect(rect, prongRadius, prongRadius, fillPaint)
        rect.set(sx(14.0f), sy(2.8f), sx(16.2f), sy(8.4f))
        canvas.drawRoundRect(rect, prongRadius, prongRadius, fillPaint)

        // Top collar / shoulder bar.
        val collarRadius = 1.1f * scale
        rect.set(sx(5.0f), sy(7.4f), sx(19.0f), sy(9.7f))
        canvas.drawRoundRect(rect, collarRadius, collarRadius, fillPaint)

        // Rounded U-shaped plug body.
        bodyPath.reset()
        val bodyLeft = sx(6.1f)
        val bodyRight = sx(17.9f)
        val bodyTop = sy(8.6f)
        val bodyBottom = sy(16.2f)
        val bottomR = 5.4f * scale
        bodyPath.addRoundRect(
            RectF(bodyLeft, bodyTop, bodyRight, bodyBottom),
            floatArrayOf(0f, 0f, 0f, 0f, bottomR, bottomR, bottomR, bottomR),
            Path.Direction.CW
        )
        canvas.drawPath(bodyPath, fillPaint)

        // Tapered strain relief + straight cord stem.
        rect.set(sx(10.1f), sy(15.2f), sx(13.9f), sy(17.8f))
        canvas.drawRoundRect(rect, 1.0f * scale, 1.0f * scale, fillPaint)

        rect.set(sx(10.9f), sy(16.8f), sx(13.1f), sy(21.2f))
        canvas.drawRoundRect(rect, 1.1f * scale, 1.1f * scale, fillPaint)
    }
}

/**
 * Nested pill-capsule switch ("关闭" | "开启") modeled after the Game Turbo
 * "均衡模式 / 狂暴模式" capsule toggle.
 */
internal class BypassCapsuleSwitch(
    context: Context,
    private val onSelectionChanged: (Boolean) -> Unit
) : FrameLayout(context) {
    private val density = context.resources.displayMetrics.density
    private val offLabel: TextView
    private val onLabel: TextView
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(96, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(26, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val trackRect = RectF()
    private val thumbRect = RectF()

    private var checked: Boolean = false
    private var performancePalette: Boolean = true
    private var customTypeface: Typeface? = null
    private var fraction: Float = 0f // 0f = 关闭 (left), 1f = 开启 (right)
    private var animator: ValueAnimator? = null

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        offLabel = TextView(context).apply {
            text = "关闭"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            includeFontPadding = false
            maxLines = 1
        }
        onLabel = TextView(context).apply {
            text = "开启"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            includeFontPadding = false
            maxLines = 1
        }
        row.addView(offLabel, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        row.addView(onLabel, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        updateLabelStyles()
    }

    fun setChecked(newChecked: Boolean, animate: Boolean) {
        val target = if (newChecked) 1f else 0f
        if (checked == newChecked && animator == null && fraction == target) return
        checked = newChecked
        updateLabelStyles()
        animator?.cancel()
        animator = null
        if (!animate || width <= 0) {
            fraction = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(fraction, target).apply {
            duration = 220L
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun setPerformanceMode(performance: Boolean) {
        if (performancePalette == performance) return
        performancePalette = performance
        invalidate()
    }

    fun applyAppearance(palette: SidebarPalette?, typeface: Typeface?) {
        customTypeface = typeface
        if (palette != null && palette.isLightBackground) {
            trackPaint.color = Color.argb(115, 20, 24, 32)
            strokePaint.color = Color.argb(46, 0, 0, 0)
        } else {
            trackPaint.color = Color.argb(96, 0, 0, 0)
            strokePaint.color = Color.argb(26, 255, 255, 255)
        }
        updateLabelStyles()
        invalidate()
    }

    fun setLabelTextSizePx(px: Float) {
        if (px <= 0f) return
        if (kotlin.math.abs(offLabel.textSize - px) < 0.25f) return
        offLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        onLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val wantOn = event.x >= width / 2f
            if (wantOn != checked) {
                setChecked(wantOn, animate = true)
                onSelectionChanged(wantOn)
            }
            performClick()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 2f || h <= 2f) return

        val halfStroke = strokePaint.strokeWidth / 2f
        val radius = (h - strokePaint.strokeWidth) / 2f
        trackRect.set(halfStroke, halfStroke, w - halfStroke, h - halfStroke)
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint)
        canvas.drawRoundRect(trackRect, radius, radius, strokePaint)

        val inset = (h * 0.065f).coerceIn(1.5f * density, 2.2f * density)
        val thumbW = (w - inset * 2f) / 2f
        val thumbLeft = inset + fraction * thumbW
        val thumbRadius = (h - inset * 2f) / 2f
        thumbRect.set(thumbLeft, inset, thumbLeft + thumbW, h - inset)

        val offColor = Color.argb(74, 255, 255, 255)
        val onStart = if (performancePalette) Color.parseColor("#C61D18") else Color.parseColor("#3482FF")
        val onEnd = if (performancePalette) Color.parseColor("#A41410") else Color.parseColor("#1E6BE0")

        val blendedStart = blendArgb(offColor, onStart, fraction)
        val blendedEnd = blendArgb(offColor, onEnd, fraction)
        thumbPaint.shader = LinearGradient(
            thumbRect.left,
            0f,
            thumbRect.right,
            0f,
            blendedStart,
            blendedEnd,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(thumbRect, thumbRadius, thumbRadius, thumbPaint)
    }

    private fun updateLabelStyles() {
        val activeColor = Color.WHITE
        val inactiveColor = Color.argb(155, 255, 255, 255)
        val boldTf = customTypeface?.let { Typeface.create(it, Typeface.BOLD) } ?: Typeface.DEFAULT_BOLD
        val normTf = customTypeface ?: Typeface.DEFAULT
        if (checked) {
            onLabel.setTextColor(activeColor)
            onLabel.typeface = boldTf
            offLabel.setTextColor(inactiveColor)
            offLabel.typeface = normTf
        } else {
            offLabel.setTextColor(activeColor)
            offLabel.typeface = boldTf
            onLabel.setTextColor(inactiveColor)
            onLabel.typeface = normTf
        }
    }

    private fun blendArgb(c1: Int, c2: Int, t: Float): Int {
        val clamped = t.coerceIn(0f, 1f)
        val a = (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * clamped).toInt()
        val r = (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * clamped).toInt()
        val g = (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * clamped).toInt()
        val b = (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * clamped).toInt()
        return Color.argb(a, r, g, b)
    }
}
