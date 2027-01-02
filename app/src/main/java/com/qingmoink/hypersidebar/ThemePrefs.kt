package com.qingmoink.hypersidebar

import android.content.Context
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Build
import java.io.File

internal enum class SidebarMetric(val key: String) {
    CPU("cpu"),
    MEMORY("memory"),
    GPU("gpu"),
    FAN("fan"),
    SOC_TEMP("soc_temp"),
    BATTERY_TEMP("battery_temp"),
    CHARGE_POWER("charge_power");

    companion object {
        val DEFAULT_ENABLED: Set<SidebarMetric> = linkedSetOf(CPU, MEMORY, GPU, FAN)

        fun parse(raw: String?): Set<SidebarMetric> {
            if (raw == null) return DEFAULT_ENABLED
            if (raw.isBlank()) return emptySet()
            val byKey = entries.associateBy { it.key }
            val result = LinkedHashSet<SidebarMetric>()
            for (token in raw.split(',')) {
                byKey[token.trim()]?.let { result.add(it) }
            }
            return result
        }

        fun encode(selected: Set<SidebarMetric>): String {
            return entries.filter { it in selected }.joinToString(",") { it.key }
        }
    }
}

internal enum class ChartMetric(val key: String) {
    FPS("fps"),
    SOC_TEMP("soc_temp"),
    BATTERY_TEMP("battery_temp"),
    CHARGE_POWER("charge_power"),
    FAN_RPM("fan_rpm"),
    PING("ping");

    companion object {
        val DEFAULT: ChartMetric = FPS

        fun parse(raw: String?): ChartMetric {
            return entries.firstOrNull { it.key == raw?.trim() } ?: DEFAULT
        }
    }
}

internal enum class LogOutputLevel(
    val key: String,
    val priority: Int
) {
    NORMAL("normal", 1),
    OFF("off", 5);

    companion object {
        val DEFAULT: LogOutputLevel = NORMAL

        fun parse(raw: String?): LogOutputLevel {
            return when (raw?.trim()?.lowercase()) {
                "off", "disabled", "none" -> OFF
                else -> NORMAL
            }
        }
    }
}

internal enum class BackgroundMediaType(val key: String) {
    IMAGE("image"),
    VIDEO("video");

    companion object {
        fun parse(raw: String?): BackgroundMediaType {
            return entries.firstOrNull { it.key == raw?.trim() } ?: IMAGE
        }
    }
}

internal enum class SlideshowOrder(val key: String) {
    SEQUENTIAL("sequential"),
    RANDOM("random");

    companion object {
        val DEFAULT: SlideshowOrder = SEQUENTIAL

        fun parse(raw: String?): SlideshowOrder {
            return entries.firstOrNull { it.key == raw?.trim() } ?: DEFAULT
        }
    }
}

internal enum class SidebarTarget(val key: String) {
    GAME("game"),
    VIDEO("video");

    fun other(): SidebarTarget = if (this == GAME) VIDEO else GAME
}

internal enum class BackgroundSyncMode(val key: String) {
    NONE("none"),
    GAME_FOLLOWS_VIDEO("game_follows_video"),
    VIDEO_FOLLOWS_GAME("video_follows_game");

    companion object {
        val DEFAULT: BackgroundSyncMode = NONE

        fun parse(raw: String?): BackgroundSyncMode {
            return entries.firstOrNull { it.key == raw?.trim() } ?: DEFAULT
        }
    }
}

internal enum class SidebarStyleMode(val key: String) {
    DEFAULT("default"),
    DYNAMIC("dynamic"),
    CUSTOM("custom");

    companion object {
        val DEFAULT_MODE: SidebarStyleMode = DEFAULT

        fun parse(raw: String?): SidebarStyleMode {
            return entries.firstOrNull { it.key == raw?.trim() } ?: DEFAULT_MODE
        }
    }
}

internal enum class SidebarMaterialStyle(val key: String) {
    STOCK_FROSTED("stock_frosted"),
    SOFT_GLASS("soft_glass"),
    LIQUID_GLASS("liquid_glass");

    companion object {
        val DEFAULT: SidebarMaterialStyle = STOCK_FROSTED

        fun parse(raw: String?): SidebarMaterialStyle {
            return entries.firstOrNull { it.key == raw?.trim() } ?: DEFAULT
        }
    }
}

internal data class VideoCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun encode(): String = "$left,$top,$right,$bottom"

    /**
     * Builds a TextureView transform matrix that frames the normalized crop
     * rectangle `[left..right] × [top..bottom]` to cover `viewWidth × viewHeight`
     * without distorting the video's aspect ratio or leaving black edges.
     */
    fun buildTextureMatrix(
        viewWidth: Int,
        viewHeight: Int,
        videoWidth: Int,
        videoHeight: Int
    ): Matrix {
        val matrix = Matrix()
        if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) {
            return matrix
        }
        val cropW = (right - left).coerceIn(0.01f, 1f)
        val cropH = (bottom - top).coerceIn(0.01f, 1f)
        val cx = ((left + right) * 0.5f).coerceIn(0f, 1f)
        val cy = ((top + bottom) * 0.5f).coerceIn(0f, 1f)

        val subW = cropW * videoWidth
        val subH = cropH * videoHeight
        val coverScale = maxOf(viewWidth / subW, viewHeight / subH)
        val dispW = videoWidth * coverScale
        val dispH = videoHeight * coverScale

        val sx = dispW / viewWidth
        val sy = dispH / viewHeight
        val minTx = (viewWidth - dispW).coerceAtMost(0f)
        val minTy = (viewHeight - dispH).coerceAtMost(0f)
        val tx = (viewWidth * 0.5f - cx * dispW).coerceIn(minTx, 0f)
        val ty = (viewHeight * 0.5f - cy * dispH).coerceIn(minTy, 0f)

        matrix.setScale(sx, sy)
        matrix.postTranslate(tx, ty)
        return matrix
    }

    companion object {
        val DEFAULT = VideoCropRect(0f, 0f, 1f, 1f)

        fun parse(raw: String?): VideoCropRect {
            if (raw.isNullOrBlank()) return DEFAULT
            val parts = raw.split(',')
            if (parts.size != 4) return DEFAULT
            val l = parts[0].trim().toFloatOrNull() ?: return DEFAULT
            val t = parts[1].trim().toFloatOrNull() ?: return DEFAULT
            val r = parts[2].trim().toFloatOrNull() ?: return DEFAULT
            val b = parts[3].trim().toFloatOrNull() ?: return DEFAULT
            if (!l.isFinite() || !t.isFinite() || !r.isFinite() || !b.isFinite()) return DEFAULT
            val cl = l.coerceIn(0f, 0.99f)
            val ct = t.coerceIn(0f, 0.99f)
            val cr = r.coerceIn(cl + 0.01f, 1f)
            val cb = b.coerceIn(ct + 0.01f, 1f)
            return VideoCropRect(cl, ct, cr, cb)
        }
    }
}

internal enum class FeatureCategory {
    GAME_TOOLBOX,
    VIDEO_TOOLBOX,
    VIDEO_AUDIO_ENHANCE,
    OTHER
}

internal enum class FeatureSupportState(val code: Int) {
    UNLOCKABLE(0),
    NATIVE_SUPPORTED(1),
    HARDWARE_UNSUPPORTED(2),
    SUPERSEDED_BY_DUAL_DPU(3),
    SUPERSEDED_BY_DSDA(4);

    companion object {
        fun fromCode(code: Int): FeatureSupportState =
            entries.firstOrNull { it.code == code } ?: UNLOCKABLE
    }
}

internal enum class ExclusiveFeature(
    val prefKey: String,
    val category: FeatureCategory
) {
    // Game Turbo (游戏工具箱)
    GAME_GUNSIGHT(ThemePrefs.KEY_UNLOCK_GUNSIGHT, FeatureCategory.GAME_TOOLBOX),
    GAME_MACRO_BLACKLIST(ThemePrefs.KEY_UNLOCK_MACRO_BLACKLIST, FeatureCategory.GAME_TOOLBOX),
    GAME_AUDIO_WHITELIST(ThemePrefs.KEY_UNLOCK_GAME_AUDIO_WHITELIST, FeatureCategory.GAME_TOOLBOX),
    GAME_GPU_TUNER(ThemePrefs.KEY_UNLOCK_GAME_GPU_TUNER, FeatureCategory.GAME_TOOLBOX),
    GAME_UPQ(ThemePrefs.KEY_UNLOCK_GAME_UPQ, FeatureCategory.GAME_TOOLBOX),
    GAME_VRS(ThemePrefs.KEY_UNLOCK_GAME_VRS, FeatureCategory.GAME_TOOLBOX),
    GAME_GPU_FRC(ThemePrefs.KEY_UNLOCK_GAME_GPU_FRC, FeatureCategory.GAME_TOOLBOX),
    GAME_NO_CLOUD_FPS_LIMIT(ThemePrefs.KEY_UNLOCK_GAME_NO_CLOUD_FPS_LIMIT, FeatureCategory.GAME_TOOLBOX),
    GAME_GYRO_BOOST(ThemePrefs.KEY_UNLOCK_GAME_GYRO_BOOST, FeatureCategory.GAME_TOOLBOX),
    GAME_HDR(ThemePrefs.KEY_UNLOCK_GAME_HDR, FeatureCategory.GAME_TOOLBOX),
    GAME_WILD_BOOST(ThemePrefs.KEY_UNLOCK_GAME_WILD_BOOST, FeatureCategory.GAME_TOOLBOX),
    GAME_HANGUP(ThemePrefs.KEY_UNLOCK_GAME_HANGUP, FeatureCategory.GAME_TOOLBOX),
    GAME_WIFI_LOW_LATENCY(ThemePrefs.KEY_UNLOCK_GAME_WIFI_LOW_LATENCY, FeatureCategory.GAME_TOOLBOX),
    GAME_DISABLE_SECONDARY_SIM(ThemePrefs.KEY_UNLOCK_GAME_DISABLE_SECONDARY_SIM, FeatureCategory.GAME_TOOLBOX),
    GAME_ADD_SYSTEM_APPS(ThemePrefs.KEY_UNLOCK_GAME_ADD_SYSTEM_APPS, FeatureCategory.GAME_TOOLBOX),

    // Video Toolbox (视频工具箱)
    VTB_HANGUP(ThemePrefs.KEY_UNLOCK_VTB_HANGUP, FeatureCategory.VIDEO_TOOLBOX),
    VTB_DISPLAY_STYLE(ThemePrefs.KEY_UNLOCK_VTB_DISPLAY_STYLE, FeatureCategory.VIDEO_TOOLBOX),
    VTB_FULL_DISPLAY_STYLE(ThemePrefs.KEY_UNLOCK_VTB_FULL_DISPLAY_STYLE, FeatureCategory.VIDEO_TOOLBOX),
    VTB_THEATRE_MODE(ThemePrefs.KEY_UNLOCK_VTB_THEATRE_MODE, FeatureCategory.VIDEO_TOOLBOX),
    VTB_DUAL_CORE_VISUAL(ThemePrefs.KEY_UNLOCK_VTB_DUAL_CORE_VISUAL, FeatureCategory.VIDEO_TOOLBOX),
    VTB_FRC(ThemePrefs.KEY_UNLOCK_VTB_FRC, FeatureCategory.VIDEO_TOOLBOX),
    VTB_SUPER_RES(ThemePrefs.KEY_UNLOCK_VTB_SUPER_RES, FeatureCategory.VIDEO_TOOLBOX),
    VTB_VPP_AIE(ThemePrefs.KEY_UNLOCK_VTB_VPP_AIE, FeatureCategory.VIDEO_TOOLBOX),
    VTB_DOLBY_VISION(ThemePrefs.KEY_UNLOCK_VTB_DOLBY_VISION, FeatureCategory.VIDEO_TOOLBOX),

    // Video Toolbox -> Audio Enhancement (视频工具箱 → 音效增强)
    VTB_AUDIO_DOLBY(ThemePrefs.KEY_UNLOCK_VTB_AUDIO_DOLBY, FeatureCategory.VIDEO_AUDIO_ENHANCE),
    VTB_AUDIO_IMMERSIVE(ThemePrefs.KEY_UNLOCK_VTB_AUDIO_IMMERSIVE, FeatureCategory.VIDEO_AUDIO_ENHANCE),
    VTB_AUDIO_HEAD_TRACKING(ThemePrefs.KEY_UNLOCK_VTB_AUDIO_HEAD_TRACKING, FeatureCategory.VIDEO_AUDIO_ENHANCE),
    VTB_AUDIO_HEAD_TRACKING_WHITELIST(
        ThemePrefs.KEY_UNLOCK_VTB_AUDIO_HEAD_TRACKING_WHITELIST,
        FeatureCategory.VIDEO_AUDIO_ENHANCE
    ),
    VTB_AUDIO_SURROUND_VOCAL(ThemePrefs.KEY_UNLOCK_VTB_AUDIO_SURROUND_VOCAL, FeatureCategory.VIDEO_AUDIO_ENHANCE),

    // Other (其他)
    OTHER_FREEFORM_BLACKLIST(ThemePrefs.KEY_UNLOCK_OTHER_FREEFORM_BLACKLIST, FeatureCategory.OTHER);

    companion object {
        val GAME_FEATURES: List<ExclusiveFeature> =
            entries.filter { it.category == FeatureCategory.GAME_TOOLBOX }
        val VIDEO_FEATURES: List<ExclusiveFeature> =
            entries.filter { it.category == FeatureCategory.VIDEO_TOOLBOX }
        val AUDIO_FEATURES: List<ExclusiveFeature> =
            entries.filter { it.category == FeatureCategory.VIDEO_AUDIO_ENHANCE }
        val OTHER_FEATURES: List<ExclusiveFeature> =
            entries.filter { it.category == FeatureCategory.OTHER }
        val ALL_KEYS: Set<String> = entries.mapTo(HashSet()) { it.prefKey }
    }
}

/**
 * Remote preferences shared by the module app and the securitycenter host
 * process through libxposed's remote preferences API.
 */
internal object ThemePrefs {
    const val GROUP = "perf-theme"

    const val KEY_ENABLED = "enabled"
    const val KEY_BACKGROUND_ENABLED = "background_enabled"
    const val KEY_BACKGROUND_OPACITY = "background_opacity"
    const val KEY_PORTRAIT_OPACITY = "portrait_background_opacity"
    const val KEY_LANDSCAPE_OPACITY = "landscape_background_opacity"
    const val KEY_BACKGROUND_REVISION = "background_revision"
    const val KEY_PORTRAIT_SET = "portrait_set"
    const val KEY_LANDSCAPE_SET = "landscape_set"
    const val KEY_PORTRAIT_TYPE = "portrait_type"
    const val KEY_LANDSCAPE_TYPE = "landscape_type"
    const val KEY_PORTRAIT_VIDEO_CROP = "portrait_video_crop"
    const val KEY_LANDSCAPE_VIDEO_CROP = "landscape_video_crop"
    const val KEY_PORTRAIT_GALLERY = "portrait_gallery"
    const val KEY_LANDSCAPE_GALLERY = "landscape_gallery"
    const val KEY_PORTRAIT_ACTIVE_IMAGE = "portrait_active_image"
    const val KEY_LANDSCAPE_ACTIVE_IMAGE = "landscape_active_image"
    const val KEY_PORTRAIT_SLIDESHOW_ENABLED = "portrait_slideshow_enabled"
    const val KEY_LANDSCAPE_SLIDESHOW_ENABLED = "landscape_slideshow_enabled"
    const val KEY_PORTRAIT_SLIDESHOW_ORDER = "portrait_slideshow_order"
    const val KEY_LANDSCAPE_SLIDESHOW_ORDER = "landscape_slideshow_order"
    const val KEY_PORTRAIT_VIDEO_ENABLED = "portrait_video_enabled"
    const val KEY_LANDSCAPE_VIDEO_ENABLED = "landscape_video_enabled"
    const val KEY_PORTRAIT_VIDEO_SET = "portrait_video_set"
    const val KEY_LANDSCAPE_VIDEO_SET = "landscape_video_set"
    const val KEY_PORTRAIT_USE_DEFAULT = "portrait_use_default"
    const val KEY_LANDSCAPE_USE_DEFAULT = "landscape_use_default"
    const val KEY_BACKGROUND_SYNC_MODE = "background_sync_mode"
    const val KEY_VIDEO_RESUME_POSITION = "video_resume_position"

    // Video Toolbox sidebar background keys
    const val KEY_VIDEO_PORTRAIT_OPACITY = "vtb_portrait_background_opacity"
    const val KEY_VIDEO_LANDSCAPE_OPACITY = "vtb_landscape_background_opacity"
    const val KEY_VIDEO_PORTRAIT_SET = "vtb_portrait_set"
    const val KEY_VIDEO_LANDSCAPE_SET = "vtb_landscape_set"
    const val KEY_VIDEO_PORTRAIT_TYPE = "vtb_portrait_type"
    const val KEY_VIDEO_LANDSCAPE_TYPE = "vtb_landscape_type"
    const val KEY_VIDEO_PORTRAIT_VIDEO_CROP = "vtb_portrait_video_crop"
    const val KEY_VIDEO_LANDSCAPE_VIDEO_CROP = "vtb_landscape_video_crop"
    const val KEY_VIDEO_PORTRAIT_GALLERY = "vtb_portrait_gallery"
    const val KEY_VIDEO_LANDSCAPE_GALLERY = "vtb_landscape_gallery"
    const val KEY_VIDEO_PORTRAIT_ACTIVE_IMAGE = "vtb_portrait_active_image"
    const val KEY_VIDEO_LANDSCAPE_ACTIVE_IMAGE = "vtb_landscape_active_image"
    const val KEY_VIDEO_PORTRAIT_SLIDESHOW_ENABLED = "vtb_portrait_slideshow_enabled"
    const val KEY_VIDEO_LANDSCAPE_SLIDESHOW_ENABLED = "vtb_landscape_slideshow_enabled"
    const val KEY_VIDEO_PORTRAIT_SLIDESHOW_ORDER = "vtb_portrait_slideshow_order"
    const val KEY_VIDEO_LANDSCAPE_SLIDESHOW_ORDER = "vtb_landscape_slideshow_order"
    const val KEY_VIDEO_PORTRAIT_VIDEO_ENABLED = "vtb_portrait_video_enabled"
    const val KEY_VIDEO_LANDSCAPE_VIDEO_ENABLED = "vtb_landscape_video_enabled"
    const val KEY_VIDEO_PORTRAIT_VIDEO_SET = "vtb_portrait_video_set"
    const val KEY_VIDEO_LANDSCAPE_VIDEO_SET = "vtb_landscape_video_set"
    const val KEY_VIDEO_PORTRAIT_USE_DEFAULT = "vtb_portrait_use_default"
    const val KEY_VIDEO_LANDSCAPE_USE_DEFAULT = "vtb_landscape_use_default"
    const val KEY_VISIBLE_METRICS = "visible_metrics"
    const val KEY_DETAILED_CORE_USAGE = "detailed_core_usage"
    const val KEY_CHART_METRIC = "chart_metric"
    const val KEY_HIDE_GAME_HEADER = "hide_game_header"
    const val KEY_SIDEBAR_MATERIAL = "sidebar_material"
    const val KEY_FULL_DOCK_CAPSULE = "full_dock_capsule"
    const val KEY_LANDSCAPE_TWO_COL_DOCK = "landscape_two_col_dock"
    const val KEY_LOG_LEVEL = "log_level"

    // Sidebar text, icon color & custom font settings
    const val KEY_STYLE_MODE = "sidebar_style_mode"
    const val KEY_STYLE_VIDEO_REALTIME = "sidebar_style_video_realtime"
    const val KEY_STYLE_CONTRAST_BOOST = "sidebar_style_contrast_boost"
    const val KEY_STYLE_TEXT_COLOR = "sidebar_style_text_color"
    const val KEY_STYLE_SUBTEXT_COLOR = "sidebar_style_subtext_color"
    const val KEY_STYLE_ICON_COLOR = "sidebar_style_icon_color"
    const val KEY_STYLE_ACCENT_COLOR = "sidebar_style_accent_color"
    const val KEY_CUSTOM_FONT_ENABLED = "sidebar_custom_font_enabled"
    const val KEY_CUSTOM_FONT_NAME = "sidebar_custom_font_name"
    const val KEY_STYLE_REVISION = "sidebar_style_revision"

    const val DEFAULT_STYLE_TEXT_COLOR = 0xFFF5F7FA.toInt()
    const val DEFAULT_STYLE_SUBTEXT_COLOR = 0xB8E2E6EC.toInt()
    const val DEFAULT_STYLE_ICON_COLOR = 0xFFF5F7FA.toInt()
    const val DEFAULT_STYLE_ACCENT_COLOR = 0xFF3A8BFF.toInt()
    const val CUSTOM_FONT_REMOTE_FILE = "sidebar_custom_font.ttf"
    const val CUSTOM_FONT_LOCAL_FILE = "custom_sidebar_font.ttf"
    const val MAX_FONT_BYTES = 32L * 1024L * 1024L

    // Game Turbo exclusive feature unlock keys
    const val KEY_UNLOCK_GUNSIGHT = "unlock_game_gunsight"
    const val KEY_UNLOCK_MACRO_BLACKLIST = "unlock_game_macro_blacklist"
    const val KEY_UNLOCK_GAME_AUDIO_WHITELIST = "unlock_game_audio_whitelist"
    const val KEY_UNLOCK_GAME_GPU_TUNER = "unlock_game_gpu_tuner"
    const val KEY_UNLOCK_GAME_UPQ = "unlock_game_upq"
    const val KEY_UNLOCK_GAME_VRS = "unlock_game_vrs"
    const val KEY_UNLOCK_GAME_GPU_FRC = "unlock_game_gpu_frc"
    const val KEY_UNLOCK_GAME_NO_CLOUD_FPS_LIMIT = "unlock_game_no_cloud_fps_limit"
    const val KEY_UNLOCK_GAME_GYRO_BOOST = "unlock_game_gyro_boost"
    const val KEY_UNLOCK_GAME_HDR = "unlock_game_hdr"
    const val KEY_UNLOCK_GAME_WILD_BOOST = "unlock_game_wild_boost"
    const val KEY_UNLOCK_GAME_HANGUP = "unlock_game_hangup"
    const val KEY_UNLOCK_GAME_WIFI_LOW_LATENCY = "unlock_game_wifi_low_latency"
    const val KEY_UNLOCK_GAME_DISABLE_SECONDARY_SIM = "unlock_game_disable_secondary_sim"
    const val KEY_UNLOCK_GAME_ADD_SYSTEM_APPS = "unlock_game_add_system_apps"

    // Video Toolbox exclusive feature unlock keys
    const val KEY_UNLOCK_VTB_HANGUP = "unlock_vtb_hangup"
    const val KEY_UNLOCK_VTB_DISPLAY_STYLE = "unlock_vtb_display_style"
    const val KEY_UNLOCK_VTB_FULL_DISPLAY_STYLE = "unlock_vtb_full_display_style"
    const val KEY_UNLOCK_VTB_THEATRE_MODE = "unlock_vtb_theatre_mode"
    const val KEY_UNLOCK_VTB_DUAL_CORE_VISUAL = "unlock_vtb_dual_core_visual"
    const val KEY_UNLOCK_VTB_FRC = "unlock_vtb_frc"
    const val KEY_UNLOCK_VTB_SUPER_RES = "unlock_vtb_super_res"
    const val KEY_UNLOCK_VTB_VPP_AIE = "unlock_vtb_vpp_aie"
    const val KEY_UNLOCK_VTB_DOLBY_VISION = "unlock_vtb_dolby_vision"
    const val KEY_UNLOCK_VTB_AUDIO_DOLBY = "unlock_vtb_audio_dolby"
    const val KEY_UNLOCK_VTB_AUDIO_IMMERSIVE = "unlock_vtb_audio_immersive"
    const val KEY_UNLOCK_VTB_AUDIO_HEAD_TRACKING = "unlock_vtb_audio_head_tracking"
    const val KEY_UNLOCK_VTB_AUDIO_HEAD_TRACKING_WHITELIST = "unlock_vtb_audio_head_tracking_whitelist"
    const val KEY_UNLOCK_VTB_AUDIO_SURROUND_VOCAL = "unlock_vtb_audio_surround_vocal"

    // Other exclusive feature unlock keys
    const val KEY_UNLOCK_OTHER_FREEFORM_BLACKLIST = "unlock_other_freeform_blacklist"

    // Xiaomi FeatureParser keys
    const val FEATURE_GAME_GUNSIGHT = "support_game_gunsight"
    const val FEATURE_GAME_MACRO = "support_mi_game_macro"
    const val PKG_XIAOMI_MACRO = "com.xiaomi.macro"
    const val PKG_XIAOMI_JOYOSE = "com.xiaomi.joyose"
    const val SETTING_GPU_TUNER_SWITCH = "GPUTUNER_SWITCH"
    const val FEATURE_GAME_DISPLAY_MODE = "support_displayfeature_gamemode"
    const val FEATURE_GAME_DISPLAY_HDR = "support_displayfeature_gamemode_HDR"
    const val FEATURE_GAME_WILD_BOOST = "support_wild_boost"
    const val FEATURE_WILD_BOOST_REGION_WHITELIST = "wild_boost_region_white_list"
    const val FEATURE_GAME_WIFI_LOW_LATENCY = "support_wifi_low_latency_mode"
    const val FEATURE_GAME_NETWORK_RPS = "support_network_rps_mode"
    const val FEATURE_GAME_DISABLE_NDDS_SIM = "support_disable_ndds_sim"
    const val FEATURE_VIDEO_TOOL_BOX = "is_support_video_tool_box"
    const val FEATURE_REMOVE_SCREEN_OFF_HOLD_ON = "remove_screen_off_hold_on"
    const val FEATURE_SUPPORT_HANGUP_SCREEN_OFF = "support_hangup_while_screen_off"
    const val FEATURE_VTB_DISPLAY_EFFECT = "support_videobox_display_effect"
    const val FEATURE_SIMPLIFIED_COLOR_MODE = "support_simplified_colormode"
    const val FEATURE_VTB_CINEMA_3D_LUT = "support_videobox_cinema_adapt_ce"
    const val FEATURE_DUAL_DPU_STRING = "support_dual_dpu"
    const val FEATURE_DOLBY_VERSION_BRIGHTEN = "support_dolby_version_brighten"

    // Game / Video / Audio SystemProperties keys
    const val PROP_GAME_GYRO_BOOST = "ro.miui.support.gyroboost"
    const val PROP_GAME_HDR_MTK = "ro.vendor.pq.disp_game_HDR_support"
    const val PROP_GAME_SUPPORT_YSRE = "persist.sys.smartop.support_ysre"
    const val PROP_GAME_GPP_FRC_SUPPORT = "ro.vendor.gpp.frc.support"
    const val PROP_GAME_GPP_CREATE_EXT = "vendor.gpp.create_frc_extension"
    const val PROP_GAME_GPP_FRC_ENABLE = "vendor.gpp.frc.enable"
    const val PROP_GAME_GPP_SUN_INTERP = "vendor.gpp.frc.interp.factor"
    const val PROP_GAME_GPP_SUN_UPSCALE = "vendor.gpp.frc.upscale.ratio"
    const val PROP_GAME_GPP_GFRC_INTERP = "vendor.gpp.gfrc.interp.rate"
    const val PROP_GAME_GPP_GFRC_UPSCALE = "vendor.gpp.gfrc.upscale.ratio"
    const val PROP_GAME_AUDIO_EFFECT = "ro.vendor.audio.game.effect"
    const val PROP_GAME_AUDIO_FPSOP_SWITCH = "persist.vendor.audio.fpsop.game.effect.switch"
    const val PROP_GAME_AUDIO_FPSOP_SPEAKER = "persist.vendor.audio.fpsop.game.effect.speaker"
    const val PROP_VIDEO_SERVER_SUPPORT = "debug.config.media.video.server.support"
    const val PROP_VIDEO_STYLE_SUPPORT = "ro.vendor.media.video.style.support"
    const val PROP_VIDEO_STYLE_BY_LAYER = "ro.vendor.video.style.by.layer.support"
    const val PROP_VIDEO_BOX_VERSION = "ro.vendor.video_box.version"
    const val PROP_AUDIO_CINEMA_SUPPORT = "persist.vendor.audio.cinema.support"
    const val PROP_DUAL_DPU_SUPPORT = "ro.vendor.display.hyperos.miDualDPU_support"
    const val PROP_IRIS_X7_SUPPORT = "ro.vendor.display.iris_x7.support"
    const val PROP_VIDEO_FRC_VENDOR = "ro.vendor.media.video.frc.support"
    const val PROP_VIDEO_FRC_DEBUG = "debug.config.media.video.frc.support"
    const val PROP_VIDEO_MIMEMC_DEBUG = "debug.config.media.video.mimemc.support"
    const val PROP_VIDEO_AIS_DEBUG = "debug.config.media.video.ais.support"
    const val PROP_VIDEO_VPP_VENDOR = "ro.vendor.media.video.vpp.support"
    const val PROP_VIDEO_AIE_DEBUG = "debug.config.media.video.aie.support"
    const val PROP_VIDEO_DVE_DEBUG = "debug.config.media.video.dve.support"
    const val PROP_VIDEO_DVS_SUPPORT = "debug.media.video.dolby_vision_dvs_support"
    const val PROP_VIDEO_DV_SUPPORTS_TYPO = "debug.config.media.video.dolby_vision_suports"
    const val PROP_AUDIO_FW_EFFECT = "ro.vendor.audio.fweffect"
    const val PROP_AUDIO_DOLBY_DAX = "ro.vendor.audio.dolby.dax.support"
    const val PROP_AUDIO_SURROUND = "ro.vendor.audio.surround.support"
    const val PROP_AUDIO_VOCAL = "ro.vendor.audio.vocal.support"
    const val PROP_AUDIO_SPK_STEREO = "ro.vendor.audio.spk.stereo"
    const val PROP_AUDIO_SURROUND_HEADPHONE_ONLY = "ro.vendor.audio.surround.headphone.only"

    // VideoBoxVpp capability IDs (SecurityCenter VideoServiceWrapper)
    const val VPP_CAP_AIE = 0
    const val VPP_CAP_FRC = 1
    const val VPP_CAP_AIS_SUPER_RES = 2
    const val VPP_CAP_CINEMA_3D_LUT = 3
    const val VPP_CAP_DOLBY_VISION = 5

    const val DEFAULT_BACKGROUND_OPACITY = 0.78f
    const val PORTRAIT_FILE = "sidebar_portrait.jpg"
    const val LANDSCAPE_FILE = "sidebar_landscape.jpg"
    const val PORTRAIT_VIDEO_FILE = "sidebar_portrait.mp4"
    const val LANDSCAPE_VIDEO_FILE = "sidebar_landscape.mp4"
    const val PORTRAIT_VIDEO_POSTER_FILE = "sidebar_portrait_video_poster.jpg"
    const val LANDSCAPE_VIDEO_POSTER_FILE = "sidebar_landscape_video_poster.jpg"
    const val VIDEO_PORTRAIT_FILE = "sidebar_vtb_portrait.jpg"
    const val VIDEO_LANDSCAPE_FILE = "sidebar_vtb_landscape.jpg"
    const val VIDEO_PORTRAIT_VIDEO_FILE = "sidebar_vtb_portrait.mp4"
    const val VIDEO_LANDSCAPE_VIDEO_FILE = "sidebar_vtb_landscape.mp4"
    const val VIDEO_PORTRAIT_VIDEO_POSTER_FILE = "sidebar_vtb_portrait_video_poster.jpg"
    const val VIDEO_LANDSCAPE_VIDEO_POSTER_FILE = "sidebar_vtb_landscape_video_poster.jpg"

    const val PORTRAIT_LOCAL = "crop_portrait.jpg"
    const val LANDSCAPE_LOCAL = "crop_landscape.jpg"
    const val PORTRAIT_VIDEO_LOCAL = "bg_portrait.mp4"
    const val LANDSCAPE_VIDEO_LOCAL = "bg_landscape.mp4"
    const val PORTRAIT_VIDEO_POSTER_LOCAL = "poster_portrait_video.jpg"
    const val LANDSCAPE_VIDEO_POSTER_LOCAL = "poster_landscape_video.jpg"
    const val VIDEO_PORTRAIT_LOCAL = "crop_vtb_portrait.jpg"
    const val VIDEO_LANDSCAPE_LOCAL = "crop_vtb_landscape.jpg"
    const val VIDEO_PORTRAIT_VIDEO_LOCAL = "bg_vtb_portrait.mp4"
    const val VIDEO_LANDSCAPE_VIDEO_LOCAL = "bg_vtb_landscape.mp4"
    const val VIDEO_PORTRAIT_VIDEO_POSTER_LOCAL = "poster_vtb_portrait_video.jpg"
    const val VIDEO_LANDSCAPE_VIDEO_POSTER_LOCAL = "poster_vtb_landscape_video.jpg"

    const val MAX_GALLERY_IMAGES = 20
    const val MAX_GALLERY_VIDEOS = 20
    const val MAX_VIDEO_BYTES = 50L * 1024L * 1024L

    fun galleryRemoteFile(
        isLandscape: Boolean,
        id: String,
        target: SidebarTarget = SidebarTarget.GAME
    ): String {
        val prefix = when (target) {
            SidebarTarget.GAME -> if (isLandscape) "sidebar_land_g_" else "sidebar_port_g_"
            SidebarTarget.VIDEO -> if (isLandscape) "sidebar_vtb_land_g_" else "sidebar_vtb_port_g_"
        }
        return "$prefix$id.jpg"
    }

    fun parseGalleryIds(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_GALLERY_IMAGES)
    }

    fun encodeGalleryIds(ids: List<String>): String {
        return ids.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_GALLERY_IMAGES)
            .joinToString(",")
    }
}

/**
 * Probes whether Game Turbo and Video Toolbox features are natively supported,
 * unlockable, or hardware-unsupported on this device by combining FeatureParser
 * (with device_features XML fallback), SystemProperties (with getprop fallback),
 * hardware device nodes, AIDL/Binder HAL services, VideoBoxVpp, AudioEffectCenter,
 * MiEffectUtils, and Android's Spatializer API.
 */
internal object DeviceFeatureProbe {
    private val xmlBoolRegex = Regex("""<bool\s+name="([^"]+)"\s*>\s*(true|false)\s*</bool>""")
    private val xmlStringRegex = Regex("""<string\s+name="([^"]+)"\s*>\s*([^<]*)\s*</string>""")
    private val xmlStringArrayRegex = Regex(
        """<string-array\s+name="([^"]+)"\s*>([\s\S]*?)</string-array>"""
    )
    private val xmlItemRegex = Regex("""<item>\s*([^<]*)\s*</item>""")
    private val getpropLineRegex = Regex("""^\[([^\]]+)\]:\s*\[(.*)\]$""")
    @Volatile
    private var cachedXmlFlags: Map<String, Boolean>? = null
    @Volatile
    private var cachedXmlStrings: Map<String, String>? = null
    @Volatile
    private var cachedXmlStringArrays: Map<String, List<String>>? = null
    @Volatile
    private var cachedGetpropMap: Map<String, String>? = null

    fun isNativelySupported(featureKey: String): Boolean {
        return featureBoolOrNull(featureKey) == true
    }

    fun probeAllStates(context: Context): Map<ExclusiveFeature, FeatureSupportState> {
        val result = LinkedHashMap<ExclusiveFeature, FeatureSupportState>(ExclusiveFeature.entries.size)
        for (feature in ExclusiveFeature.entries) {
            result[feature] = probeState(context, feature)
        }
        return result
    }

    fun probeState(context: Context, feature: ExclusiveFeature): FeatureSupportState {
        return when (feature) {
            ExclusiveFeature.GAME_GUNSIGHT -> {
                if (isNativelySupported(ThemePrefs.FEATURE_GAME_GUNSIGHT)) {
                    FeatureSupportState.NATIVE_SUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_MACRO_BLACKLIST -> {
                val macroSupported = isNativelySupported(ThemePrefs.FEATURE_GAME_MACRO) &&
                    isPackageInstalled(context, ThemePrefs.PKG_XIAOMI_MACRO)
                if (!macroSupported) {
                    FeatureSupportState.HARDWARE_UNSUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_AUDIO_WHITELIST -> {
                if (hasGameAudioEffectEngine() == false) {
                    FeatureSupportState.HARDWARE_UNSUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_GPU_TUNER -> {
                when {
                    isGpuTunerNativelyEnabled(context) -> FeatureSupportState.NATIVE_SUPPORTED
                    !isPackageInstalled(context, ThemePrefs.PKG_XIAOMI_JOYOSE) ->
                        FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_UPQ -> {
                if (!isPackageInstalled(context, ThemePrefs.PKG_XIAOMI_JOYOSE)) {
                    FeatureSupportState.HARDWARE_UNSUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_VRS -> {
                if (!isPackageInstalled(context, ThemePrefs.PKG_XIAOMI_JOYOSE)) {
                    FeatureSupportState.HARDWARE_UNSUPPORTED
                } else {
                    val adrenoModel = adrenoGpuModelNumber()
                    when {
                        // Qualcomm hardware VRS requires Adreno 660 (Snapdragon 888) or newer.
                        adrenoModel != null && adrenoModel < 660 ->
                            FeatureSupportState.HARDWARE_UNSUPPORTED
                        // On Snapdragon with GPUTUNER_SWITCH natively enabled, SecurityCenter
                        // already enables Support_VRS=true for all games by default.
                        !isMediaTekPlatform() && isGpuTunerNativelyEnabled(context) ->
                            FeatureSupportState.NATIVE_SUPPORTED
                        else -> FeatureSupportState.UNLOCKABLE
                    }
                }
            }
            ExclusiveFeature.GAME_GPU_FRC -> {
                if (hasIndependentDisplayChip()) {
                    return FeatureSupportState.SUPERSEDED_BY_DUAL_DPU
                }
                if (sysPropBool(ThemePrefs.PROP_GAME_GPP_FRC_SUPPORT)) {
                    return FeatureSupportState.NATIVE_SUPPORTED
                }
                if (!isPackageInstalled(context, ThemePrefs.PKG_XIAOMI_JOYOSE)) {
                    return FeatureSupportState.HARDWARE_UNSUPPORTED
                }
                val platform = sysProp("ro.board.platform")?.lowercase().orEmpty()
                val gfrcPlatform = platform in setOf("sun", "canoe", "art")
                val hasGppStack = runCatching {
                    File("/system_ext/etc/init/gppservice.rc").exists() &&
                        (File("/system_ext/lib64/libgppvppgfrcplussession.so").exists() ||
                            File("/system_ext/lib/libgppvppgfrcplussession.so").exists())
                }.getOrDefault(false)
                if (!gfrcPlatform || !hasGppStack) {
                    return FeatureSupportState.HARDWARE_UNSUPPORTED
                }
                val extProp = sysProp(ThemePrefs.PROP_GAME_GPP_CREATE_EXT)
                // Inside SecurityCenter (system_app), vendor.gpp.create_frc_extension is readable;
                // if explicitly absent/0 there, the Adreno driver did not create the GPP FRC extension.
                if (canQueryVendorBinderServices() && extProp != "1") {
                    FeatureSupportState.HARDWARE_UNSUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_NO_CLOUD_FPS_LIMIT -> {
                if (!isPackageInstalled(context, ThemePrefs.PKG_XIAOMI_JOYOSE)) {
                    FeatureSupportState.HARDWARE_UNSUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_GYRO_BOOST -> {
                val nativeSupported = sysPropBool(ThemePrefs.PROP_GAME_GYRO_BOOST)
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    !hasGyroscopeSensor(context) -> FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_HDR -> {
                val nativeSupported = isNativelySupported(ThemePrefs.FEATURE_GAME_DISPLAY_MODE) &&
                    (isNativelySupported(ThemePrefs.FEATURE_GAME_DISPLAY_HDR) ||
                        sysPropBool(ThemePrefs.PROP_GAME_HDR_MTK))
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    hasDisplayFeatureHardware() == false -> FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_WILD_BOOST -> {
                if (isWildBoostNativelySupported()) {
                    FeatureSupportState.NATIVE_SUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_HANGUP -> {
                val nativeSupported = !isNativelySupported(ThemePrefs.FEATURE_REMOVE_SCREEN_OFF_HOLD_ON) &&
                    !isInternationalBuild()
                if (nativeSupported) {
                    FeatureSupportState.NATIVE_SUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_WIFI_LOW_LATENCY -> {
                val nativeSupported = isNativelySupported(ThemePrefs.FEATURE_GAME_WIFI_LOW_LATENCY) &&
                    isNativelySupported(ThemePrefs.FEATURE_GAME_NETWORK_RPS)
                if (nativeSupported) {
                    FeatureSupportState.NATIVE_SUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_DISABLE_SECONDARY_SIM -> {
                val nativeSupported = isNativelySupported(ThemePrefs.FEATURE_GAME_DISABLE_NDDS_SIM) &&
                    !isInternationalBuild()
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    isDsdaSupported() -> FeatureSupportState.SUPERSEDED_BY_DSDA
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.GAME_ADD_SYSTEM_APPS -> FeatureSupportState.UNLOCKABLE
            ExclusiveFeature.VTB_HANGUP -> {
                val vtbSupported = featureBoolOrNull(ThemePrefs.FEATURE_VIDEO_TOOL_BOX) ?: true
                val nativeSupported = vtbSupported &&
                    !isNativelySupported(ThemePrefs.FEATURE_REMOVE_SCREEN_OFF_HOLD_ON) &&
                    !isInternationalBuild()
                if (nativeSupported) {
                    FeatureSupportState.NATIVE_SUPPORTED
                } else {
                    FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_DISPLAY_STYLE -> {
                val nativeSupported = isNativelySupported(ThemePrefs.FEATURE_VTB_DISPLAY_EFFECT) ||
                    sysPropBool(ThemePrefs.PROP_VIDEO_STYLE_SUPPORT) ||
                    sysPropBool(ThemePrefs.PROP_VIDEO_STYLE_BY_LAYER)
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    hasDisplayFeatureHardware() == false -> FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_FULL_DISPLAY_STYLE -> {
                val simplified = isNativelySupported(ThemePrefs.FEATURE_SIMPLIFIED_COLOR_MODE)
                val v2Native = (sysProp(ThemePrefs.PROP_VIDEO_BOX_VERSION)?.toIntOrNull() ?: 0) >= 2
                val styleNative = isNativelySupported(ThemePrefs.FEATURE_VTB_DISPLAY_EFFECT) ||
                    sysPropBool(ThemePrefs.PROP_VIDEO_STYLE_SUPPORT)
                when {
                    hasDisplayFeatureHardware() == false -> FeatureSupportState.HARDWARE_UNSUPPORTED
                    !simplified && v2Native && styleNative -> FeatureSupportState.NATIVE_SUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_THEATRE_MODE -> {
                val hasCinemaAudio = sysPropBool(ThemePrefs.PROP_AUDIO_CINEMA_SUPPORT) &&
                    isDolbyNativelySupported() &&
                    isSpatialNativelySupported(context)
                val hasCinemaVision = isNativelySupported(ThemePrefs.FEATURE_VTB_CINEMA_3D_LUT) ||
                    (sysPropBool(ThemePrefs.PROP_VIDEO_SERVER_SUPPORT) &&
                        ((videoBoxVppCapabilities()?.contains(ThemePrefs.VPP_CAP_CINEMA_3D_LUT) == true) ||
                            videoBoxVppWhitelistHasAny(ThemePrefs.VPP_CAP_CINEMA_3D_LUT)))
                when {
                    hasCinemaAudio && hasCinemaVision -> FeatureSupportState.NATIVE_SUPPORTED
                    hasDisplayFeatureHardware() == false -> FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_DUAL_CORE_VISUAL -> {
                val nativeSupported = sysPropBool(ThemePrefs.PROP_DUAL_DPU_SUPPORT)
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    !hasIndependentDisplayChip() -> FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_FRC -> {
                if (hasXiaomiDualDpuChip()) {
                    return FeatureSupportState.SUPERSEDED_BY_DUAL_DPU
                }
                val nativeSupported = if (sysPropBool(ThemePrefs.PROP_VIDEO_SERVER_SUPPORT)) {
                    val caps = videoBoxVppCapabilities()
                    if (caps != null) {
                        ThemePrefs.VPP_CAP_FRC in caps
                    } else {
                        sysPropBool(ThemePrefs.PROP_VIDEO_FRC_VENDOR) ||
                            sysPropBool(ThemePrefs.PROP_VIDEO_FRC_DEBUG) ||
                            sysPropBool(ThemePrefs.PROP_VIDEO_MIMEMC_DEBUG) ||
                            sysPropBool(ThemePrefs.PROP_IRIS_X7_SUPPORT)
                    }
                } else {
                    sysPropBool(ThemePrefs.PROP_VIDEO_FRC_VENDOR) ||
                        sysPropBool(ThemePrefs.PROP_VIDEO_FRC_DEBUG) ||
                        sysPropBool(ThemePrefs.PROP_VIDEO_MIMEMC_DEBUG) ||
                        sysPropBool(ThemePrefs.PROP_IRIS_X7_SUPPORT)
                }
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    hasVideoVppHardware() == false && !hasIndependentDisplayChip() ->
                        FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_SUPER_RES -> {
                val nativeSupported = if (sysPropBool(ThemePrefs.PROP_VIDEO_SERVER_SUPPORT)) {
                    val caps = videoBoxVppCapabilities()
                    if (caps != null) {
                        ThemePrefs.VPP_CAP_AIS_SUPER_RES in caps
                    } else {
                        sysPropBool(ThemePrefs.PROP_VIDEO_AIS_DEBUG)
                    }
                } else {
                    sysPropBool(ThemePrefs.PROP_VIDEO_AIS_DEBUG)
                }
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    hasVideoVppHardware() == false && !hasIndependentDisplayChip() ->
                        FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_VPP_AIE -> {
                val nativeSupported = if (sysPropBool(ThemePrefs.PROP_VIDEO_SERVER_SUPPORT)) {
                    val caps = videoBoxVppCapabilities()
                    if (caps != null) {
                        ThemePrefs.VPP_CAP_AIE in caps
                    } else {
                        sysPropBool(ThemePrefs.PROP_VIDEO_VPP_VENDOR) ||
                            sysPropBool(ThemePrefs.PROP_VIDEO_AIE_DEBUG)
                    }
                } else {
                    sysPropBool(ThemePrefs.PROP_VIDEO_VPP_VENDOR) ||
                        sysPropBool(ThemePrefs.PROP_VIDEO_AIE_DEBUG)
                }
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    hasVideoVppHardware() == false && !hasIndependentDisplayChip() ->
                        FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_DOLBY_VISION -> {
                val nativeSupported = sysPropBool(ThemePrefs.PROP_VIDEO_DVE_DEBUG)
                when {
                    nativeSupported -> FeatureSupportState.NATIVE_SUPPORTED
                    hasDolbyVisionHardware() == false -> FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_AUDIO_DOLBY -> {
                when {
                    isDolbyNativelySupported() -> FeatureSupportState.NATIVE_SUPPORTED
                    hasDolbyAtmosHardware() == false -> FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_AUDIO_IMMERSIVE -> {
                when {
                    isSpatialNativelySupported(context) -> FeatureSupportState.NATIVE_SUPPORTED
                    hasImmersiveAudioHardware(context) == false ->
                        FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING -> {
                when {
                    isHeadTrackingNativelySupported() -> FeatureSupportState.NATIVE_SUPPORTED
                    hasHeadTrackingHardware() == false ->
                        FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_AUDIO_HEAD_TRACKING_WHITELIST -> {
                when {
                    hasHeadTrackingHardware() == false ->
                        FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.VTB_AUDIO_SURROUND_VOCAL -> {
                when {
                    isSurroundOrVocalNativelySupported() -> FeatureSupportState.NATIVE_SUPPORTED
                    hasSurroundVocalHardware() == false ->
                        FeatureSupportState.HARDWARE_UNSUPPORTED
                    else -> FeatureSupportState.UNLOCKABLE
                }
            }
            ExclusiveFeature.OTHER_FREEFORM_BLACKLIST -> FeatureSupportState.UNLOCKABLE
        }
    }

    /**
     * Checks whether this device carries Xiaomi's DualDPU / Novatek independent
     * display chip (D1/D2), which provides Dual-Core Visual and supersedes the
     * standalone MEMC (动态画面补偿) toggle in Video Toolbox.
     */
    fun hasXiaomiDualDpuChip(): Boolean {
        if (sysPropBool(ThemePrefs.PROP_DUAL_DPU_SUPPORT)) return true
        val dualDpuFlag = featureStringOrNull(ThemePrefs.FEATURE_DUAL_DPU_STRING)
            ?.trim()
            .orEmpty()
        if (dualDpuFlag.isNotEmpty() &&
            !dualDpuFlag.equals("false", ignoreCase = true) &&
            !dualDpuFlag.equals("none", ignoreCase = true) &&
            dualDpuFlag != "0"
        ) {
            return true
        }
        if (runCatching { File("/dev/vis_display_spidev").exists() }.getOrDefault(false)) {
            return true
        }
        val dualDpuServices = listOf(
            "vendor.novatek.hardware.visdisplaysrv_v2.IVisdisplaysrv/default",
            "vendor.novatek.hardware.visdisplaysrv.IVisdisplaysrv/default",
            "vendor.xiaomi.hardware.display.dualdisplay.IDualDisplay/default"
        )
        return dualDpuServices.any { checkBinderService(it) == true }
    }

    /**
     * Checks whether this device physically carries any independent display
     * co-processor (Xiaomi D1/D2 DualDPU, Novatek NT visdisplay, or Pixelworks
     * Iris X5/X7) via properties, device_features XML, /dev nodes, and HAL
     * binder services.
     */
    fun hasIndependentDisplayChip(): Boolean {
        if (hasXiaomiDualDpuChip()) return true
        if (sysPropBool(ThemePrefs.PROP_IRIS_X7_SUPPORT)) return true
        val irisDevNodes = listOf(
            "/dev/iris",
            "/dev/iris_memc",
            "/dev/pxlw",
            "/dev/pxlw_iris"
        )
        if (irisDevNodes.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
            return true
        }
        return checkBinderService("vendor.pixelworks.hardware.display.IIris/default") == true
    }

    private fun hasVideoVppHardware(): Boolean? {
        if (sysPropBool(ThemePrefs.PROP_VIDEO_SERVER_SUPPORT) ||
            sysPropBool(ThemePrefs.PROP_VIDEO_VPP_VENDOR) ||
            sysPropBool(ThemePrefs.PROP_VIDEO_AIE_DEBUG) ||
            sysPropBool(ThemePrefs.PROP_VIDEO_FRC_VENDOR) ||
            sysPropBool(ThemePrefs.PROP_VIDEO_FRC_DEBUG) ||
            sysPropBool(ThemePrefs.PROP_VIDEO_MIMEMC_DEBUG) ||
            sysPropBool(ThemePrefs.PROP_VIDEO_AIS_DEBUG)
        ) {
            return true
        }
        if (sysProp("init.svc.videoservice-service")?.isNotEmpty() == true) return true
        val services = listOf(
            "vendor.qti.hardware.vpp.IVppService/default",
            "vendor.xiaomi.hardware.videoservice.IVideoService/default",
            "vendor.qti.hardware.display.aiqe.IDisplayAiqe/default"
        )
        if (services.any { checkBinderService(it) == true }) return true
        // Only assert "false" when ServiceManager is reliably readable (e.g. inside host process).
        return if (canQueryVendorBinderServices()) false else null
    }

    private fun hasDolbyVisionHardware(): Boolean? {
        if (sysPropBool(ThemePrefs.PROP_VIDEO_DVE_DEBUG) ||
            sysPropBool(ThemePrefs.PROP_VIDEO_DVS_SUPPORT) ||
            sysPropBool(ThemePrefs.PROP_VIDEO_DV_SUPPORTS_TYPO) ||
            isNativelySupported(ThemePrefs.FEATURE_DOLBY_VERSION_BRIGHTEN)
        ) {
            return true
        }
        if (checkBinderService("vendor.dolby.dvs.IDvs/default") == true) return true
        return if (canQueryVendorBinderServices()) false else null
    }

    private fun hasGyroscopeSensor(context: Context): Boolean {
        return runCatching {
            val sm = context.getSystemService(SensorManager::class.java)
            sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        }.getOrDefault(true)
    }

    private fun hasGameAudioEffectEngine(): Boolean? {
        val xmlFiles = listOf(
            "/odm/etc/audio_game_effect_items.xml",
            "/vendor/etc/audio_game_effect_items.xml",
            "/data/system/audio/audio_game_effect_items.xml"
        )
        if (xmlFiles.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
            return true
        }
        if (sysPropBool(ThemePrefs.PROP_GAME_AUDIO_FPSOP_SWITCH) ||
            sysPropBool(ThemePrefs.PROP_GAME_AUDIO_FPSOP_SPEAKER) ||
            sysPropBool(ThemePrefs.PROP_GAME_AUDIO_EFFECT)
        ) {
            return true
        }
        return if (canQueryVendorBinderServices()) false else null
    }

    private fun isWildBoostNativelySupported(): Boolean {
        val regionWhitelist = featureStringArrayOrNull(ThemePrefs.FEATURE_WILD_BOOST_REGION_WHITELIST)
        if (!regionWhitelist.isNullOrEmpty()) {
            val region = sysProp("ro.miui.customized.region")
                ?.takeIf { it.isNotEmpty() }
                ?: sysProp("ro.miui.build.region").orEmpty()
            return region.isNotEmpty() && regionWhitelist.any { it.equals(region, ignoreCase = true) }
        }
        return isNativelySupported(ThemePrefs.FEATURE_GAME_WILD_BOOST)
    }

    /**
     * Checks whether this device supports Dual-SIM Dual-Active (DSDA / 双卡双通)
     * via Xiaomi's `TelephonyManagerEx.isDsdaSupported()` and modem properties
     * (`ril.multisim.voice_capability >= 3` or DSDA hardware MBN / config).
     */
    fun isDsdaSupported(): Boolean {
        val tmExSupported = runCatching {
            val cls = Class.forName("miui.telephony.TelephonyManagerEx")
            val inst = cls.getMethod("getDefault").invoke(null)
            cls.getMethod("isDsdaSupported").invoke(inst) as? Boolean
        }.getOrNull()
        if (tmExSupported == true) return true
        val voiceCap = sysProp("ril.multisim.voice_capability")?.trim()?.toIntOrNull() ?: 0
        if (voiceCap >= 3) return true
        val mbnHw = sysProp("persist.radio.mbn_hw_sub0").orEmpty()
        if (mbnHw.contains("DSDA", ignoreCase = true)) return true
        val multiSimCfg = sysProp("persist.radio.multisim.config").orEmpty()
        if (multiSimCfg.equals("dsda", ignoreCase = true)) return true
        return false
    }

    private fun featureStringArrayOrNull(featureKey: String): List<String>? {
        val reflected = runCatching {
            val cls = Class.forName("miui.util.FeatureParser")
            val method = cls.getMethod("getStringArray", String::class.java)
            @Suppress("UNCHECKED_CAST")
            (method.invoke(null, featureKey) as? Array<String>)?.toList()
        }.getOrNull()
        if (reflected != null) return reflected
        return loadDeviceFeaturesXmlStringArrays()[featureKey]
    }

    private fun hasDisplayFeatureHardware(): Boolean? {
        if (runCatching { File("/dev/mi_display/disp_feature").exists() }.getOrDefault(false)) {
            return true
        }
        if (checkBinderService("displayfeature") == true ||
            checkBinderService("vendor.xiaomi.hardware.displayfeature_aidl.IDisplayFeature/default") == true
        ) {
            return true
        }
        return if (canQueryVendorBinderServices()) false else null
    }

    private fun hasDolbyAtmosHardware(): Boolean? {
        if (sysPropBool(ThemePrefs.PROP_AUDIO_DOLBY_DAX) ||
            sysProp("persist.audio.dolby.profile") != null ||
            checkBinderService("vendor.dolby.dms.IDms/default") == true
        ) {
            return true
        }
        val dolbyFiles = listOf(
            "/vendor/etc/dolby/dax-default.xml",
            "/odm/etc/dolby/dax-default.xml",
            "/vendor/etc/dolby"
        )
        if (dolbyFiles.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
            return true
        }
        return if (canQueryVendorBinderServices()) false else null
    }

    private fun hasImmersiveAudioHardware(context: Context): Boolean? {
        if (isSpatialNativelySupported(context)) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) return true
        if (runCatching { Class.forName("android.media.audiofx.AudioEffectCenter") }.isSuccess) {
            return true
        }
        return false
    }

    private fun hasHeadTrackingHardware(): Boolean? {
        if (isHeadTrackingNativelySupported()) return true
        if (runCatching { Class.forName("android.media.audiofx.MiEffectUtils") }.isSuccess) {
            return true
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }

    private fun hasSurroundVocalHardware(): Boolean? {
        if (sysPropBool(ThemePrefs.PROP_AUDIO_FW_EFFECT) ||
            sysPropBool(ThemePrefs.PROP_AUDIO_SURROUND) ||
            sysPropBool(ThemePrefs.PROP_AUDIO_VOCAL)
        ) {
            return true
        }
        if (runCatching { Class.forName("android.media.audiofx.AudioEffectCenter") }.isSuccess ||
            runCatching { Class.forName("android.media.audiofx.MiEffectUtils") }.isSuccess
        ) {
            return true
        }
        return if (canQueryVendorBinderServices()) false else null
    }

    private fun canQueryVendorBinderServices(): Boolean {
        // In com.miui.securitycenter (system_app), checkService("displayfeature") works reliably;
        // in unprivileged third-party apps, vendor binder lookups may be hidden by SELinux.
        return checkBinderService("displayfeature") == true &&
            (checkBinderService("vendor.xiaomi.hardware.displayfeature_aidl.IDisplayFeature/default") == true ||
                checkBinderService("vendor.xiaomi.hardware.videoservice.IVideoService/default") == true ||
                checkBinderService("vendor.qti.hardware.display.config.IDisplayConfig/default") == true)
    }

    private fun checkBinderService(name: String): Boolean? {
        return runCatching {
            val sm = Class.forName("android.os.ServiceManager")
            val check = sm.getMethod("checkService", String::class.java)
            check.invoke(null, name) != null
        }.getOrNull()
    }

    private fun featureBoolOrNull(featureKey: String): Boolean? {
        val reflected = runCatching {
            val cls = Class.forName("miui.util.FeatureParser")
            val method = cls.getMethod(
                "getBoolean",
                String::class.java,
                Boolean::class.javaPrimitiveType
            )
            method.invoke(null, featureKey, false) as? Boolean
        }.getOrNull()
        if (reflected != null) return reflected
        val xml = loadDeviceFeaturesXml()
        return if (xml.isEmpty()) null else (xml[featureKey] == true)
    }

    private fun featureStringOrNull(featureKey: String): String? {
        val reflected = runCatching {
            val cls = Class.forName("miui.util.FeatureParser")
            val method = cls.getMethod("getString", String::class.java)
            (method.invoke(null, featureKey) as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        if (reflected != null) return reflected
        return loadDeviceFeaturesXmlStrings()[featureKey]?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun sysProp(key: String): String? {
        val reflected = runCatching {
            val method = Class.forName("android.os.SystemProperties")
                .getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String)?.trim()
        }.getOrNull()
        if (reflected != null) {
            return reflected.takeIf { it.isNotEmpty() }
        }
        return loadAllGetprops()[key]?.takeIf { it.isNotEmpty() }
    }

    private fun sysPropBool(key: String): Boolean {
        val v = sysProp(key) ?: return false
        return v.equals("true", ignoreCase = true) || v == "1"
    }

    private fun loadAllGetprops(): Map<String, String> {
        cachedGetpropMap?.let { return it }
        synchronized(this) {
            cachedGetpropMap?.let { return it }
            val result = HashMap<String, String>()
            runCatching {
                val process = ProcessBuilder("getprop").redirectErrorStream(true).start()
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val m = getpropLineRegex.matchEntire(line.trim())
                        if (m != null) {
                            result[m.groupValues[1]] = m.groupValues[2]
                        }
                    }
                }
                process.waitFor()
            }
            cachedGetpropMap = result
            return result
        }
    }

    private fun isInternationalBuild(): Boolean {
        val reflected = runCatching {
            Class.forName("miui.os.Build").getField("IS_INTERNATIONAL_BUILD").getBoolean(null)
        }.getOrNull()
        if (reflected != null) return reflected
        val region = sysProp("ro.miui.build.region")
        if (!region.isNullOrEmpty()) {
            return !region.equals("cn", ignoreCase = true)
        }
        val modDevice = sysProp("ro.product.mod_device").orEmpty().lowercase()
        return modDevice.endsWith("_global") ||
            modDevice.endsWith("_eea_global") ||
            modDevice.endsWith("_in_global") ||
            modDevice.endsWith("_ru_global") ||
            modDevice.endsWith("_id_global") ||
            modDevice.endsWith("_tr_global") ||
            modDevice.endsWith("_tw_global") ||
            modDevice.endsWith("_jp_global")
    }

    private fun videoBoxVppCapabilities(): IntArray? {
        return runCatching {
            val cls = Class.forName("android.media.VideoBoxVpp")
            val instance = cls.getMethod("getInstance").invoke(null) ?: return null
            cls.getMethod("getVppCapability").invoke(instance) as? IntArray
        }.getOrNull()
    }

    private fun videoBoxVppWhitelistHasAny(capId: Int): Boolean {
        return runCatching {
            val cls = Class.forName("android.media.VideoBoxVpp")
            val instance = cls.getMethod("getInstance").invoke(null) ?: return false
            val method = cls.getMethod("getWhitelistByClient", String::class.java)
            val probePackages = listOf(
                "com.qiyi.video",
                "com.tencent.qqlive",
                "tv.danmaku.bili",
                "com.youku.phone",
                "com.google.android.youtube"
            )
            probePackages.any { pkg ->
                val list = method.invoke(instance, pkg) as? IntArray
                list != null && capId in list
            }
        }.getOrDefault(false)
    }

    private fun audioEffectCenterSupported(effect: String): Boolean? {
        return runCatching {
            val cls = Class.forName("android.media.audiofx.AudioEffectCenter")
            val instance = cls.getMethod("getInstance").invoke(null) ?: return null
            cls.getMethod("isEffectSupported", String::class.java)
                .invoke(instance, effect) as? Boolean
        }.getOrNull()
    }

    private fun miEffectUtilsBool(methodName: String): Boolean? {
        return runCatching {
            val cls = Class.forName("android.media.audiofx.MiEffectUtils")
            cls.getMethod(methodName).invoke(null) as? Boolean
        }.getOrNull()
    }

    private fun isDolbyNativelySupported(): Boolean {
        if (sysPropBool(ThemePrefs.PROP_AUDIO_FW_EFFECT)) {
            audioEffectCenterSupported("dolby")?.let { return it }
        }
        return sysPropBool(ThemePrefs.PROP_AUDIO_DOLBY_DAX)
    }

    private fun isSpatialNativelySupported(context: Context): Boolean {
        if (sysPropBool(ThemePrefs.PROP_AUDIO_FW_EFFECT)) {
            audioEffectCenterSupported("spatial")?.let { return it }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            val level = runCatching {
                val am = context.getSystemService(AudioManager::class.java)
                am?.spatializer?.immersiveAudioLevel ?: 0
            }.getOrDefault(0)
            if (level != 0) return true
        }
        return miEffectUtilsBool("isSupportSpatialAudio") == true
    }

    private fun isHeadTrackingNativelySupported(): Boolean {
        return miEffectUtilsBool("isSupportSpatialAudio") == true
    }

    private fun isSurroundOrVocalNativelySupported(): Boolean {
        if (sysPropBool(ThemePrefs.PROP_AUDIO_FW_EFFECT)) {
            val effects = listOf("surround_level", "surround", "vocal")
            var resolvedAny = false
            for (effect in effects) {
                val supported = audioEffectCenterSupported(effect)
                if (supported != null) {
                    resolvedAny = true
                    if (supported) return true
                }
            }
            if (resolvedAny) return false
        }
        return sysPropBool(ThemePrefs.PROP_AUDIO_SURROUND) ||
            sysPropBool(ThemePrefs.PROP_AUDIO_VOCAL) ||
            miEffectUtilsBool("isSupport3dSurround") == true
    }

    private fun loadDeviceFeaturesXmlStrings(): Map<String, String> {
        cachedXmlStrings?.let { return it }
        loadDeviceFeaturesXml()
        return cachedXmlStrings ?: emptyMap()
    }

    private fun loadDeviceFeaturesXmlStringArrays(): Map<String, List<String>> {
        cachedXmlStringArrays?.let { return it }
        loadDeviceFeaturesXml()
        return cachedXmlStringArrays ?: emptyMap()
    }

    private fun loadDeviceFeaturesXml(): Map<String, Boolean> {
        cachedXmlFlags?.let { return it }
        synchronized(this) {
            cachedXmlFlags?.let { return it }
            val result = HashMap<String, Boolean>()
            val strings = HashMap<String, String>()
            val stringArrays = HashMap<String, List<String>>()
            val device = Build.DEVICE.orEmpty().trim()
            val candidateDirs = listOf(
                "/product/etc/device_features",
                "/vendor/etc/device_features",
                "/odm/etc/device_features",
                "/system_ext/etc/device_features",
                "/system/etc/device_features"
            )
            val files = ArrayList<File>()
            if (device.isNotEmpty()) {
                for (dir in candidateDirs) {
                    val exact = File(dir, "$device.xml")
                    if (runCatching { exact.isFile && exact.canRead() }.getOrDefault(false)) {
                        files.add(exact)
                    }
                }
            }
            if (files.isEmpty()) {
                for (dir in candidateDirs) {
                    val found = runCatching {
                        File(dir).listFiles()?.firstOrNull {
                            it.isFile && it.name.endsWith(".xml") && it.canRead()
                        }
                    }.getOrNull()
                    if (found != null) {
                        files.add(found)
                        break
                    }
                }
            }
            for (file in files) {
                val text = runCatching { file.readText() }.getOrNull() ?: continue
                xmlBoolRegex.findAll(text).forEach { m ->
                    result[m.groupValues[1]] = m.groupValues[2].equals("true", ignoreCase = true)
                }
                xmlStringRegex.findAll(text).forEach { m ->
                    val v = m.groupValues[2].trim()
                    if (v.isNotEmpty()) {
                        strings[m.groupValues[1]] = v
                    }
                }
                xmlStringArrayRegex.findAll(text).forEach { m ->
                    val items = xmlItemRegex.findAll(m.groupValues[2])
                        .map { it.groupValues[1].trim() }
                        .filter { it.isNotEmpty() }
                        .toList()
                    if (items.isNotEmpty()) {
                        stringArrays[m.groupValues[1]] = items
                    }
                }
            }
            cachedXmlFlags = result
            cachedXmlStrings = strings
            cachedXmlStringArrays = stringArrays
            return result
        }
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    private fun adrenoGpuModelNumber(): Int? {
        val model = runCatching {
            File("/sys/class/kgsl/kgsl-3d0/gpu_model").takeIf { it.canRead() }?.readText()?.trim()
        }.getOrNull() ?: return null
        val match = Regex("""Adreno\s*(\d{3})""", RegexOption.IGNORE_CASE).find(model) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    private fun isMediaTekPlatform(): Boolean {
        val vendor = featureStringOrNull("vendor")?.lowercase().orEmpty()
        if (vendor == "mediatek" || vendor == "mtk") return true
        val socMfg = sysProp("ro.soc.manufacturer")?.lowercase().orEmpty()
        if (socMfg == "mediatek" || socMfg == "mtk") return true
        val hw = sysProp("ro.hardware")?.lowercase().orEmpty()
        if (hw.startsWith("mt")) return true
        return !sysProp("ro.mediatek.platform").isNullOrBlank()
    }

    private fun isGpuTunerNativelyEnabled(context: Context): Boolean {
        val raw = runCatching {
            android.provider.Settings.Global.getString(context.contentResolver, "GPUTUNER_SWITCH")
        }.getOrNull()
        return raw.equals("true", ignoreCase = true)
    }
}
