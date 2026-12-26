package com.qingmoink.hypersidebar.ui

import com.qingmoink.hypersidebar.SidebarTarget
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
    val target: SidebarTarget,
    val isLandscapeSlot: Boolean,
    val labelZh: String,
    val labelEn: String,
    val fallbackAspectRatio: Float,
    val localName: String,
    val remoteName: String,
    val localVideoName: String,
    val remoteVideoName: String,
    val localVideoPosterName: String,
    val remoteVideoPosterName: String,
    val galleryDirName: String,
    val videoGalleryDirName: String,
    val previewFileKind: String,
    val setKey: String,
    val typeKey: String,
    val videoCropKey: String,
    val opacityKey: String,
    val galleryKey: String,
    val activeImageKey: String,
    val slideshowEnabledKey: String,
    val slideshowOrderKey: String,
    val videoEnabledKey: String,
    val videoSetKey: String,
    val useDefaultKey: String
) {
    PORTRAIT(
        target = SidebarTarget.GAME,
        isLandscapeSlot = false,
        labelZh = "竖屏",
        labelEn = "Portrait",
        fallbackAspectRatio = 290f / 467f,
        localName = ThemePrefs.PORTRAIT_LOCAL,
        remoteName = ThemePrefs.PORTRAIT_FILE,
        localVideoName = ThemePrefs.PORTRAIT_VIDEO_LOCAL,
        remoteVideoName = ThemePrefs.PORTRAIT_VIDEO_FILE,
        localVideoPosterName = ThemePrefs.PORTRAIT_VIDEO_POSTER_LOCAL,
        remoteVideoPosterName = ThemePrefs.PORTRAIT_VIDEO_POSTER_FILE,
        galleryDirName = "gallery_portrait",
        videoGalleryDirName = "video_gallery_portrait",
        previewFileKind = "portrait",
        setKey = ThemePrefs.KEY_PORTRAIT_SET,
        typeKey = ThemePrefs.KEY_PORTRAIT_TYPE,
        videoCropKey = ThemePrefs.KEY_PORTRAIT_VIDEO_CROP,
        opacityKey = ThemePrefs.KEY_PORTRAIT_OPACITY,
        galleryKey = ThemePrefs.KEY_PORTRAIT_GALLERY,
        activeImageKey = ThemePrefs.KEY_PORTRAIT_ACTIVE_IMAGE,
        slideshowEnabledKey = ThemePrefs.KEY_PORTRAIT_SLIDESHOW_ENABLED,
        slideshowOrderKey = ThemePrefs.KEY_PORTRAIT_SLIDESHOW_ORDER,
        videoEnabledKey = ThemePrefs.KEY_PORTRAIT_VIDEO_ENABLED,
        videoSetKey = ThemePrefs.KEY_PORTRAIT_VIDEO_SET,
        useDefaultKey = ThemePrefs.KEY_PORTRAIT_USE_DEFAULT
    ),
    LANDSCAPE(
        target = SidebarTarget.GAME,
        isLandscapeSlot = true,
        labelZh = "横屏",
        labelEn = "Landscape",
        fallbackAspectRatio = 290f / 333f,
        localName = ThemePrefs.LANDSCAPE_LOCAL,
        remoteName = ThemePrefs.LANDSCAPE_FILE,
        localVideoName = ThemePrefs.LANDSCAPE_VIDEO_LOCAL,
        remoteVideoName = ThemePrefs.LANDSCAPE_VIDEO_FILE,
        localVideoPosterName = ThemePrefs.LANDSCAPE_VIDEO_POSTER_LOCAL,
        remoteVideoPosterName = ThemePrefs.LANDSCAPE_VIDEO_POSTER_FILE,
        galleryDirName = "gallery_landscape",
        videoGalleryDirName = "video_gallery_landscape",
        previewFileKind = "landscape",
        setKey = ThemePrefs.KEY_LANDSCAPE_SET,
        typeKey = ThemePrefs.KEY_LANDSCAPE_TYPE,
        videoCropKey = ThemePrefs.KEY_LANDSCAPE_VIDEO_CROP,
        opacityKey = ThemePrefs.KEY_LANDSCAPE_OPACITY,
        galleryKey = ThemePrefs.KEY_LANDSCAPE_GALLERY,
        activeImageKey = ThemePrefs.KEY_LANDSCAPE_ACTIVE_IMAGE,
        slideshowEnabledKey = ThemePrefs.KEY_LANDSCAPE_SLIDESHOW_ENABLED,
        slideshowOrderKey = ThemePrefs.KEY_LANDSCAPE_SLIDESHOW_ORDER,
        videoEnabledKey = ThemePrefs.KEY_LANDSCAPE_VIDEO_ENABLED,
        videoSetKey = ThemePrefs.KEY_LANDSCAPE_VIDEO_SET,
        useDefaultKey = ThemePrefs.KEY_LANDSCAPE_USE_DEFAULT
    ),
    VIDEO_PORTRAIT(
        target = SidebarTarget.VIDEO,
        isLandscapeSlot = false,
        labelZh = "竖屏",
        labelEn = "Portrait",
        fallbackAspectRatio = 210f / 420f,
        localName = ThemePrefs.VIDEO_PORTRAIT_LOCAL,
        remoteName = ThemePrefs.VIDEO_PORTRAIT_FILE,
        localVideoName = ThemePrefs.VIDEO_PORTRAIT_VIDEO_LOCAL,
        remoteVideoName = ThemePrefs.VIDEO_PORTRAIT_VIDEO_FILE,
        localVideoPosterName = ThemePrefs.VIDEO_PORTRAIT_VIDEO_POSTER_LOCAL,
        remoteVideoPosterName = ThemePrefs.VIDEO_PORTRAIT_VIDEO_POSTER_FILE,
        galleryDirName = "gallery_vtb_portrait",
        videoGalleryDirName = "video_gallery_vtb_portrait",
        previewFileKind = "video_portrait",
        setKey = ThemePrefs.KEY_VIDEO_PORTRAIT_SET,
        typeKey = ThemePrefs.KEY_VIDEO_PORTRAIT_TYPE,
        videoCropKey = ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_CROP,
        opacityKey = ThemePrefs.KEY_VIDEO_PORTRAIT_OPACITY,
        galleryKey = ThemePrefs.KEY_VIDEO_PORTRAIT_GALLERY,
        activeImageKey = ThemePrefs.KEY_VIDEO_PORTRAIT_ACTIVE_IMAGE,
        slideshowEnabledKey = ThemePrefs.KEY_VIDEO_PORTRAIT_SLIDESHOW_ENABLED,
        slideshowOrderKey = ThemePrefs.KEY_VIDEO_PORTRAIT_SLIDESHOW_ORDER,
        videoEnabledKey = ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_ENABLED,
        videoSetKey = ThemePrefs.KEY_VIDEO_PORTRAIT_VIDEO_SET,
        useDefaultKey = ThemePrefs.KEY_VIDEO_PORTRAIT_USE_DEFAULT
    ),
    VIDEO_LANDSCAPE(
        target = SidebarTarget.VIDEO,
        isLandscapeSlot = true,
        labelZh = "横屏",
        labelEn = "Landscape",
        fallbackAspectRatio = 240f / 320f,
        localName = ThemePrefs.VIDEO_LANDSCAPE_LOCAL,
        remoteName = ThemePrefs.VIDEO_LANDSCAPE_FILE,
        localVideoName = ThemePrefs.VIDEO_LANDSCAPE_VIDEO_LOCAL,
        remoteVideoName = ThemePrefs.VIDEO_LANDSCAPE_VIDEO_FILE,
        localVideoPosterName = ThemePrefs.VIDEO_LANDSCAPE_VIDEO_POSTER_LOCAL,
        remoteVideoPosterName = ThemePrefs.VIDEO_LANDSCAPE_VIDEO_POSTER_FILE,
        galleryDirName = "gallery_vtb_landscape",
        videoGalleryDirName = "video_gallery_vtb_landscape",
        previewFileKind = "video_landscape",
        setKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_SET,
        typeKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_TYPE,
        videoCropKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_CROP,
        opacityKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_OPACITY,
        galleryKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_GALLERY,
        activeImageKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_ACTIVE_IMAGE,
        slideshowEnabledKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_SLIDESHOW_ENABLED,
        slideshowOrderKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_SLIDESHOW_ORDER,
        videoEnabledKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_ENABLED,
        videoSetKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_VIDEO_SET,
        useDefaultKey = ThemePrefs.KEY_VIDEO_LANDSCAPE_USE_DEFAULT
    );

    fun isLandscape(): Boolean = isLandscapeSlot
    fun mirrorInOtherTarget(): BackgroundKind = of(target.other(), isLandscapeSlot)
    fun remoteGalleryFile(id: String): String = ThemePrefs.galleryRemoteFile(isLandscapeSlot, id, target)
    fun label(english: Boolean): String = if (english) labelEn else labelZh

    companion object {
        fun of(target: SidebarTarget, landscape: Boolean): BackgroundKind = when (target) {
            SidebarTarget.GAME -> if (landscape) LANDSCAPE else PORTRAIT
            SidebarTarget.VIDEO -> if (landscape) VIDEO_LANDSCAPE else VIDEO_PORTRAIT
        }
    }
}
