package com.cheshire.wallpaperswitcher.ui.viewmodel

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import com.cheshire.wallpaperswitcher.data.CACHE_FILE_NAME
import com.cheshire.wallpaperswitcher.data.SystemWallpaper
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import com.cheshire.wallpaperswitcher.domain.WallpaperLibrary
import com.cheshire.wallpaperswitcher.domain.WallpaperSwitcher
import com.cheshire.wallpaperswitcher.testutil.baseTestUri
import com.cheshire.wallpaperswitcher.testutil.mockChildren
import com.cheshire.wallpaperswitcher.testutil.mockDirectoryLastModified
import com.cheshire.wallpaperswitcher.testutil.resetTestFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class WallpaperViewModelTest {
    private lateinit var viewModel: WallpaperViewModel
    private lateinit var repository: WallpaperRepository
    private lateinit var context: Context
    private lateinit var testDataStore: DataStore<Preferences>
    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher + Job())

    private val appScope = CoroutineScope(testDispatcher + SupervisorJob())

    private fun newViewModel(): WallpaperViewModel {
        val library = WallpaperLibrary(repository, appScope)
        return WallpaperViewModel(
            repository,
            SystemWallpaper(context, testDispatcher),
            library,
            WallpaperSwitcher(library, repository, appScope),
        )
    }

    @Before
    fun setup() =
        runTest {
            Dispatchers.setMain(testDispatcher)
            context = ApplicationProvider.getApplicationContext()
            testDataStore =
                PreferenceDataStoreFactory.create(
                    scope = testScope,
                    produceFile = { context.preferencesDataStoreFile("test_datastore_vm") },
                )
            // Inject the test dispatcher into the repository
            repository = WallpaperRepository(context, testDataStore, testDispatcher)

            // Clear DataStore and files
            testDataStore.edit { it.clear() }
            val baseDir = repository.baseDir
            baseDir.listFiles()?.forEach { it.delete() }

            resetTestFolder()
        }

    @After
    fun tearDown() {
        shadowOf(Looper.getMainLooper()).idle()
        Dispatchers.resetMain()
        appScope.cancel()
        testScope.cancel()
    }

    private fun TestScope.waitTasks() {
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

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
