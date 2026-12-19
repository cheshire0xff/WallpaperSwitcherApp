package com.cheshire.wallpaperswitcher.data

import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import com.cheshire.wallpaperswitcher.service.ScrollingWallpaperService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SystemWallpaper"

/** The system's wallpaper settings: whether our engine is the wallpaper, and the lock screen. */
@Singleton
class SystemWallpaper
    @Inject
    constructor(
        @param:ApplicationContext
        private val context: Context,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) {
        private val wallpaperManager: WallpaperManager get() = WallpaperManager.getInstance(context)

        private fun WallpaperInfo?.isOurs(): Boolean =
            this != null && packageName == context.packageName && serviceName == ScrollingWallpaperService::class.java.name

        /** True when our engine is the home screen's live wallpaper. Quick enough to call on the main thread. */
        fun isEngineActive(): Boolean = wallpaperManager.wallpaperInfo.isOurs()

        /** True when our engine also draws the lock screen. */
        suspend fun managesLockScreen(): Boolean =
            withContext(ioDispatcher) {
                val wm = wallpaperManager
                val isOurSystem = (wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) ?: wm.wallpaperInfo).isOurs()
                val isOurLock = wm.getWallpaperInfo(WallpaperManager.FLAG_LOCK).isOurs()
                // -1 when the lock screen has no wallpaper of its own, so it shows the home screen's.
                val hasSeparateLockWallpaper = wm.getWallpaperId(WallpaperManager.FLAG_LOCK) >= 0
                isOurLock || (isOurSystem && !hasSeparateLockWallpaper)
            }

        /** Sets the image as the lock screen wallpaper. Returns false if it couldn't be read or set. */
        suspend fun setLockScreen(request: SetImageRequest): Boolean =
            withContext(ioDispatcher) {
                try {
                    val wm = wallpaperManager
                    context.contentResolver.openInputStream(request.uri)?.use { inputStream ->
                        // Both calls return 0 when the system refuses, for example under a device policy.
                        val id =
                            if (request.isFlipped) {
                                val original = BitmapFactory.decodeStream(inputStream) ?: return@use false
                                val matrix = Matrix().apply { postScale(-1f, 1f) }
                                val flipped =
                                    Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
                                val id = wm.setBitmap(flipped, null, true, WallpaperManager.FLAG_LOCK)
                                original.recycle()
                                if (flipped !== original) flipped.recycle()
                                id
                            } else {
                                wm.setStream(inputStream, null, true, WallpaperManager.FLAG_LOCK)
                            }
                        id != 0
                    } ?: false
                } catch (e: Exception) {
                    Log.e(TAG, "Error setting lock screen: ${e.message}")
                    false
                }
            }

        /** Opens the system's live wallpaper picker on our engine, to turn it on or restart it. */
        fun livePickerIntent(): Intent =
            Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(context, ScrollingWallpaperService::class.java),
            )
    }
