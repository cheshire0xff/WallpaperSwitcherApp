package com.cheshire.wallpaperswitcher.domain

import android.content.Context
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class WallpaperSwitcherTest {
    private lateinit var repository: WallpaperRepository
    private lateinit var context: Context
    private lateinit var testDataStore: DataStore<Preferences>
    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher + Job())
    private val appScope = CoroutineScope(testDispatcher + SupervisorJob())

    @Before
    fun setup() =
        runTest {
            Dispatchers.setMain(testDispatcher)
            context = ApplicationProvider.getApplicationContext()
            testDataStore =
                PreferenceDataStoreFactory.create(
                    scope = testScope,
                    produceFile = { context.preferencesDataStoreFile("test_datastore_switcher") },
                )
            repository = WallpaperRepository(context, testDataStore, testDispatcher)
            testDataStore.edit { it.clear() }
            repository.baseDir.listFiles()?.forEach { it.delete() }
            resetTestFolder()
        }

    @After
    fun tearDown() {
        shadowOf(Looper.getMainLooper()).idle()
        Dispatchers.resetMain()
        appScope.cancel()
        testScope.cancel()
    }

    /** A folder with [names], a library that has loaded it, and a switcher on top. */
    private suspend fun switcherWith(vararg names: String): Pair<WallpaperLibrary, WallpaperSwitcher> {
        repository.saveFolderUri(baseTestUri)
        mockDirectoryLastModified(baseTestUri, 1000L)
        val lines = names.map { "content://img/$it|$it" }
        File(repository.baseDir, CACHE_FILE_NAME)
            .writeText((listOf("# dir=$baseTestUri", "# lastModified=1000") + lines).joinToString("\n"))
        val library = WallpaperLibrary(repository, appScope)
        val switcher = WallpaperSwitcher(library, repository, appScope)
        library.load()
        return library to switcher
    }

    private suspend fun currentName() =
        repository
            .getCurrentWallpaperState()
            .first()
            ?.wallpaper
            ?.name

    @Test
    fun `a first image is shown when there's none yet`() =
        runTest {
            val (library, switcher) = switcherWith("a.jpg", "b.jpg")

            val first = currentName()
            assertNotNull(first)
            assertEquals(setOf(first), library.seen.value)
            assertEquals(1, switcher.queue.value.size)
        }

    @Test
    fun `images marked to remove leave the queue`() =
        runTest {
            repository.updateCurrentWallpaper(Uri.parse("content://initial"), "initial.jpg")
            val (library, switcher) = switcherWith("img1.jpg", "img2.jpg")
            assertEquals(2, switcher.queue.value.size)

            library.toggleToRemove("img1.jpg")

            assertEquals(listOf("img2.jpg"), switcher.queue.value.map { it.name })
        }

    @Test
    fun `images already marked to remove are never shown`() =
        runTest {
            repository.saveToRemoveImages(setOf("img1.jpg"))
            val (_, switcher) = switcherWith("img1.jpg", "img2.jpg")

            val shown = listOfNotNull(currentName()) + List(3) { switcher.next()?.name }
            assertFalse(shown.contains("img1.jpg"))
            assertTrue(shown.contains("img2.jpg"))
        }

    @Test
    fun `next shows every image once per round, then a new round keeps its first image`() =
        runTest {
            repository.updateCurrentWallpaper(Uri.parse("content://initial"), "initial.jpg")
            val (library, switcher) = switcherWith("a.jpg", "b.jpg", "c.jpg")

            val round = List(3) { switcher.next()!!.name }
            assertEquals(setOf("a.jpg", "b.jpg", "c.jpg"), round.toSet())
            assertTrue(switcher.queue.value.isEmpty())

            val first = switcher.next()!!.name
            assertEquals(first, currentName())
            assertEquals(setOf(first), library.seen.value)
            assertEquals(setOf(first), repository.getSeenImages())
            assertEquals(2, switcher.queue.value.size)
        }

    @Test
    fun `show sets the image and its flip, and takes it out of the queue`() =
        runTest {
            repository.updateCurrentWallpaper(Uri.parse("content://initial"), "initial.jpg")
            val (library, switcher) = switcherWith("a.jpg", "b.jpg")
            val chosen = switcher.queue.value.first { it.name == "b.jpg" }

            switcher.show(chosen, flipped = true)

            val current = repository.getCurrentWallpaperState().first()!!
            assertEquals(chosen, current.wallpaper)
            assertTrue(current.isFlipped)
            assertEquals(listOf("a.jpg"), switcher.queue.value.map { it.name })
            assertTrue("b.jpg" in library.seen.value)
        }

    @Test
    fun `startNewRound clears the history and refills the queue`() =
        runTest {
            val (library, switcher) = switcherWith("a.jpg", "b.jpg")
            switcher.next()

            switcher.startNewRound()

            assertTrue(library.seen.value.isEmpty())
            assertTrue(repository.getSeenImages().isEmpty())
            assertEquals(2, switcher.queue.value.size)
        }

    @Test
    fun `two switches started together show different images`() =
        runTest {
            repository.updateCurrentWallpaper(Uri.parse("content://initial"), "initial.jpg")
            val (_, switcher) = switcherWith("a.jpg", "b.jpg", "c.jpg")

            val (first, second) = listOf(async { switcher.next() }, async { switcher.next() }).awaitAll()

            assertNotEquals(first, second)
            assertEquals(1, switcher.queue.value.size)
        }
}
