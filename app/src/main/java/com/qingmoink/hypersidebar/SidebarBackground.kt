package com.qingmoink.hypersidebar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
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
import android.widget.ImageView
import android.widget.RelativeLayout
import java.util.WeakHashMap

/**
 * Renders the user's custom image or looping muted video behind the sidebar
 * content. Both image and video are attached as child index 0 inside the
 * full-panel container (above host MIUI hardware backdrop blur / blend tint,
 * and behind the panel's title bar and content views) so lowering opacity lets
 * the stock frosted translucency show through cleanly without washing out the
 * custom background.
 *
 * Video backgrounds use a hardware-accelerated TextureView + MediaPlayer that
 * only runs while the sidebar is attached/open and immediately releases its
 * decoder on detach so gameplay incurs zero background overhead.
 */
internal object SidebarBackground {
    private const val DEFAULT_CORNER_RADIUS_DP = 24f
    private const val VIDEO_POS_PREFS = "hgt_sidebar_video_pos"
    private const val LAST_FRAME_MAX_SIDE = 720
    private val BG_VIEW_TAG = Any()
    private val savedPositions = HashMap<String, Pair<String, Int>>()
    private val savedLastFrames = HashMap<String, Pair<String, Bitmap>>()

    fun isCustomBackgroundView(view: View): Boolean = view.tag === BG_VIEW_TAG

    private data class State(
        val original: Drawable?,
        var image: CroppedBitmapDrawable? = null,
        var imageView: ImageView? = null,
        var opacity: Float = ThemePrefs.DEFAULT_BACKGROUND_OPACITY,
        var videoKey: String? = null,
        var videoSession: VideoSession? = null
    )

    private class VideoSession(
        val root: ViewGroup,
        val container: ViewGroup,
        val textureView: TextureView,
        var pendingPfd: ParcelFileDescriptor?,
        var cropRect: VideoCropRect,
        val videoKey: String,
        val positionSlotKey: String,
        var resumePlayback: Boolean,
        val initialSeekMs: Int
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
                if (resumePlayback && started) {
                    val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                    val dur = runCatching { mp.duration }.getOrDefault(0)
                    if (pos > 0) {
                        val normalized = if (dur > 0 && pos >= dur - 250) 0 else pos
                        saveVideoPosition(root.context, positionSlotKey, videoKey, normalized)
                        if (normalized > 0 && firstFrameShown && textureView.isAvailable) {
                            val vw = textureView.width
                            val vh = textureView.height
                            if (vw > 0 && vh > 0) {
                                val scale = minOf(1f, LAST_FRAME_MAX_SIDE.toFloat() / maxOf(vw, vh))
                                val bw = (vw * scale).toInt().coerceAtLeast(1)
                                val bh = (vh * scale).toInt().coerceAtLeast(1)
                                val frame = runCatching { textureView.getBitmap(bw, bh) }.getOrNull()
                                if (frame != null) {
                                    saveLastFrame(root.context, positionSlotKey, videoKey, frame)
                                }
                            }
                        } else if (normalized == 0) {
                            clearLastFrame(root.context, positionSlotKey)
                        }
                    }
                }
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

    fun apply(root: ViewGroup, bitmap: Bitmap, opacity: Float, cornerRadiusPx: Float = 0f) {
        val clamped = opacity.coerceIn(0f, 1f)
        val state = states[root] ?: State(root.background).also { states[root] = it }
        state.videoSession?.release()
        state.videoSession = null
        state.videoKey = null
        state.opacity = clamped

        if (showImageView(root, state, bitmap, clamped, cornerRadiusPx)) {
            return
        }

        // Fallback when neither root nor its parent supports overlay children.
        removeImageView(state)
        val image = CroppedBitmapDrawable(bitmap, clamped, cornerRadiusPx)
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
        cropRect: VideoCropRect = VideoCropRect.DEFAULT,
        cornerRadiusPx: Float = 0f,
        positionSlotKey: String = videoKey,
        resumePlayback: Boolean = false
    ) {
        val clamped = opacity.coerceIn(0f, 1f)
        val state = states[root] ?: State(root.background).also { states[root] = it }
        state.opacity = clamped

        // If the exact same video is already active on this attached sidebar,
        // just update opacity/crop smoothly without restarting playback.
        val existing = state.videoSession
        if (existing != null && !existing.released && state.videoKey == videoKey) {
            runCatching { videoPfd?.close() }
            existing.resumePlayback = resumePlayback
            if (!resumePlayback) {
                clearVideoPosition(root.context, positionSlotKey)
            }
            if (existing.cropRect != cropRect) {
                existing.cropRect = cropRect
                existing.updateCenterCrop(existing.textureView.width, existing.textureView.height)
            }
            if (existing.firstFrameShown) {
                existing.textureView.alpha = clamped
            }
            state.imageView?.alpha = clamped
            state.image?.alpha = (clamped * 255f).toInt()
            return
        }

        // Tear down any prior video session.
        state.videoSession?.release()
        state.videoSession = null
        state.videoKey = null

        val initialSeekMs = if (resumePlayback) {
            loadVideoPosition(root.context, positionSlotKey, videoKey)
        } else {
            clearVideoPosition(root.context, positionSlotKey)
            0
        }
        val effectivePoster = if (resumePlayback && initialSeekMs > 0) {
            loadLastFrame(root.context, positionSlotKey, videoKey) ?: posterBitmap
        } else {
            posterBitmap
        }

        // Show last-played frame (when resuming) or first-frame poster immediately on
        // frame 0 to avoid any black flash or jump back to frame 0 before seek completes.
        if (effectivePoster != null) {
            if (!showImageView(root, state, effectivePoster, clamped, cornerRadiusPx)) {
                removeImageView(state)
                val posterDrawable = CroppedBitmapDrawable(effectivePoster, clamped, cornerRadiusPx)
                val background = state.original?.let { LayerDrawable(arrayOf(it, posterDrawable)) }
                    ?: posterDrawable
                root.background = background
                state.image = posterDrawable
            }
        } else {
            removeImageView(state)
            root.background = state.original
            state.image = null
        }

        if (videoPfd == null || !root.isAttachedToWindow) {
            runCatching { videoPfd?.close() }
            return
        }

        val hostInfo = resolveBackgroundContainer(root)
        if (hostInfo == null) {
            Log.w(
                ThemeEntry.TAG,
                "unsupported root container ${root.javaClass.simpleName} for video background; using poster fallback"
            )
            runCatching { videoPfd.close() }
            return
        }
        val (container, baseIndex, layoutParams) = hostInfo
        val posterIdx = state.imageView?.takeIf { it.parent === container }
            ?.let { container.indexOfChild(it) } ?: -1
        val insertIndex = if (posterIdx >= 0) posterIdx + 1 else baseIndex

        val cornerRadius = resolveCornerRadiusPx(root, cornerRadiusPx)
        val textureView = TextureView(root.context).apply {
            tag = BG_VIEW_TAG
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
            cropRect = cropRect,
            videoKey = videoKey,
            positionSlotKey = positionSlotKey,
            resumePlayback = resumePlayback,
            initialSeekMs = initialSeekMs
        )
        state.videoSession = session
        state.videoKey = videoKey

        fun revealFirstFrame() {
            if (session.released || session.firstFrameShown) return
            session.firstFrameShown = true
            session.textureView.alpha = state.opacity
            // Drop the static poster once the video frame is visible so semi-transparent
            // videos blend cleanly over the stock translucent blur without ghosting.
            if (state.videoSession === session) {
                removeImageView(state)
                if (state.image != null) {
                    root.background = state.original
                    state.image = null
                }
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
                    val dur = runCatching { player.duration }.getOrDefault(0)
                    val targetSeek = session.initialSeekMs
                    if (targetSeek > 0 && (dur <= 0 || targetSeek < dur - 250)) {
                        fun beginAfterSeek() {
                            if (session.released || session.started) return
                            session.started = true
                            runCatching { player.start() }
                        }
                        player.setOnSeekCompleteListener {
                            player.setOnSeekCompleteListener(null)
                            beginAfterSeek()
                        }
                        val sought = runCatching {
                            player.seekTo(targetSeek.toLong(), MediaPlayer.SEEK_CLOSEST)
                            true
                        }.getOrElse {
                            runCatching {
                                player.seekTo(targetSeek)
                                true
                            }.getOrDefault(false)
                        }
                        if (sought) {
                            textureView.postDelayed({ beginAfterSeek() }, 300L)
                        } else {
                            player.setOnSeekCompleteListener(null)
                            beginAfterSeek()
                        }
                    } else {
                        session.started = true
                        runCatching { player.start() }
                    }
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

    fun isVideoActive(root: ViewGroup): Boolean {
        val session = states[root]?.videoSession ?: return false
        return !session.released
    }

    /**
     * Returns the currently active custom background child view (TextureView
     * for video or ImageView for static/gallery image), if mounted.
     */
    fun activeBackgroundView(root: ViewGroup): View? {
        val state = states[root] ?: return null
        val session = state.videoSession
        if (session != null && !session.released) {
            return session.textureView
        }
        return state.imageView
    }

    /**
     * Captures a tiny 24x24 software frame from the active video TextureView
     * for dynamic color extraction. Returns null if not yet rendering or detached.
     */
    fun sampleVideoBitmap(root: ViewGroup): Bitmap? {
        if (!root.isAttachedToWindow) return null
        val session = states[root]?.videoSession ?: return null
        if (session.released || !session.firstFrameShown) return null
        val tv = session.textureView
        if (!tv.isAvailable || tv.width <= 0 || tv.height <= 0) return null
        return runCatching { tv.getBitmap(24, 24) }.getOrNull()
    }

    fun updateOpacity(
        root: ViewGroup,
        opacity: Float,
        cropRect: VideoCropRect? = null,
        resumePlayback: Boolean? = null
    ) {
        val state = states[root] ?: return
        val clamped = opacity.coerceIn(0f, 1f)
        state.opacity = clamped
        state.imageView?.alpha = clamped
        state.image?.alpha = (clamped * 255f).toInt()
        val session = state.videoSession
        if (session != null && !session.released) {
            if (resumePlayback != null) {
                session.resumePlayback = resumePlayback
                if (!resumePlayback) {
                    clearVideoPosition(root.context, session.positionSlotKey)
                }
            }
            if (cropRect != null && session.cropRect != cropRect) {
                session.cropRect = cropRect
                session.updateCenterCrop(session.textureView.width, session.textureView.height)
            }
            if (session.firstFrameShown) {
                session.textureView.alpha = clamped
            }
        }
    }

    private fun saveVideoPosition(
        context: android.content.Context,
        slotKey: String,
        videoKey: String,
        positionMs: Int
    ) {
        val safePos = positionMs.coerceAtLeast(0)
        savedPositions[slotKey] = videoKey to safePos
        runCatching {
            context.applicationContext
                .getSharedPreferences(VIDEO_POS_PREFS, android.content.Context.MODE_PRIVATE)
                .edit()
                .putString(slotKey, "$videoKey|$safePos")
                .apply()
        }
    }

    private fun loadVideoPosition(
        context: android.content.Context,
        slotKey: String,
        videoKey: String
    ): Int {
        savedPositions[slotKey]?.let { (key, pos) ->
            return if (key == videoKey) pos.coerceAtLeast(0) else 0
        }
        val raw = runCatching {
            context.applicationContext
                .getSharedPreferences(VIDEO_POS_PREFS, android.content.Context.MODE_PRIVATE)
                .getString(slotKey, null)
        }.getOrNull() ?: return 0
        val sep = raw.lastIndexOf('|')
        if (sep <= 0) return 0
        val storedKey = raw.substring(0, sep)
        if (storedKey != videoKey) return 0
        val pos = raw.substring(sep + 1).toIntOrNull()?.coerceAtLeast(0) ?: 0
        savedPositions[slotKey] = videoKey to pos
        return pos
    }

    private fun clearVideoPosition(context: android.content.Context, slotKey: String) {
        savedPositions.remove(slotKey)
        clearLastFrame(context, slotKey)
        runCatching {
            context.applicationContext
                .getSharedPreferences(VIDEO_POS_PREFS, android.content.Context.MODE_PRIVATE)
                .edit()
                .remove(slotKey)
                .apply()
        }
    }

    fun peekResumeFrame(
        context: android.content.Context,
        slotKey: String,
        videoKey: String
    ): Bitmap? = loadLastFrame(context, slotKey, videoKey)

    private fun lastFrameFile(context: android.content.Context, slotKey: String): java.io.File =
        java.io.File(context.applicationContext.cacheDir, "hgt_last_frame_$slotKey.jpg")

    private fun saveLastFrame(
        context: android.content.Context,
        slotKey: String,
        videoKey: String,
        bitmap: Bitmap
    ) {
        savedLastFrames[slotKey] = videoKey to bitmap
        val appCtx = context.applicationContext
        Thread {
            runCatching {
                val outFile = lastFrameFile(appCtx, slotKey)
                java.io.FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                }
                appCtx.getSharedPreferences(VIDEO_POS_PREFS, android.content.Context.MODE_PRIVATE)
                    .edit()
                    .putString("frame_key_$slotKey", videoKey)
                    .apply()
            }
        }.start()
    }

    private fun loadLastFrame(
        context: android.content.Context,
        slotKey: String,
        videoKey: String
    ): Bitmap? {
        savedLastFrames[slotKey]?.let { (key, bmp) ->
            if (key == videoKey && !bmp.isRecycled) return bmp
            savedLastFrames.remove(slotKey)
        }
        val appCtx = context.applicationContext
        val storedKey = runCatching {
            appCtx.getSharedPreferences(VIDEO_POS_PREFS, android.content.Context.MODE_PRIVATE)
                .getString("frame_key_$slotKey", null)
        }.getOrNull()
        if (storedKey != videoKey) return null
        val file = lastFrameFile(appCtx, slotKey)
        if (!file.exists()) return null
        val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            ?: return null
        savedLastFrames[slotKey] = videoKey to decoded
        return decoded
    }

    private fun clearLastFrame(context: android.content.Context, slotKey: String) {
        savedLastFrames.remove(slotKey)
        val appCtx = context.applicationContext
        runCatching { lastFrameFile(appCtx, slotKey).delete() }
        runCatching {
            appCtx.getSharedPreferences(VIDEO_POS_PREFS, android.content.Context.MODE_PRIVATE)
                .edit()
                .remove("frame_key_$slotKey")
                .apply()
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
     * Temporarily hides or restores any custom image/video background view
     * while capturing the clean transparent UI preview for the companion app.
     */
    fun setBackgroundVisibleForCapture(root: ViewGroup, visible: Boolean) {
        val state = states[root] ?: return
        val vis = if (visible) View.VISIBLE else View.INVISIBLE
        state.imageView?.visibility = vis
        val session = state.videoSession
        if (session != null && !session.released) {
            session.textureView.visibility = vis
        }
    }

    /**
     * Returns the full-panel ViewGroup that hosts the sidebar UI + custom
     * background (e.g. game_toolbox_main_container for Game Toolbox, or the
     * videobox root FrameLayout for Video Toolbox).
     */
    fun captureTarget(root: ViewGroup): ViewGroup =
        resolveBackgroundContainer(root)?.first ?: root

    fun clear(root: ViewGroup) {
        val state = states.remove(root) ?: return
        state.videoSession?.release()
        state.videoSession = null
        state.videoKey = null
        removeImageView(state)
        root.background = state.original
        state.image = null
    }

    fun hasTrackedBackground(root: ViewGroup): Boolean = states.containsKey(root)

    fun originalBackground(root: ViewGroup): Drawable? = states[root]?.original

    private fun resolveCornerRadiusPx(root: ViewGroup, requestedPx: Float): Float =
        if (requestedPx > 0f) requestedPx else DEFAULT_CORNER_RADIUS_DP * root.resources.displayMetrics.density

    private fun removeImageView(state: State) {
        val iv = state.imageView ?: return
        state.imageView = null
        iv.alpha = 0f
        val parent = iv.parent as? ViewGroup
        if (parent == null) {
            iv.visibility = View.GONE
            iv.setImageDrawable(null)
            return
        }
        // Defer visibility/removeView to the next message so callers invoked inside
        // dispatchGetDisplayList (such as TextureView.onSurfaceTextureUpdated)
        // never mutate ViewGroup.mChildren or trigger layout mid-traversal.
        parent.post {
            if (state.imageView !== iv) {
                iv.visibility = View.GONE
                iv.setImageDrawable(null)
                if (iv.parent === parent) {
                    parent.removeView(iv)
                }
            }
        }
    }

    private fun showImageView(
        root: ViewGroup,
        state: State,
        bitmap: Bitmap,
        opacity: Float,
        cornerRadiusPx: Float
    ): Boolean {
        val hostInfo = resolveBackgroundContainer(root) ?: return false
        val (container, insertIndex, layoutParams) = hostInfo
        val radiusPx = resolveCornerRadiusPx(root, cornerRadiusPx)

        val existing = state.imageView
        val imageView = if (existing != null && existing.parent === container) {
            existing
        } else {
            removeImageView(state)
            val created = ImageView(root.context).apply {
                tag = BG_VIEW_TAG
                scaleType = ImageView.ScaleType.CENTER_CROP
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        val r = radiusPx.coerceAtMost(minOf(view.width, view.height) / 2f)
                        outline.setRoundRect(0, 0, view.width, view.height, r)
                    }
                }
            }
            try {
                container.addView(created, insertIndex, layoutParams)
            } catch (t: Throwable) {
                Log.w(ThemeEntry.TAG, "failed to attach sidebar image background view", t)
                return false
            }
            state.imageView = created
            created
        }

        imageView.setImageBitmap(bitmap)
        imageView.alpha = opacity
        imageView.visibility = View.VISIBLE
        if (state.image != null) {
            root.background = state.original
            state.image = null
        }
        return true
    }

    private fun resolveBackgroundContainer(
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
        // Game Toolbox layout (res/CxC.xml) places game_toolbox_main_container (parent)
        // alongside sibling FrameLayouts (game_toolbox_second_container, etc.) inside an
        // outer ConstraintLayout. When the user opens "更多工具" or any secondary page,
        // game_toolbox_main_container is hidden and game_toolbox_second_container is shown.
        // Mounting the background at index 0 of that outer container keeps both image and
        // video seamlessly visible across main tabs AND all secondary tool pages.
        val grandParent = parent.parent as? ViewGroup
        if (parent is FrameLayout && grandParent != null && hasSecondaryToolboxContainer(grandParent, parent)) {
            return Triple(
                grandParent,
                0,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        return when (parent) {
            is FrameLayout -> Triple(
                parent,
                0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            is RelativeLayout -> Triple(
                parent,
                0,
                RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            else -> null
        }
    }

    private fun hasSecondaryToolboxContainer(grandParent: ViewGroup, mainContainer: ViewGroup): Boolean {
        if (grandParent.childCount < 2) return false
        for (i in 0 until grandParent.childCount) {
            val child = grandParent.getChildAt(i)
            if (child === mainContainer || child !is FrameLayout) continue
            val entryName = runCatching {
                if (child.id != View.NO_ID) child.resources.getResourceEntryName(child.id) else ""
            }.getOrDefault("")
            if (entryName.contains("second_container") || entryName.contains("game_toolbox")) {
                return true
            }
        }
        return false
    }

    private class CroppedBitmapDrawable(
        private val bitmap: Bitmap,
        opacity: Float,
        private val cornerRadiusPx: Float = 0f
    ) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            alpha = (opacity.coerceIn(0f, 1f) * 255f).toInt()
        }
        private val destination = RectF()
        private val clipRect = RectF()
        private val clipPath = Path()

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
            if (cornerRadiusPx > 0f) {
                val save = canvas.save()
                clipRect.set(bounds)
                val r = cornerRadiusPx.coerceAtMost(minOf(clipRect.width(), clipRect.height()) / 2f)
                clipPath.reset()
                clipPath.addRoundRect(clipRect, r, r, Path.Direction.CW)
                canvas.clipPath(clipPath)
                canvas.drawBitmap(bitmap, null, destination, paint)
                canvas.restoreToCount(save)
            } else {
                canvas.drawBitmap(bitmap, null, destination, paint)
            }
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
