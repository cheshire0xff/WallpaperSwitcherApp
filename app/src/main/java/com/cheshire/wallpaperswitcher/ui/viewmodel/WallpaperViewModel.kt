package com.cheshire.wallpaperswitcher.ui.viewmodel

import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cheshire.wallpaperswitcher.data.GrantResult
import com.cheshire.wallpaperswitcher.data.ImageInfo
import com.cheshire.wallpaperswitcher.data.LauncherScrolling
import com.cheshire.wallpaperswitcher.data.NotchSettings
import com.cheshire.wallpaperswitcher.data.ScrollingStatus
import com.cheshire.wallpaperswitcher.data.SetImageRequest
import com.cheshire.wallpaperswitcher.data.SystemWallpaper
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import com.cheshire.wallpaperswitcher.domain.WallpaperLibrary
import com.cheshire.wallpaperswitcher.domain.WallpaperSwitcher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SortOption(
    val displayName: String,
) {
    NAME_ASC("Name (A-Z)"),
    NAME_DESC("Name (Z-A)"),
    TIME_ADDED_ASC("Oldest First"),
    TIME_ADDED_DESC("Newest First"),
}

@HiltViewModel
class WallpaperViewModel
    @Inject
    constructor(
        private val repository: WallpaperRepository,
        private val systemWallpaper: SystemWallpaper,
        private val launcherScrolling: LauncherScrolling,
        private val library: WallpaperLibrary,
        private val switcher: WallpaperSwitcher,
    ) : ViewModel() {
        val appDataDir: String = repository.baseDir.absolutePath

        // Copies of the library's state, for the screens. Code here reads the library itself, which is never behind.
        var folderUri by mutableStateOf<Uri?>(null)
            private set

        /** The folder as people know it, such as "Pictures/Panoramas". Null while there's none, or it's unknown. */
        var folderLabel by mutableStateOf<String?>(null)
            private set
        var cachedImages by mutableStateOf<List<Wallpaper>>(emptyList())
            private set
        var isScanning by mutableStateOf(false)
            private set

        /** The saved folder can't be opened (permission gone, or moved or renamed), so the list is empty. */
        var folderAccessLost by mutableStateOf(false)
            private set
        var currentWallpaperName by mutableStateOf<String?>(null)
            private set
        var currentWallpaperUri by mutableStateOf<Uri?>(null)
            private set
        var currentWallpaperFlipped by mutableStateOf(false)
            private set
        var currentImageInfo by mutableStateOf(ImageInfo())
            private set
        var seenImageNames by mutableStateOf<Set<String>>(emptySet())
            private set
        var favoriteNames by mutableStateOf<Set<String>>(emptySet())
            private set
        var trashNames by mutableStateOf<Set<String>>(emptySet())
            private set

        /** Whether our engine is the live wallpaper. Read at once, so the "Engine disabled" card doesn't flash. */
        var isEngineEnabled by mutableStateOf(systemWallpaper.isEngineActive())
            private set
        var managesLockScreen by mutableStateOf(false)
            private set

        /** Whether a Xiaomi phone's launcher reports scrolling to the wallpaper. Null on other phones. */
        var scrollingStatus by mutableStateOf(launcherScrolling.status())
            private set

        var libraryTabIndex by mutableIntStateOf(0)
            private set

        /** The Library lists whose thumbnails show no badges, by the keys LibraryScreen gives them. */
        var listsWithoutBadges by mutableStateOf(emptySet<String>())
            private set

        var allImagesSortOption by mutableStateOf(SortOption.TIME_ADDED_DESC)
            private set
        var favoritesSortOption by mutableStateOf(SortOption.TIME_ADDED_DESC)
            private set
        var historySortOption by mutableStateOf(SortOption.TIME_ADDED_DESC)
            private set
        var trashSortOption by mutableStateOf(SortOption.TIME_ADDED_DESC)
            private set

        var notchSettings by mutableStateOf(NotchSettings())
            private set

        // The images by file name, to look up the lists of names
        private val imageMap by derivedStateOf {
            cachedImages.associateBy { it.name }
        }

        private fun List<Wallpaper>.applySort(option: SortOption): List<Wallpaper> =
            when (option) {
                SortOption.NAME_ASC -> sortedBy { it.name }
                SortOption.NAME_DESC -> sortedByDescending { it.name }
                SortOption.TIME_ADDED_ASC -> this
                SortOption.TIME_ADDED_DESC -> reversed()
            }

        val allImagesSorted by derivedStateOf {
            cachedImages.applySort(allImagesSortOption)
        }

        // Derived states for library screens to avoid re-mapping on every recomposition
        val favoriteImages by derivedStateOf {
            favoriteNames.mapNotNull { imageMap[it] }.applySort(favoritesSortOption)
        }

        val historyImages by derivedStateOf {
            seenImageNames.mapNotNull { imageMap[it] }.applySort(historySortOption)
        }

        val trashImages by derivedStateOf {
            trashNames.mapNotNull { imageMap[it] }.applySort(trashSortOption)
        }

        /** The images not shown yet this round, in the order Next will show them. A copy of the switcher's. */
        var shuffledQueue by mutableStateOf<List<Wallpaper>>(emptyList())
            private set

        init {
            copy(library.folderUri) { folderUri = it }
            copy(library.images) { cachedImages = it }
            copy(library.isScanning) { isScanning = it }
            copy(library.folderAccessLost) { folderAccessLost = it }
            copy(library.seen) { seenImageNames = it }
            copy(library.favorites) { favoriteNames = it }
            copy(library.trash) { trashNames = it }
            copy(switcher.queue) { shuffledQueue = it }
            viewModelScope.launch {
                library.folderUri.collectLatest { uri -> folderLabel = uri?.let { repository.getFolderLabel(it) } }
            }
            // The current image and its info change together, once the info has loaded, so the dashboard never
            // shows an image with another one's size and crossfades once per switch.
            viewModelScope.launch {
                switcher.current.collectLatest { current ->
                    val uri = current?.wallpaper?.uri
                    val info =
                        when (uri) {
                            null -> ImageInfo()
                            currentWallpaperUri -> currentImageInfo
                            else -> getImageInfo(uri)
                        }
                    currentWallpaperUri = uri
                    currentWallpaperName = current?.wallpaper?.name
                    currentWallpaperFlipped = current?.isFlipped ?: false
                    currentImageInfo = info
                }
            }

            viewModelScope.launch {
                libraryTabIndex = repository.getLibraryTabIndex().first()
                listsWithoutBadges = repository.getListsWithoutBadges().first()
                notchSettings = repository.getNotchSettings().first()
                refreshSystemStatus()
                // A big folder can take seconds to list. The switcher picks a first image if there's none yet.
                library.load()
            }
        }

        private fun <T> copy(
            flow: StateFlow<T>,
            set: (T) -> Unit,
        ) {
            viewModelScope.launch { flow.collect { set(it) } }
        }

        /** Rereads the system's wallpaper settings, which can change while the app is in the background. */
        fun refreshSystemStatus() {
            isEngineEnabled = systemWallpaper.isEngineActive()
            scrollingStatus = launcherScrolling.status()
            viewModelScope.launch {
                managesLockScreen = systemWallpaper.managesLockScreen()
            }
        }

        /** [onDone] gets whether it worked, or why not. */
        fun turnOnScrolling(onDone: (GrantResult) -> Unit) {
            viewModelScope.launch {
                onDone(launcherScrolling.turnOn())
                refreshSystemStatus()
            }
        }

        /** The system's live wallpaper picker, opened on our engine. */
        fun livePickerIntent() = systemWallpaper.livePickerIntent()

        fun updateFolderUri(uri: Uri) {
            viewModelScope.launch { library.setFolder(uri) }
        }

        fun nextWallpaper() {
            viewModelScope.launch { switcher.next() }
        }

        fun setWallpaper(
            request: SetImageRequest,
            name: String,
        ) {
            viewModelScope.launch { switcher.show(Wallpaper(request.uri, name), request.isFlipped) }
        }

        /** [onDone] gets whether the lock screen was set. */
        fun setLockScreenOnly(
            request: SetImageRequest,
            onDone: (Boolean) -> Unit,
        ) {
            viewModelScope.launch {
                onDone(systemWallpaper.setLockScreen(request))
                refreshSystemStatus()
            }
        }

        suspend fun getImageInfo(uri: Uri): ImageInfo = repository.getImageInfo(uri)

        fun toggleFavorite(name: String? = null) {
            val targetName = name ?: currentWallpaperName ?: return
            viewModelScope.launch { library.toggleFavorite(targetName) }
        }

        fun toggleTrash(name: String? = null) {
            val targetName = name ?: currentWallpaperName ?: return
            viewModelScope.launch { library.toggleTrash(targetName) }
        }

        /** Starts a new round: every image counts as not shown again. */
        fun resetSeen() {
            viewModelScope.launch { switcher.startNewRound() }
        }

        fun saveLibraryTabIndex(index: Int) {
            libraryTabIndex = index
            viewModelScope.launch {
                repository.saveLibraryTabIndex(index)
            }
        }

        fun setBadgesShown(
            list: String,
            shown: Boolean,
        ) {
            listsWithoutBadges = if (shown) listsWithoutBadges - list else listsWithoutBadges + list
            val lists = listsWithoutBadges
            viewModelScope.launch {
                repository.saveListsWithoutBadges(lists)
            }
        }

        fun updateAllImagesSortOption(option: SortOption) {
            allImagesSortOption = option
        }

        fun updateFavoritesSortOption(option: SortOption) {
            favoritesSortOption = option
        }

        fun updateHistorySortOption(option: SortOption) {
            historySortOption = option
        }

        fun updateTrashSortOption(option: SortOption) {
            trashSortOption = option
        }

        fun updateNotchSettings(settings: NotchSettings) {
            notchSettings = settings
            viewModelScope.launch {
                repository.updateNotchSettings(settings)
            }
        }
    }
