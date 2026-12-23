package com.cheshire.wallpaperswitcher.testutil

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import com.cheshire.wallpaperswitcher.data.LauncherScrolling
import com.cheshire.wallpaperswitcher.data.ShizukuGrant
import com.cheshire.wallpaperswitcher.data.SystemWallpaper
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import com.cheshire.wallpaperswitcher.domain.WallpaperLibrary
import com.cheshire.wallpaperswitcher.domain.WallpaperSwitcher
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.robolectric.Shadows.shadowOf

/**
 * A real repository, library, switcher and ViewModel, on the fake folder ([resetTestFolder]) and a test DataStore
 * that starts empty. Everything runs on one test dispatcher, which is also `Dispatchers.Main` when [replaceMain] is
 * set.
 *
 * Compose tests leave `Dispatchers.Main` alone: Coil's main-thread work would otherwise run on its loader threads.
 * The ViewModel's coroutines then run on Robolectric's main looper, which the compose rule idles.
 *
 * Make one in `@Before` and call [close] in `@After`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelFixture(
    dataStoreName: String,
    private val replaceMain: Boolean = true,
) {
    val dispatcher = UnconfinedTestDispatcher()
    val testScope = TestScope(dispatcher + Job())
    private val appScope = CoroutineScope(dispatcher + SupervisorJob())

    val context: Context = ApplicationProvider.getApplicationContext()
    private val dataStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { context.preferencesDataStoreFile(dataStoreName) },
        )
    val repository = WallpaperRepository(context, dataStore, dispatcher)

    init {
        if (replaceMain) Dispatchers.setMain(dispatcher)
        runTest {
            dataStore.edit { it.clear() }
            repository.baseDir.listFiles()?.forEach { it.delete() }
        }
        resetTestFolder()
    }

    /** The folder the user picked, listing [names] oldest first, with the read access the picker grants. */
    fun pickFolder(names: List<String>) =
        runTest {
            repository.saveFolderUri(baseTestUri)
            // Without it, an empty folder reads as one the app lost access to.
            context.contentResolver.takePersistableUriPermission(baseTestUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            mockDirectoryLastModified(baseTestUri, 1000L)
            mockChildren(baseTestUri, names.mapIndexed { i, name -> name to 1000L + i })
        }

    fun newViewModel(): WallpaperViewModel {
        val library = WallpaperLibrary(repository, appScope)
        return WallpaperViewModel(
            repository,
            SystemWallpaper(context, dispatcher),
            LauncherScrolling(context, ShizukuGrant(dispatcher)),
            library,
            WallpaperSwitcher(library, repository, appScope),
        )
    }

    /** Runs what's queued on the test dispatcher and the main looper. */
    fun waitTasks() {
        testScope.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun close() {
        shadowOf(Looper.getMainLooper()).idle()
        if (replaceMain) Dispatchers.resetMain()
        appScope.cancel()
        testScope.cancel()
    }
}
