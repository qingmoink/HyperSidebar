package com.qingmoink.hypersidebar.ui

import com.qingmoink.hypersidebar.ThemePrefs
import kotlin.math.roundToInt

internal data class CropSize(val width: Int, val height: Int) {
    val aspectRatio: Float
        get() = width.toFloat() / height.toFloat()
}

/**
 * Crop the selected image to the real sidebar aspect ratio. The long side is
 * capped at 1920 px; the short side follows the actual width/height ratio.
 */
internal fun cropSizeFor(aspectRatio: Float): CropSize {
    val aspect = aspectRatio.coerceIn(0.2f, 5f)
    return if (aspect >= 1f) {
        CropSize(1920, (1920f / aspect).roundToInt().coerceAtLeast(1))
    } else {
        CropSize((1920f * aspect).roundToInt().coerceAtLeast(1), 1920)
    }
}

internal enum class BackgroundKind(
    val labelZh: String,
    val labelEn: String,
    val fallbackAspectRatio: Float,
    val localName: String,
    val remoteName: String,
    val localVideoName: String,
    val remoteVideoName: String,
    val setKey: String,
    val typeKey: String,
    val videoCropKey: String
) {
    PORTRAIT(
        labelZh = "竖屏",
        labelEn = "Portrait",
        fallbackAspectRatio = 290f / 467f,
        localName = ThemePrefs.PORTRAIT_LOCAL,
        remoteName = ThemePrefs.PORTRAIT_FILE,
        localVideoName = ThemePrefs.PORTRAIT_VIDEO_LOCAL,
        remoteVideoName = ThemePrefs.PORTRAIT_VIDEO_FILE,
        setKey = ThemePrefs.KEY_PORTRAIT_SET,
        typeKey = ThemePrefs.KEY_PORTRAIT_TYPE,
        videoCropKey = ThemePrefs.KEY_PORTRAIT_VIDEO_CROP
    ),
    LANDSCAPE(
        labelZh = "横屏",
        labelEn = "Landscape",
        fallbackAspectRatio = 290f / 333f,
        localName = ThemePrefs.LANDSCAPE_LOCAL,
        remoteName = ThemePrefs.LANDSCAPE_FILE,
        localVideoName = ThemePrefs.LANDSCAPE_VIDEO_LOCAL,
        remoteVideoName = ThemePrefs.LANDSCAPE_VIDEO_FILE,
        setKey = ThemePrefs.KEY_LANDSCAPE_SET,
        typeKey = ThemePrefs.KEY_LANDSCAPE_TYPE,
        videoCropKey = ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP
    );

    fun label(english: Boolean): String = if (english) labelEn else labelZh
}
