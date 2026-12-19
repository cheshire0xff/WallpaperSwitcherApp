package com.cheshire.wallpaperswitcher.domain

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import com.cheshire.wallpaperswitcher.data.CACHE_FILE_NAME
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import com.cheshire.wallpaperswitcher.testutil.baseTestUri
import com.cheshire.wallpaperswitcher.testutil.mockChildren
import com.cheshire.wallpaperswitcher.testutil.mockDirectoryLastModified
import com.cheshire.wallpaperswitcher.testutil.resetTestFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class WallpaperLibraryTest {
    private lateinit var library: WallpaperLibrary
    private lateinit var repository: WallpaperRepository
    private lateinit var context: Context
    private lateinit var testDataStore: DataStore<Preferences>
    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher + Job())

    @Before
    fun setup() =
        runTest {
            Dispatchers.setMain(testDispatcher)
            context = ApplicationProvider.getApplicationContext()
            testDataStore =
                PreferenceDataStoreFactory.create(
                    scope = testScope,
                    produceFile = { context.preferencesDataStoreFile("test_datastore_library") },
                )
            repository = WallpaperRepository(context, testDataStore, testDispatcher)
            testDataStore.edit { it.clear() }
            repository.baseDir.listFiles()?.forEach { it.delete() }
            resetTestFolder()
            library = WallpaperLibrary(repository, CoroutineScope(testDispatcher + SupervisorJob()))
        }

    @After
    fun tearDown() {
        shadowOf(Looper.getMainLooper()).idle()
        Dispatchers.resetMain()
        testScope.cancel()
    }

    private fun writeCache(
        folder: Uri,
        lastModified: Long,
        vararg images: String,
    ) {
        val lines = images.mapIndexed { i, name -> "content://uri$i|$name" }
        File(repository.baseDir, CACHE_FILE_NAME)
            .writeText((listOf("# dir=$folder", "# lastModified=$lastModified") + lines).joinToString("\n"))
    }

    @Test
    fun `load reads the folder and the lists`() =
        runTest {
            repository.saveFolderUri(baseTestUri)
            mockDirectoryLastModified(baseTestUri, 1000L)
            writeCache(baseTestUri, 1000L, "a.jpg", "b.jpg")
            repository.saveFavorites(setOf("a.jpg"))
            repository.saveSeenImages(setOf("b.jpg"))
            repository.saveToRemoveImages(setOf("c.jpg"))

            library.load()

            assertEquals(baseTestUri, library.folderUri.value)
            assertEquals(listOf("a.jpg", "b.jpg"), library.images.value.map { it.name })
            assertEquals(setOf("a.jpg"), library.favorites.value)
            assertEquals(setOf("b.jpg"), library.seen.value)
            assertEquals(setOf("c.jpg"), library.toRemove.value)
            assertFalse(library.isScanning.value)
        }

    @Test
    fun `load reads the lists once, and lists the folder each time`() =
        runTest {
            repository.saveFolderUri(baseTestUri)
            mockDirectoryLastModified(baseTestUri, 1000L)
            writeCache(baseTestUri, 1000L, "a.jpg")
            library.load()
            repository.saveFavorites(setOf("later.jpg"))
            // An image was added to the folder, so its date changed.
            mockDirectoryLastModified(baseTestUri, 2000L)
            mockChildren(baseTestUri, listOf("a.jpg" to 1000L, "added.jpg" to 2000L))

            library.load()

            assertTrue(library.favorites.value.isEmpty())
            assertEquals(listOf("a.jpg", "added.jpg"), library.images.value.map { it.name })
        }

    @Test
    fun `setFolder saves the folder and lists it`() =
        runTest {
            val newUri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ANewFolder")
            mockDirectoryLastModified(newUri, 1000L)
            mockChildren(newUri, listOf("new.jpg" to 1000L))

            library.setFolder(newUri)

            assertEquals(newUri, repository.getFolderUri().first())
            assertEquals(newUri, library.folderUri.value)
            assertEquals(listOf("new.jpg"), library.images.value.map { it.name })
        }

    @Test
    fun `images are oldest first by last-modified date, and the old cache file is deleted`() =
        runTest {
            repository.saveFolderUri(baseTestUri)
            mockDirectoryLastModified(baseTestUri, 1000L)
            // Provider order isn't date order, and the old cache file must not be used.
            File(repository.baseDir, "image_cache.txt")
                .writeText("# dir=$baseTestUri\n# lastModified=1000\ncontent://stale|stale.jpg")
            mockChildren(baseTestUri, listOf("middle.jpg" to 2000L, "newest.jpg" to 3000L, "oldest.jpg" to 1000L))

            library.load()

            assertEquals(listOf("oldest.jpg", "middle.jpg", "newest.jpg"), library.images.value.map { it.name })
            assertFalse(File(repository.baseDir, "image_cache.txt").exists())
        }

    @Test
    fun `cache is used when folder and modification date match`() =
        runTest {
            repository.saveFolderUri(baseTestUri)
            mockDirectoryLastModified(baseTestUri, 1000L)
            writeCache(baseTestUri, 1000L, "image1.jpg")

            library.load()

            assertEquals(listOf("image1.jpg"), library.images.value.map { it.name })
        }

    @Test
    fun `cache is not used if the folder changes`() =
        runTest {
            val oldFolder = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AOld")
            val newFolder = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ANew")
            repository.saveFolderUri(newFolder)
            mockDirectoryLastModified(newFolder, 1000L)
            writeCache(oldFolder, 1000L, "image1.jpg")

            library.load()

            assertTrue(library.images.value.isEmpty())
        }

    @Test
    fun `cache is not used if the folder's date changes`() =
        runTest {
            repository.saveFolderUri(baseTestUri)
            mockDirectoryLastModified(baseTestUri, 2000L)
            writeCache(baseTestUri, 1000L, "image1.jpg")

            library.load()

            assertTrue(library.images.value.isEmpty())
        }

    @Test
    fun `folderAccessLost is set when the folder permission is gone`() =
        runTest {
            repository.saveFolderUri(baseTestUri)
            mockDirectoryLastModified(baseTestUri, 1000L)

            library.load()

            assertTrue(library.folderAccessLost.value)
        }

    @Test
    fun `folderAccessLost is clear while the folder can be opened`() =
        runTest {
            repository.saveFolderUri(baseTestUri)
            mockDirectoryLastModified(baseTestUri, 1000L)
            context.contentResolver.takePersistableUriPermission(baseTestUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

            library.load()

            assertFalse(library.folderAccessLost.value)
        }

    @Test
    fun `folderAccessLost is clear when the folder lists images without reporting its date`() =
        runTest {
            repository.saveFolderUri(baseTestUri)
            mockChildren(baseTestUri, listOf("img.jpg" to 1000L))

            library.load()

            assertEquals(1, library.images.value.size)
            assertFalse(library.folderAccessLost.value)
        }

    @Test
    fun `toggles update the lists and save them`() =
        runTest {
            library.toggleFavorite("img.jpg")
            library.toggleToRemove("bad.jpg")
            assertEquals(setOf("img.jpg"), library.favorites.value)
            assertEquals(setOf("img.jpg"), repository.getFavoriteImages())
            assertEquals(setOf("bad.jpg"), library.toRemove.value)
            assertEquals(setOf("bad.jpg"), repository.getToRemoveImages())

            library.toggleFavorite("img.jpg")
            library.toggleToRemove("bad.jpg")
            assertTrue(library.favorites.value.isEmpty())
            assertTrue(repository.getFavoriteImages().isEmpty())
            assertTrue(library.toRemove.value.isEmpty())
            assertTrue(repository.getToRemoveImages().isEmpty())
        }

    @Test
    fun `markSeen and clearSeen update the history and save it`() =
        runTest {
            library.markSeen("a.jpg")
            library.markSeen("a.jpg")
            assertEquals(setOf("a.jpg"), library.seen.value)
            assertEquals(setOf("a.jpg"), repository.getSeenImages())

            library.clearSeen()
            assertTrue(library.seen.value.isEmpty())
            assertTrue(repository.getSeenImages().isEmpty())
        }

    @Test
    fun `changes to one list made together keep each other`() =
        runTest {
            listOf("a.jpg", "b.jpg", "c.jpg").map { async { library.toggleFavorite(it) } }.awaitAll()

            assertEquals(setOf("a.jpg", "b.jpg", "c.jpg"), library.favorites.value)
            assertEquals(setOf("a.jpg", "b.jpg", "c.jpg"), repository.getFavoriteImages())
        }
}
