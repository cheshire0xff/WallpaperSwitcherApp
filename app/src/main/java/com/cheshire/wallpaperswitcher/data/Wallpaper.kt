package com.cheshire.wallpaperswitcher.data

import android.net.Uri

/** One image in the folder. [name] is its file name, which the lists of names (seen, favorites…) refer to. */
data class Wallpaper(
    val uri: Uri,
    val name: String,
)

/** What an image's file says about it. Each value is null when it couldn't be read. */
data class ImageInfo(
    val sizeBytes: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
) {
    /** Width over height, or null if either isn't known. */
    val aspect: Float?
        get() = if (width != null && height != null && width > 0 && height > 0) width.toFloat() / height else null
}

/** The wallpaper the engine shows, and whether it's mirrored. */
data class CurrentWallpaper(
    val wallpaper: Wallpaper,
    val isFlipped: Boolean,
)
