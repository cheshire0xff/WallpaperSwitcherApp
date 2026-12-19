package com.cheshire.wallpaperswitcher.data

import android.net.Uri

data class SetImageRequest(
    val uri: Uri,
    val isFlipped: Boolean = false,
)
