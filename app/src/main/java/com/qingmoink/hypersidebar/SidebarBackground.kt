package com.qingmoink.hypersidebar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.RelativeLayout
import java.util.WeakHashMap

/**
 * Renders the user's custom image or looping muted video behind the sidebar
 * content. The host's original background is preserved underneath so lowering
 * opacity lets the stock blur/translucency show through.
 *
 * Video backgrounds use a hardware-accelerated TextureView + MediaPlayer that
 * only runs while the sidebar is attached/open and immediately releases its
 * decoder on detach so gameplay incurs zero background overhead.
 */
internal object SidebarBackground {
    private data class State(
        val original: Drawable?,
        var image: CroppedBitmapDrawable? = null,
        var opacity: Float = ThemePrefs.DEFAULT_BACKGROUND_OPACITY,
        var videoKey: String? = null,
        var videoSession: VideoSession? = null
    )

    private class VideoSession(
        val root: ViewGroup,
        val container: ViewGroup,
        val textureView: TextureView,
        var pendingPfd: ParcelFileDescriptor?,
        var cropRect: VideoCropRect
    ) {
        var mediaPlayer: MediaPlayer? = null
        var surface: Surface? = null
        var videoWidth: Int = 0
        var videoHeight: Int = 0
        var started: Boolean = false
        var firstFrameShown: Boolean = false
        var released: Boolean = false

        fun updateCenterCrop(viewWidth: Int, viewHeight: Int) {
            if (released || viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) {
                return
            }
            textureView.setTransform(
                cropRect.buildTextureMatrix(viewWidth, viewHeight, videoWidth, videoHeight)
            )
        }

        fun release(removeFromParentNow: Boolean = true) {
            if (released) return
            released = true
            runCatching { pendingPfd?.close() }
            pendingPfd = null
            mediaPlayer?.let { mp ->
                runCatching {
                    if (mp.isPlaying) mp.stop()
                }
                runCatching { mp.reset() }
                runCatching { mp.release() }
            }
            mediaPlayer = null
            runCatching { surface?.release() }
            surface = null
            textureView.surfaceTextureListener = null
            if (removeFromParentNow) {
                (textureView.parent as? ViewGroup)?.removeView(textureView)
            } else {
                // Never call removeView synchronously inside dispatchDetachedFromWindow or
                // onSurfaceTextureDestroyed; doing so triggers TextureView.releaseSurfaceTexture()
                // a second time and crashes with NPE. Defer removal until after detach finishes.
                textureView.visibility = View.GONE
                val parent = textureView.parent as? ViewGroup
                parent?.post {
                    if (textureView.parent === parent) {
                        parent.removeView(textureView)
                    }
                }
            }
        }
    }

    private val states = WeakHashMap<ViewGroup, State>()

    fun apply(root: ViewGroup, bitmap: Bitmap, opacity: Float) {
        val clamped = opacity.coerceIn(0f, 1f)
        val state = states[root] ?: State(root.background).also { states[root] = it }
        state.videoSession?.release()
        state.videoSession = null
        state.videoKey = null
        state.opacity = clamped

        val image = CroppedBitmapDrawable(bitmap, clamped)
        val background = state.original?.let { LayerDrawable(arrayOf(it, image)) } ?: image
        root.background = background
        state.image = image
    }

    fun applyVideo(
        root: ViewGroup,
        posterBitmap: Bitmap?,
        videoPfd: ParcelFileDescriptor?,
        opacity: Float,
        videoKey: String,
        cropRect: VideoCropRect = VideoCropRect.DEFAULT
    ) {
        val clamped = opacity.coerceIn(0f, 1f)
        val state = states[root] ?: State(root.background).also { states[root] = it }
        state.opacity = clamped

        // If the exact same video is already active on this attached sidebar,
        // just update opacity/crop smoothly without restarting playback.
        val existing = state.videoSession
        if (existing != null && !existing.released && state.videoKey == videoKey) {
            runCatching { videoPfd?.close() }
            if (existing.cropRect != cropRect) {
                existing.cropRect = cropRect
                existing.updateCenterCrop(existing.textureView.width, existing.textureView.height)
            }
            if (existing.firstFrameShown) {
                existing.textureView.alpha = clamped
            }
            state.image?.alpha = (clamped * 255f).toInt()
            return
        }

        // Tear down any prior video session.
        state.videoSession?.release()
        state.videoSession = null
        state.videoKey = null

        // Show first-frame poster immediately on frame 0 to avoid any black flash.
        if (posterBitmap != null) {
            val posterDrawable = CroppedBitmapDrawable(posterBitmap, clamped)
            val background = state.original?.let { LayerDrawable(arrayOf(it, posterDrawable)) }
                ?: posterDrawable
            root.background = background
            state.image = posterDrawable
        } else {
            root.background = state.original
            state.image = null
        }

        if (videoPfd == null || !root.isAttachedToWindow) {
            runCatching { videoPfd?.close() }
            return
        }

        val hostInfo = resolveVideoContainer(root)
        if (hostInfo == null) {
            Log.w(
                ThemeEntry.TAG,
                "unsupported root container ${root.javaClass.simpleName} for video background; using poster fallback"
            )
            runCatching { videoPfd.close() }
            return
        }
        val (container, insertIndex, layoutParams) = hostInfo

        val density = root.resources.displayMetrics.density
        val cornerRadius = 22f * density
        val textureView = TextureView(root.context).apply {
            isOpaque = false
            alpha = 0f
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val r = cornerRadius.coerceAtMost(minOf(view.width, view.height) / 2f)
                    outline.setRoundRect(0, 0, view.width, view.height, r)
                }
            }
        }

        val session = VideoSession(
            root = root,
            container = container,
            textureView = textureView,
            pendingPfd = videoPfd,
            cropRect = cropRect
        )
        state.videoSession = session
        state.videoKey = videoKey

        fun revealFirstFrame() {
            if (session.released || session.firstFrameShown) return
            session.firstFrameShown = true
            session.textureView.alpha = state.opacity
            // Drop the static poster once the video frame is visible so semi-transparent
            // videos blend cleanly over the stock translucent blur without ghosting.
            if (state.videoSession === session && state.image != null) {
                root.background = state.original
                state.image = null
            }
        }

        fun startPlayback(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
            if (session.released) return
            val pfd = session.pendingPfd ?: return
            session.pendingPfd = null
            val surface = Surface(surfaceTexture)
            session.surface = surface
            val mp = MediaPlayer()
            session.mediaPlayer = mp
            try {
                mp.setSurface(surface)
                mp.setDataSource(pfd.fileDescriptor)
                runCatching { pfd.close() }
                mp.isLooping = true
                mp.setVolume(0f, 0f)
                mp.setOnVideoSizeChangedListener { _, vw, vh ->
                    session.videoWidth = vw
                    session.videoHeight = vh
                    val curW = textureView.width.takeIf { it > 0 } ?: width
                    val curH = textureView.height.takeIf { it > 0 } ?: height
                    session.updateCenterCrop(curW, curH)
                }
                mp.setOnInfoListener { _, what, _ ->
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        revealFirstFrame()
                    }
                    false
                }
                mp.setOnPreparedListener { player ->
                    if (session.released) {
                        runCatching { player.release() }
                        return@setOnPreparedListener
                    }
                    session.videoWidth = player.videoWidth
                    session.videoHeight = player.videoHeight
                    val curW = textureView.width.takeIf { it > 0 } ?: width
                    val curH = textureView.height.takeIf { it > 0 } ?: height
                    session.updateCenterCrop(curW, curH)
                    session.started = true
                    runCatching { player.start() }
                }
                mp.setOnErrorListener { _, what, extra ->
                    ModuleLogger.xposed(
                        LogEntryLevel.ERROR,
                        "Background",
                        "Sidebar video playback error: what=$what extra=$extra",
                        context = root.context
                    )
                    if (state.videoSession === session) {
                        session.release()
                        state.videoSession = null
                        state.videoKey = null
                    }
                    true
                }
                mp.prepareAsync()
            } catch (t: Throwable) {
                ModuleLogger.xposed(
                    LogEntryLevel.ERROR,
                    "Background",
                    "Sidebar video setup failed",
                    t,
                    root.context
                )
                runCatching { pfd.close() }
                if (state.videoSession === session) {
                    session.release()
                    state.videoSession = null
                    state.videoKey = null
                }
            }
        }

        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                surface: SurfaceTexture,
                width: Int,
                height: Int
            ) {
                startPlayback(surface, width, height)
            }

            override fun onSurfaceTextureSizeChanged(
                surface: SurfaceTexture,
                width: Int,
                height: Int
            ) {
                session.updateCenterCrop(width, height)
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                if (state.videoSession === session) {
                    session.release(removeFromParentNow = false)
                    state.videoSession = null
                    state.videoKey = null
                } else {
                    session.release(removeFromParentNow = false)
                }
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
                if (session.started && !session.firstFrameShown) {
                    revealFirstFrame()
                }
            }
        }

        try {
            container.addView(textureView, insertIndex, layoutParams)
            if (textureView.isAvailable && textureView.surfaceTexture != null) {
                startPlayback(textureView.surfaceTexture!!, textureView.width, textureView.height)
            }
        } catch (t: Throwable) {
            Log.w(ThemeEntry.TAG, "failed to attach sidebar video TextureView", t)
            session.release()
            state.videoSession = null
            state.videoKey = null
        }
    }

    fun isPlayingVideoKey(root: ViewGroup, videoKey: String): Boolean {
        val state = states[root] ?: return false
        val session = state.videoSession ?: return false
        return !session.released && state.videoKey == videoKey
    }

    fun updateOpacity(root: ViewGroup, opacity: Float, cropRect: VideoCropRect? = null) {
        val state = states[root] ?: return
        val clamped = opacity.coerceIn(0f, 1f)
        state.opacity = clamped
        state.image?.alpha = (clamped * 255f).toInt()
        val session = state.videoSession
        if (session != null && !session.released) {
            if (cropRect != null && session.cropRect != cropRect) {
                session.cropRect = cropRect
                session.updateCenterCrop(session.textureView.width, session.textureView.height)
            }
            if (session.firstFrameShown) {
                session.textureView.alpha = clamped
            }
        }
    }

    /**
     * Immediately stops and releases the active video decoder for [root]
     * (called when the sidebar detaches so gameplay has zero background overhead).
     */
    fun releaseVideo(root: ViewGroup) {
        val state = states[root] ?: return
        state.videoSession?.release(removeFromParentNow = false)
        state.videoSession = null
        state.videoKey = null
    }

    /**
     * Temporarily hides or restores the video TextureView while capturing the
     * clean transparent UI preview for the companion app.
     */
    fun setVideoVisibleForCapture(root: ViewGroup, visible: Boolean) {
        val session = states[root]?.videoSession ?: return
        if (session.released) return
        session.textureView.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun clear(root: ViewGroup) {
        val state = states.remove(root) ?: return
        state.videoSession?.release()
        state.videoSession = null
        state.videoKey = null
        root.background = state.original
        state.image = null
    }

    fun hasTrackedBackground(root: ViewGroup): Boolean = states.containsKey(root)

    fun originalBackground(root: ViewGroup): Drawable? = states[root]?.original

    private fun resolveVideoContainer(
        root: ViewGroup
    ): Triple<ViewGroup, Int, ViewGroup.LayoutParams>? {
        if (root is FrameLayout) {
            return Triple(
                root,
                0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        if (root is RelativeLayout) {
            return Triple(
                root,
                0,
                RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        val parent = root.parent as? ViewGroup ?: return null
        val rootIndex = parent.indexOfChild(root).coerceAtLeast(0)
        return when (parent) {
            is FrameLayout -> Triple(
                parent,
                rootIndex,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            is RelativeLayout -> Triple(
                parent,
                rootIndex,
                RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            else -> null
        }
    }

    private class CroppedBitmapDrawable(
        private val bitmap: Bitmap,
        opacity: Float
    ) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            alpha = (opacity.coerceIn(0f, 1f) * 255f).toInt()
        }
        private val destination = RectF()

        override fun draw(canvas: Canvas) {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
            val bounds = bounds
            if (bounds.width() <= 0 || bounds.height() <= 0) return
            val scale = maxOf(
                bounds.width().toFloat() / bitmap.width,
                bounds.height().toFloat() / bitmap.height
            )
            val width = bitmap.width * scale
            val height = bitmap.height * scale
            val left = bounds.left + (bounds.width() - width) / 2f
            val top = bounds.top + (bounds.height() - height) / 2f
            destination.set(left, top, left + width, top + height)
            canvas.drawBitmap(bitmap, null, destination, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
