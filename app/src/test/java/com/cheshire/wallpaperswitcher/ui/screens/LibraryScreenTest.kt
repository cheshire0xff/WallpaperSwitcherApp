package com.cheshire.wallpaperswitcher.ui.screens

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.cheshire.wallpaperswitcher.testutil.ViewModelFixture
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LibraryScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var fixture: ViewModelFixture

    @Before
    fun setup() {
        fixture = ViewModelFixture("test_datastore_library", replaceMain = false)
    }

    @After
    fun tearDown() = fixture.close()

    /** A ViewModel on a folder of [names], with [favorites] and [trash], and [current] as the wallpaper. */
    private fun viewModel(
        names: List<String>,
        favorites: Set<String> = emptySet(),
        trash: Set<String> = emptySet(),
        current: String? = null,
    ): WallpaperViewModel {
        fixture.pickFolder(names)
        runTest {
            val repository = fixture.repository
            repository.saveFavorites(favorites)
            repository.saveTrashImages(trash)
            if (current != null) repository.updateCurrentWallpaper(Uri.parse("content://test/$current"), current)
        }
        return fixture.newViewModel().also { fixture.waitTasks() }
    }

    private fun show(viewModel: WallpaperViewModel) {
        composeRule.setContent {
            MaterialTheme { LibraryScreen(viewModel = viewModel, onBack = {}) }
        }
    }

    @Test
    fun `each list has its own empty text`() {
        show(viewModel(emptyList()))

        composeRule.onNodeWithText("No images in this folder.").assertExists()
        composeRule.onNodeWithText("Favorites").performClick()
        composeRule.onNodeWithText("No favorites yet", substring = true).assertExists()
        composeRule.onNodeWithText("Trash").performClick()
        composeRule.onNodeWithText("Trash is empty.").assertExists()
        composeRule.onNodeWithText("Queue").performClick()
        composeRule.onNodeWithText("History").performClick()
        composeRule.onNodeWithText("Nothing shown yet.").assertExists()
        composeRule.onNodeWithText("Up next").performClick()
        composeRule.onNodeWithText("Every image has been shown", substring = true).assertExists()
    }

    @Test
    fun `the count says 1 image, not 1 images`() {
        show(viewModel(listOf("a.jpg")))

        composeRule.onNodeWithText("1 image").assertExists()
    }

    @Test
    fun `thumbnails show favorites, Trash and the current wallpaper`() {
        show(viewModel(listOf("a.jpg", "b.jpg"), favorites = setOf("a.jpg"), trash = setOf("b.jpg"), current = "a.jpg"))

        composeRule.onNodeWithContentDescription("Favorite").assertExists()
        composeRule.onNodeWithText("On screen").assertExists()
        // Hide Trash is on in All, so b.jpg shows only after it's turned off.
        composeRule.onNodeWithContentDescription("In Trash").assertDoesNotExist()
        composeRule.onNodeWithText("Hide Trash").performClick()
        composeRule.onNodeWithContentDescription("In Trash").assertExists()
    }

    @Test
    fun `badges can be turned off for one list, and stay off`() {
        val names = listOf("a.jpg")
        show(viewModel(names, favorites = setOf("a.jpg")))

        composeRule.onNodeWithContentDescription("More options").performClick()
        composeRule.onNodeWithText("Show badges").performClick()
        composeRule.onNodeWithContentDescription("Favorite").assertDoesNotExist()
        // Favorites keeps its own.
        composeRule.onNodeWithText("Favorites").performClick()
        composeRule.onNodeWithContentDescription("Favorite").assertExists()

        fixture.waitTasks()
        val reopened = fixture.newViewModel().also { fixture.waitTasks() }
        assertEquals(setOf("all"), reopened.listsWithoutBadges)
    }

    @Test
    fun `the Queue tab keeps History after the screen is recreated on another tab`() {
        val viewModel = viewModel(listOf("a.jpg"))
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            MaterialTheme { LibraryScreen(viewModel = viewModel, onBack = {}) }
        }

        composeRule.onNodeWithText("Queue").performClick()
        composeRule.onNodeWithText("History").performClick()
        composeRule.onNodeWithText("All").performClick()
        restoration.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Queue").performClick()

        composeRule.onNodeWithText("History").assertIsSelected()
    }

    @Test
    fun `a search with no matches says so, and Back clears it first`() {
        show(viewModel(listOf("a.jpg", "b.jpg")))

        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("zzz")
        composeRule.onNodeWithText("No names match \u201Czzz\u201D.").assertExists()

        // The open drop-down takes the first Back, then the search is cleared. Neither leaves the Library.
        repeat(2) { pressBack() }
        composeRule.onNodeWithText("No names match", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("2 images").assertExists()
        // The next Back is the app's, to leave the Library.
        assertFalse(composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    private fun pressBack() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }
}
