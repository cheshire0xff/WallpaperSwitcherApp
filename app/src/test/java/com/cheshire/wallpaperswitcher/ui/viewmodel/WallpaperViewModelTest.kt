package com.cheshire.wallpaperswitcher.ui.viewmodel

import android.net.Uri
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import com.cheshire.wallpaperswitcher.testutil.ViewModelFixture
import com.cheshire.wallpaperswitcher.testutil.baseTestUri
import com.cheshire.wallpaperswitcher.testutil.mockChildren
import com.cheshire.wallpaperswitcher.testutil.mockDirectoryLastModified
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WallpaperViewModelTest {
    private lateinit var fixture: ViewModelFixture
    private lateinit var viewModel: WallpaperViewModel
    private lateinit var repository: WallpaperRepository

    private fun newViewModel() = fixture.newViewModel()

    private fun waitTasks() = fixture.waitTasks()

    @Before
    fun setup() {
        fixture = ViewModelFixture("test_datastore_vm")
        repository = fixture.repository
    }

    @After
    fun tearDown() = fixture.close()

    @Test
    fun `initialization loads data from repository`() =
        runTest {
            val folderUri = baseTestUri
            mockDirectoryLastModified(folderUri, 1000L)

            repository.saveFolderUri(folderUri)
            repository.updateCurrentWallpaper(Uri.parse("content://curr"), "current.jpg")
            repository.saveFavorites(setOf("fav.jpg"))

            viewModel = newViewModel()
            waitTasks()

            assertEquals(folderUri, viewModel.folderUri)
            assertEquals("current.jpg", viewModel.currentWallpaperName)
            assertTrue(viewModel.favoriteNames.contains("fav.jpg"))
        }

    @Test
    fun `a library change shows up in the ViewModel`() =
        runTest {
            repository.updateCurrentWallpaper(Uri.parse("content://img"), "img.jpg")
            viewModel = newViewModel()
            waitTasks()

            viewModel.toggleFavorite()
            waitTasks()
            assertTrue(viewModel.favoriteNames.contains("img.jpg"))
            assertTrue(repository.getFavoriteImages().contains("img.jpg"))

            viewModel.toggleFavorite()
            waitTasks()
            assertFalse(viewModel.favoriteNames.contains("img.jpg"))
            assertFalse(repository.getFavoriteImages().contains("img.jpg"))
        }

    @Test
    fun `resetSeen clears state and repository`() =
        runTest {
            repository.saveSeenImages(setOf("seen.jpg"))
            viewModel = newViewModel()
            waitTasks()

            viewModel.resetSeen()
            waitTasks()

            assertTrue(viewModel.seenImageNames.isEmpty())
            assertTrue(repository.getSeenImages().isEmpty())
        }

    @Test
    fun `All Images sorts newest first by last-modified date`() =
        runTest {
            val folderUri = baseTestUri
            repository.saveFolderUri(folderUri)
            mockDirectoryLastModified(folderUri, 1000L)
            mockChildren(folderUri, listOf("middle.jpg" to 2000L, "newest.jpg" to 3000L, "oldest.jpg" to 1000L))

            viewModel = newViewModel()
            waitTasks()

            assertEquals(listOf("newest.jpg", "middle.jpg", "oldest.jpg"), viewModel.allImagesSorted.map { it.name })
            viewModel.updateAllImagesSortOption(SortOption.TIME_ADDED_ASC)
            assertEquals(listOf("oldest.jpg", "middle.jpg", "newest.jpg"), viewModel.allImagesSorted.map { it.name })
        }
}
