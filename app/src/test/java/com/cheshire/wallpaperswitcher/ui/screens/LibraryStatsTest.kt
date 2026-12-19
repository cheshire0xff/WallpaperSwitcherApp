package com.cheshire.wallpaperswitcher.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LibraryStatsTest {
    // Within a count the spaces are non-breaking. Plain ones are easier to read here.
    private fun String.spaced() = replace('\u00A0', ' ')

    @Test
    fun `a count never wraps inside itself`() {
        val counts = libraryStats(images = 5, notShown = 4, favorites = 3, trash = 0, locale = Locale.US).split(" · ")

        assertEquals(4, counts.size)
        assertTrue(counts.none { ' ' in it })
    }

    @Test
    fun `counts are grouped and joined in one line`() {
        assertEquals(
            "1,234 images · 210 not shown yet · 56 favorites · 7 in Trash",
            libraryStats(images = 1234, notShown = 210, favorites = 56, trash = 7, locale = Locale.US).spaced(),
        )
    }

    @Test
    fun `one image and one favorite are singular`() {
        assertEquals(
            "1 image · 0 not shown yet · 1 favorite · 0 in Trash",
            libraryStats(images = 1, notShown = 0, favorites = 1, trash = 0, locale = Locale.US).spaced(),
        )
    }

    @Test
    fun `nothing about missing names when every name matches`() {
        assertNull(missingNames(favorites = 0, trash = 0, shown = 0))
    }

    @Test
    fun `only the lists with missing names are named`() {
        assertEquals(
            "Not in this folder: 1 favorite · 1,040 shown",
            missingNames(favorites = 1, trash = 0, shown = 1040, locale = Locale.US)?.spaced(),
        )
        assertEquals(
            "Not in this folder: 3 favorites · 2 in Trash · 5 shown",
            missingNames(favorites = 3, trash = 2, shown = 5, locale = Locale.US)?.spaced(),
        )
    }
}
