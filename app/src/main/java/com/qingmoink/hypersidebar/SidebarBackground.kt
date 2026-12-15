package com.qingmoink.hypersidebar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.ViewGroup
import java.util.WeakHashMap

/**
 * Puts the user's background image behind the sidebar content. The host's
 * original background is preserved underneath so lowering the image opacity
 * lets the stock blur/translucency show through.
 */
internal object SidebarBackground {
    private data class State(
        val original: Drawable?,
        var image: Drawable?
    )

    private val states = WeakHashMap<ViewGroup, State>()

    fun apply(root: ViewGroup, bitmap: Bitmap, opacity: Float) {
        val state = states[root] ?: State(root.background, null).also { states[root] = it }
        val image = CroppedBitmapDrawable(bitmap, opacity)
        val background = state.original?.let { LayerDrawable(arrayOf(it, image)) } ?: image
        root.background = background
        state.image = image
    }

    fun clear(root: ViewGroup) {
        val state = states.remove(root) ?: return
        root.background = state.original
        state.image = null
    }

    fun hasTrackedBackground(root: ViewGroup): Boolean = states.containsKey(root)

    fun originalBackground(root: ViewGroup): Drawable? = states[root]?.original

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
