package com.cheshire.wallpaperswitcher.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.cheshire.wallpaperswitcher.data.NotchSettings
import com.cheshire.wallpaperswitcher.util.NotchPathUtil

/**
 * Helper class to handle wallpaper dimension calculations and matrix transformations.
 * It manages the scaling and positioning of the wallpaper bitmap to support horizontal scrolling.
 *
 * Not thread-safe: call it from the main thread only. Heavy work (decoding, [scaleToHeight]) can run
 * elsewhere and be handed over with [setBitmaps].
 */
class ScrollingWallpaperRenderer {
    private val paint = Paint().apply { isFilterBitmap = true }
    private val notchPaint = Paint().apply { style = Paint.Style.FILL }

    // Original bitmap.
    private var wallpaperBitmap: Bitmap? = null

    // Bitmap scaled to viewport.
    private var cachedBitmap: Bitmap? = null

    private val drawMatrix = Matrix()

    private var finalScale = 1f
    private var finalScaledWidth = 1f
    private var maxScroll = 0f
    private var ty = 0f
    private var viewWidth = 0f
    private var viewHeight = 0f

    /** The surface height the cached bitmap is scaled to, or 0 before the surface is known. */
    val viewportHeight: Float get() = viewHeight
    private var isFlipped = false

    private var notchSettings = NotchSettings()
    private val notchPath = Path()
    private val cornerRect = RectF()

    /**
     * Updates the dimensions of the viewable area (the surface) and triggers a recalculation.
     *
     * @param width The width of the viewport.
     * @param height The height of the viewport.
     */
    fun updateViewport(
        width: Float,
        height: Float,
    ) {
        viewWidth = width
        viewHeight = height
        recalculate()
        prepareCachedBitmap()
    }

    /**
     * Replaces the wallpaper, taking ownership of both bitmaps and recycling the old ones.
     *
     * @param original The decoded image.
     * @param scaled [original] already passed through [scaleToHeight] for [scaledForHeight], or null.
     *   If the surface height has changed since, it's rescaled here.
     */
    fun setBitmaps(
        original: Bitmap,
        scaled: Bitmap?,
        scaledForHeight: Float,
        flipped: Boolean,
    ) {
        recycle()
        wallpaperBitmap = original
        isFlipped = flipped
        recalculate()
        if (scaled != null && scaledForHeight == viewHeight) {
            cachedBitmap = scaled
        } else {
            if (scaled !== original) scaled?.recycle()
            prepareCachedBitmap()
        }
    }

    fun updateNotchSettings(settings: NotchSettings) {
        this.notchSettings = settings
    }

    /**
     * Draws the wallpaper onto the provided canvas, applying the correct horizontal scroll offset.
     *
     * @param canvas The canvas to draw on.
     * @param xOffset The horizontal scroll offset (0.0 to 1.0).
     */
    fun draw(
        canvas: Canvas,
        xOffset: Float,
    ) {
        val bitmap = cachedBitmap
        if (bitmap == null) {
            canvas.drawColor(Color.BLACK)
            return
        }
        val matrix = getTransformationMatrix(bitmap, xOffset)
        canvas.drawColor(Color.BLACK)
        if (matrix != null) {
            canvas.drawBitmap(bitmap, matrix, paint)
        }

        // Apply notch only if enabled
        if (notchSettings.enabled) {
            drawNotch(canvas, xOffset)
        }
    }

    private fun drawNotch(
        canvas: Canvas,
        xOffset: Float,
    ) {
        notchPaint.color = notchSettings.color
        val notchHeight = notchSettings.height.toFloat()
        val cornerRadius = notchSettings.cornerRadius.toFloat()

        // Calculate current image horizontal position on screen
        val tx =
            if (maxScroll > 0) {
                -xOffset * maxScroll
            } else {
                (viewWidth - finalScaledWidth) / 2f
            }

        // Draw notch as a rectangle matching the image width at the top
        // It stays fixed at the top of the screen but its horizontal bounds match the image
        val left = tx.coerceAtLeast(0f)
        val right = (tx + finalScaledWidth).coerceAtMost(viewWidth)

        if (right > left) {
            NotchPathUtil.updateNotchPath(
                path = notchPath,
                left = left,
                right = right,
                notchHeight = notchHeight,
                cornerRadius = cornerRadius,
                rect = cornerRect,
            )
            canvas.drawPath(notchPath, notchPaint)
        }
    }

    /**
     * Recycles the current wallpaper bitmap and clears the reference.
     */
    fun recycle() {
        maybeRecycleCachedBitmap()
        wallpaperBitmap?.recycle()
        wallpaperBitmap = null
    }

    private fun maybeRecycleCachedBitmap() {
        if (cachedBitmap !== wallpaperBitmap) {
            cachedBitmap?.recycle()
        }
        cachedBitmap = null
    }

    /**
     * Recalculates scaling factors and scroll limits based on the current bitmap and viewport.
     */
    private fun recalculate() {
        val b = wallpaperBitmap ?: return
        if (viewWidth <= 0 || viewHeight <= 0) return

        val bitmapWidth = b.width.toFloat()
        val bitmapHeight = b.height.toFloat()

        // Scale the bitmap to fit the height of the viewport.
        finalScale = viewHeight / bitmapHeight

        finalScaledWidth = bitmapWidth * finalScale
        // Calculate the maximum amount the wallpaper can be scrolled horizontally.
        maxScroll = (finalScaledWidth - viewWidth).coerceAtLeast(0f)
        // Center the bitmap vertically if it doesn't perfectly match the height.
        ty = (viewHeight - bitmapHeight * finalScale) / 2f
    }

    private fun prepareCachedBitmap() {
        maybeRecycleCachedBitmap()
        val original = wallpaperBitmap ?: return
        if (viewHeight <= 0) return
        cachedBitmap = scaleToHeight(original, viewHeight, isFlipped)
    }

    /**
     * Generates the transformation matrix for drawing the wallpaper based on the current horizontal offset.
     *
     * @param bitmap The wallpaper bitmap to be drawn.
     * @param xOffset A value between 0.0 and 1.0 representing the horizontal scroll position.
     * @return A [Matrix] containing the scale and translation, or null if the bitmap is null.
     */
    private fun getTransformationMatrix(
        bitmap: Bitmap?,
        xOffset: Float,
    ): Matrix? {
        val b = bitmap ?: return null

        // Calculate the horizontal translation.
        // If the scaled bitmap is wider than the view, use the xOffset to determine the shift.
        // Otherwise, center it horizontally.
        val tx =
            if (maxScroll > 0) {
                -xOffset * maxScroll
            } else {
                (viewWidth - b.width) / 2f
            }

        drawMatrix.reset()
        drawMatrix.postTranslate(tx, ty)
        return drawMatrix
    }

    companion object {
        /**
         * Scales [original] to [viewHeight], mirrored if [flipped]. Touches no renderer state, so it's
         * safe off the main thread. May return [original] itself when no scaling or flip is needed.
         */
        fun scaleToHeight(
            original: Bitmap,
            viewHeight: Float,
            flipped: Boolean,
        ): Bitmap {
            val scale = viewHeight / original.height
            val matrix = Matrix()
            matrix.postScale(scale, scale)
            if (flipped) {
                matrix.postScale(-1f, 1f, (original.width * scale) / 2f, (original.height * scale) / 2f)
            }
            return Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
        }
    }
}
