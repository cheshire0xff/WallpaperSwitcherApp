package com.cheshire.wallpaperswitcher.ui.components

import com.cheshire.wallpaperswitcher.data.ImageInfo
import java.util.Locale

/** The parts of [ImageInfo] to show, such as "0.23 MB" and "4000×1200". Unknown values are left out. */
fun ImageInfo.displayParts(): List<String> =
    listOfNotNull(
        sizeBytes?.let { String.format(Locale.US, "%.2f MB", it / (1024.0 * 1024.0)) },
        if (width != null && height != null) "$width×$height" else null,
    )
