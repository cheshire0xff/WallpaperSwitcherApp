package com.cheshire.wallpaperswitcher.ui.components

import com.cheshire.wallpaperswitcher.data.ImageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageInfoTextTest {
    @Test
    fun showsSizeAndDimensions() {
        val info = ImageInfo(sizeBytes = 241_172, width = 4000, height = 1200)
        assertEquals(listOf("0.23 MB", "4000×1200"), info.displayParts())
    }

    @Test
    fun leavesOutUnknownValues() {
        assertEquals(listOf("4000×1200"), ImageInfo(width = 4000, height = 1200).displayParts())
        assertEquals(listOf("0.23 MB"), ImageInfo(sizeBytes = 241_172, width = 4000).displayParts())
        assertEquals(emptyList<String>(), ImageInfo().displayParts())
    }

    @Test
    fun `aspect is width over height, and null while either is unknown`() {
        assertEquals(3.5f, ImageInfo(width = 7000, height = 2000).aspect!!, 0.0001f)
        assertNull(ImageInfo(width = 7000).aspect)
        assertNull(ImageInfo(width = 0, height = 2000).aspect)
    }
}
