package com.cheshire.wallpaperswitcher.ui.components

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.cheshire.wallpaperswitcher.data.ImageInfo
import com.cheshire.wallpaperswitcher.data.NotchSettings
import com.cheshire.wallpaperswitcher.data.Wallpaper
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EnlargedImageDialogTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val narrow = ImageInfo(width = 1000, height = 2000)
    private val wide = ImageInfo(width = 8000, height = 1000)

    private val trashed = mutableListOf<String>()
    private val setAsWallpaper = mutableListOf<String>()

    private fun image(name: String) = Wallpaper(Uri.parse("content://test/$name"), name)

    /** Opens the viewer on [names] at [startIndex]. Images named wide_* are panoramas, the rest are narrow. */
    private fun open(
        names: List<String>,
        startIndex: Int = 0,
        flippedName: String? = null,
    ) {
        composeRule.setContent {
            MaterialTheme {
                EnlargedImageDialog(
                    images = names.map(::image),
                    startIndex = startIndex,
                    flippedName = flippedName,
                    favoriteNames = emptySet(),
                    trashNames = emptySet(),
                    notchSettings = NotchSettings(),
                    loadInfo = { uri -> if (uri.lastPathSegment!!.startsWith("wide")) wide else narrow },
                    onToggleFavorite = {},
                    onToggleTrash = { trashed += it },
                    onSetWallpaper = { image, _ -> setAsWallpaper += image.name },
                    onSetLockScreen = { _, _ -> },
                    onDismiss = {},
                )
            }
        }
    }

    // The dialog is its own window, so its root is the last one.
    private fun viewer(): SemanticsNodeInteraction = composeRule.onAllNodes(isRoot()).onLast()

    private fun swipeLeft() = viewer().performTouchInput { swipeLeft() }

    private fun swipeRight() = viewer().performTouchInput { swipeRight() }

    private fun assertShows(
        name: String,
        position: String,
    ) {
        composeRule.onNodeWithText(name).assertExists()
        composeRule.onNodeWithText(position, substring = true).assertExists()
    }

    @Test
    fun `opens on the image it was given`() {
        open(listOf("a.jpg", "b.jpg", "c.jpg"), startIndex = 1)

        assertShows("b.jpg", "2 of 3")
    }

    @Test
    fun `a swipe turns the page and leaves the controls shown`() {
        open(listOf("a.jpg", "b.jpg", "c.jpg"), startIndex = 1)

        swipeLeft()
        assertShows("c.jpg", "3 of 3")
        swipeRight()
        swipeRight()
        assertShows("a.jpg", "1 of 3")
        composeRule.onNodeWithText("Use as").assertExists()
    }

    @Test
    fun `a wide image pans before the page turns`() {
        open(listOf("wide_a.jpg", "b.jpg"))

        swipeLeft()
        assertShows("wide_a.jpg", "1 of 2")
        repeat(10) { swipeLeft() }
        assertShows("b.jpg", "2 of 2")
    }

    @Test
    fun `the flip stays with its page`() {
        open(listOf("a.jpg", "b.jpg"))

        composeRule.onNodeWithContentDescription("Flip").performClick().assertIsOn()
        swipeLeft()
        composeRule.onNodeWithContentDescription("Flip").assertIsOff()
        swipeRight()
        composeRule.onNodeWithContentDescription("Flip").assertIsOn()
    }

    @Test
    fun `the mirrored wallpaper starts mirrored`() {
        open(listOf("a.jpg", "b.jpg"), startIndex = 1, flippedName = "b.jpg")

        composeRule.onNodeWithContentDescription("Flip").assertIsOn()
        swipeRight()
        composeRule.onNodeWithContentDescription("Flip").assertIsOff()
    }

    @Test
    fun `Trash and Use as act on the page shown`() {
        open(listOf("a.jpg", "b.jpg"))

        swipeLeft()
        composeRule.onNodeWithContentDescription("Trash").performClick()
        composeRule.onNodeWithText("Use as").performClick()
        composeRule.onNodeWithText("Wallpaper").performClick()

        assertEquals(listOf("b.jpg"), trashed)
        assertEquals(listOf("b.jpg"), setAsWallpaper)
        // The viewer keeps its own list, so the image stays while it's open.
        assertShows("b.jpg", "2 of 2")
    }

    @Test
    fun `while zoomed in, a drag pans instead of turning the page`() {
        open(listOf("a.jpg", "b.jpg"))
        composeRule.onNodeWithContentDescription("Whole image").performClick()

        viewer().performTouchInput { doubleClick() }
        swipeLeft()
        assertShows("a.jpg", "1 of 2")

        viewer().performTouchInput { doubleClick() }
        swipeLeft()
        assertShows("b.jpg", "2 of 2")
    }
}
