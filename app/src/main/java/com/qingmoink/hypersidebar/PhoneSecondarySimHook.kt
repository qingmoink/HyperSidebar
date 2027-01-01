package com.qingmoink.hypersidebar

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

/**
 * Hooks `com.android.phone` (`TeleService.apk`) so HyperOS's native
 * `FiveGGameController` initializes and enforces Game Turbo's
 * "Disable secondary SIM" (`gb_disable_ndds`) setting on devices where
 * `support_disable_ndds_sim` is omitted from device_features XML.
 */
internal object PhoneSecondarySimHook {
    private const val TAG = "HGT-PhoneSim"
    private const val CONTROLLER_CLASS = "com.android.phone.FiveGGameController"
    private const val FEATURE_PARSER_CLASS = "miui.util.FeatureParser"

    @Volatile
    private var controllerClassRef: Class<*>? = null

    fun install(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        isEnabled: () -> Boolean
    ) {
        val summary = ArrayList<String>()

        // 1. Hook miui.util.FeatureParser.getBoolean("support_disable_ndds_sim", ...)
        runCatching {
            val parserClass = Class.forName(FEATURE_PARSER_CLASS, false, classLoader)
            val getBoolean = parserClass.getMethod(
                "getBoolean",
                String::class.java,
                Boolean::class.javaPrimitiveType
            )
            xposed.hook(getBoolean)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/phone-feature-parser")
                .intercept(XposedInterface.Hooker { chain ->
                    val key = chain.args.getOrNull(0) as? String
                    if (key == ThemePrefs.FEATURE_GAME_DISABLE_NDDS_SIM && isEnabled()) {
                        return@Hooker true
                    }
                    chain.proceed()
                })
            summary.add("parser=ok")
        }.onFailure {
            summary.add("parser=miss")
            Log.w(TAG, "FeatureParser unavailable in com.android.phone", it)
        }

        // 2. Hook FiveGGameController.isFeatureSupported() directly (also bypasses IS_INTERNATIONAL_BUILD)
        runCatching {
            val ctrlClass = Class.forName(CONTROLLER_CLASS, false, classLoader)
            controllerClassRef = ctrlClass
            val isSupported: Method = ctrlClass.getDeclaredMethod("isFeatureSupported")
            isSupported.isAccessible = true
            xposed.hook(isSupported)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("hgt-perftheme/phone-ndds-supported")
                .intercept(XposedInterface.Hooker { chain ->
                    if (isEnabled()) {
                        return@Hooker true
                    }
                    chain.proceed()
                })
            summary.add("controller=ok")
        }.onFailure {
            summary.add("controller=miss")
            Log.w(TAG, "FiveGGameController not present on this ROM", it)
        }

        Log.i(TAG, "Phone secondary SIM hooks installed (${summary.joinToString(", ")}, enabled=${isEnabled()})")
        ModuleLogger.xposed(
            LogEntryLevel.INFO,
            "PhoneSim",
            "Phone secondary SIM hooks installed (${summary.joinToString(", ")}, enabled=${isEnabled()})"
        )
    }

    fun onUnlockStateChanged(enabled: Boolean) {
        if (!enabled) return
        val ctrlClass = controllerClassRef ?: return
        Handler(Looper.getMainLooper()).post {
            runCatching {
                val initMethod = ctrlClass.getDeclaredMethod("init")
                initMethod.isAccessible = true
                val instance = initMethod.invoke(null)
                Log.i(TAG, "FiveGGameController.init() invoked on live toggle: instance=${instance != null}")
            }.onFailure {
                Log.w(TAG, "Failed to lazily initialize FiveGGameController", it)
            }
        }
    }
}
