package com.cheshire.wallpaperswitcher.service

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceHolder
import com.cheshire.wallpaperswitcher.data.LauncherScrolling
import com.cheshire.wallpaperswitcher.data.SetImageRequest
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import com.cheshire.wallpaperswitcher.util.DLog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Live Wallpaper Service that handles image rendering and horizontal scrolling.
 * Each engine follows the current wallpaper and notch settings in DataStore.
 */
@AndroidEntryPoint
class ScrollingWallpaperService : WallpaperService() {
    @Inject
    lateinit var repository: WallpaperRepository

    @Inject
    lateinit var launcherScrolling: LauncherScrolling

    /**
     * Creates and returns a new [ScrollingEngine] instance.
     */
    override fun onCreateEngine(): Engine {
        DLog.v("WallpaperService", "Service: onCreateEngine called")
        return ScrollingEngine()
    }

    /**
     * The Engine class responsible for the actual rendering logic and event handling
     * for the live wallpaper.
     */
    inner class ScrollingEngine :
        Engine(),
        Choreographer.FrameCallback {
        private var xOffset = 0.5f
        private val renderer = ScrollingWallpaperRenderer()
        private var isFramePending = false

        // One scope per engine: the real wallpaper and the system picker's preview are separate engines.
        private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        // A load that failed, for example because folder access was lost. Becoming visible retries it.
        private var failedRequest: SetImageRequest? = null
        private val retries = MutableStateFlow(0)

        /**
         * Initializes the engine and starts following the current wallpaper and notch settings.
         */
        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            DLog.v("WallpaperService", "Engine onCreate (Preview: $isPreview)")

            val metrics = resources.displayMetrics
            val wm = getSystemService(WALLPAPER_SERVICE) as WallpaperManager
            // Suggest double width to encourage launchers to provide scroll offsets.
            wm.suggestDesiredDimensions(metrics.widthPixels * 2, metrics.heightPixels)

            // The first value covers startup and later values cover changes. distinctUntilChanged
            // matters because DataStore emits on every edit, such as saving the library tab.
            // Retries go through the same collectLatest, so a newer wallpaper still cancels them.
            engineScope.launch {
                combine(repository.getCurrentWallpaper().distinctUntilChanged(), retries) { request, _ -> request }
                    .collectLatest { request ->
                        DLog.i("WallpaperService", "Loading wallpaper (Preview: $isPreview): $request")
                        failedRequest = null
                        if (request != null && !loadWallpaper(request.uri, request.isFlipped)) {
                            failedRequest = request
                        }
                    }
            }
            engineScope.launch {
                repository.getNotchSettings().distinctUntilChanged().collect { settings ->
                    renderer.updateNotchSettings(settings)
                    scheduleDraw()
                }
            }
            if (!isPreview) engineScope.launch { launcherScrolling.keepOn() }
        }

        /**
         * Handles visibility changes. Starts/stops the drawing loop based on visibility.
         */
        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            DLog.v("WallpaperService", "Visibility changed to $visible (Preview: $isPreview)")
            if (visible) {
                if (failedRequest != null) retries.update { it + 1 }
                scheduleDraw()
            } else {
                isFramePending = false
                Choreographer.getInstance().removeFrameCallback(this)
            }
        }

        /**
         * Called by [Choreographer] when it's time to draw a new frame.
         */
        override fun doFrame(frameTimeNanos: Long) {
            isFramePending = false
            if (isVisible) {
                draw()
            }
        }

        /**
         * Schedules a new frame to be drawn via the [Choreographer].
         */
        private fun scheduleDraw() {
            if (!isFramePending) {
                isFramePending = true
                Choreographer.getInstance().postFrameCallback(this)
            }
        }

        override fun onDestroy() {
            DLog.v("WallpaperService", "Engine onDestroy (Preview: $isPreview)")
            super.onDestroy()
            // Cancel first, so a load in progress can't hand a bitmap to the recycled renderer.
            engineScope.cancel()
            isFramePending = false
            Choreographer.getInstance().removeFrameCallback(this)
            renderer.recycle()
        }

        /**
         * Updates the horizontal offset when the user scrolls through launcher pages.
         */
        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            if (this.xOffset != xOffset) {
                this.xOffset = xOffset
                scheduleDraw()
            }
        }

        /**
         * Updates the renderer's viewport when the surface dimensions change.
         */
        override fun onSurfaceChanged(
            holder: SurfaceHolder?,
            format: Int,
            width: Int,
            height: Int,
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            DLog.v("WallpaperService", "Surface changed: ${width}x$height")
            renderer.updateViewport(width.toFloat(), height.toFloat())
            scheduleDraw()
        }

        /**
         * Decodes and scales the image on IO, then hands both bitmaps to the renderer on Main.
         * [collectLatest] cancels a load that a newer wallpaper overtakes; its bitmaps are recycled here.
         * Returns false if the image couldn't be opened or decoded.
         */
        private suspend fun loadWallpaper(
            uri: Uri,
            flipped: Boolean,
        ): Boolean {
            val viewHeight = renderer.viewportHeight
            var original: Bitmap? = null
            var scaled: Bitmap? = null
            try {
                withContext(Dispatchers.IO) {
                    original = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ensureActive()
                    val decoded = original
                    if (decoded != null && viewHeight > 0) {
                        scaled = ScrollingWallpaperRenderer.scaleToHeight(decoded, viewHeight, flipped)
                    }
                }
                val decoded = original
                if (decoded == null) {
                    Log.e("WallpaperService", "Couldn't open or decode $uri")
                    return false
                }
                renderer.setBitmaps(decoded, scaled, viewHeight, flipped)
                // The renderer owns them now.
                original = null
                scaled = null
                scheduleDraw()
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("WallpaperService", "Load error", e)
                return false
            } finally {
                // Still set only if the load was cancelled or failed before the hand-over.
                if (scaled !== original) scaled?.recycle()
                original?.recycle()
            }
        }

        /**
         * Renders the wallpaper to the surface canvas.
         */
        private fun draw() {
            val holder = surfaceHolder
            val canvas =
                try {
                    holder.lockHardwareCanvas()
                } catch (e: Exception) {
                    Log.e("WallpaperService", "Canvas lock error", e)
                    null
                } ?: return

            try {
                renderer.draw(canvas, xOffset)
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (e: Exception) {
                    Log.e("WallpaperService", "unlockCanvasAndPost error", e)
                }
            }
        }
    }
}
