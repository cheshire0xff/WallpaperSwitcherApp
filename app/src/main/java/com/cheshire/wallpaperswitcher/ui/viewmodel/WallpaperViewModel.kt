package com.cheshire.wallpaperswitcher.ui.viewmodel

import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cheshire.wallpaperswitcher.data.ImageInfo
import com.cheshire.wallpaperswitcher.data.NotchSettings
import com.cheshire.wallpaperswitcher.data.SetImageRequest
import com.cheshire.wallpaperswitcher.data.SystemWallpaper
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import dagger.hilt.android.lifecycle.HiltViewModel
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
    ) : ViewModel() {
        val appDataDir: String = repository.baseDir.absolutePath

        var folderUri by mutableStateOf<Uri?>(null)
            private set
        var cachedImages by mutableStateOf<List<Wallpaper>>(emptyList())
            private set
        var isCaching by mutableStateOf(false)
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
        var toRemoveNames by mutableStateOf<Set<String>>(emptySet())
            private set

        /** Whether our engine is the live wallpaper. Read at once, so the "Engine disabled" card doesn't flash. */
        var isEngineEnabled by mutableStateOf(systemWallpaper.isEngineActive())
            private set
        var managesLockScreen by mutableStateOf(false)
            private set

        var libraryTabIndex by mutableIntStateOf(0)
            private set

        var allImagesSortOption by mutableStateOf(SortOption.TIME_ADDED_DESC)
            private set
        var favoritesSortOption by mutableStateOf(SortOption.TIME_ADDED_DESC)
            private set
        var historySortOption by mutableStateOf(SortOption.TIME_ADDED_DESC)
            private set
        var toRemoveSortOption by mutableStateOf(SortOption.TIME_ADDED_DESC)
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

        val toRemoveImages by derivedStateOf {
            toRemoveNames.mapNotNull { imageMap[it] }.applySort(toRemoveSortOption)
        }

        // Exposed for the images screen
        var shuffledQueue by mutableStateOf<List<Wallpaper>>(emptyList())
            private set

        // Manages the shuffling and non-repeating queue logic
        private val playlist = WallpaperPlaylist()

        init {
            viewModelScope.launch {
                folderUri = repository.getFolderUri().first()
                currentWallpaperName = repository.getCurrentWallpaperName().first()
                currentWallpaperUri = repository.getCurrentWallpaperUri().first()
                currentWallpaperFlipped = repository.isCurrentWallpaperFlipped().first()
                seenImageNames = repository.getSeenImages()
                favoriteNames = repository.getFavoriteImages()
                toRemoveNames = repository.getToRemoveImages()
                libraryTabIndex = repository.getLibraryTabIndex().first()
                notchSettings = repository.getNotchSettings().first()

                folderUri?.let { refreshCache() }
                currentWallpaperUri?.let { updateImageInfo(it) }
                refreshSystemStatus()
            }
        }

        /** Rereads the system's wallpaper settings, which can change while the app is in the background. */
        fun refreshSystemStatus() {
            isEngineEnabled = systemWallpaper.isEngineActive()
            viewModelScope.launch {
                managesLockScreen = systemWallpaper.managesLockScreen()
            }
        }

        /** The system's live wallpaper picker, opened on our engine. */
        fun livePickerIntent() = systemWallpaper.livePickerIntent()

        fun updateFolderUri(uri: Uri) {
            folderUri = uri
            folderAccessLost = false
            viewModelScope.launch {
                repository.saveFolderUri(uri)
                refreshCache()
            }
        }

        private fun refreshCache() {
            val uri = folderUri ?: return
            viewModelScope.launch {
                isCaching = true
                val cache = repository.loadCache()
                val currentModified = repository.getDirectoryLastModified(uri)

                val isCacheValid =
                    cache.folderUri != null &&
                        cache.folderUri == uri &&
                        cache.lastModified != null &&
                        currentModified != null &&
                        currentModified == cache.lastModified &&
                        cache.images.isNotEmpty()

                cachedImages =
                    if (isCacheValid) {
                        cache.images
                    } else {
                        repository.refreshCache(uri)
                    }
                // Only when the list came back empty: a folder that lists its images isn't lost, even if
                // its provider doesn't report the folder's date.
                folderAccessLost =
                    cachedImages.isEmpty() && (!repository.hasFolderAccess(uri) || currentModified == null)

                // Sync the playlist with the new image list and current history
                playlist.updateData(cachedImages, seenImageNames, toRemoveNames)
                shuffledQueue = playlist.getQueue()

                if (currentWallpaperUri == null && cachedImages.isNotEmpty()) {
                    setInitialWallpaper()
                }
                isCaching = false
            }
        }

        private suspend fun setInitialWallpaper() {
            val wallpaper = playlist.getNext() ?: return
            shuffledQueue = playlist.getQueue()
            currentWallpaperUri = wallpaper.uri
            currentWallpaperName = wallpaper.name
            currentWallpaperFlipped = false

            markAsSeen(wallpaper.name)
            repository.updateCurrentWallpaper(wallpaper.uri, wallpaper.name, false)
            updateImageInfo(wallpaper.uri)
        }

        fun nextWallpaper() {
            if (cachedImages.isEmpty()) return
            viewModelScope.launch {
                val wallpaper =
                    playlist.getNext() ?: run {
                        clearSeen()
                        playlist.getNext() ?: return@launch
                    }
                markAsSeen(wallpaper.name)
                repository.updateCurrentWallpaper(wallpaper.uri, wallpaper.name, false)
                updateImageInfo(wallpaper.uri)
                shuffledQueue = playlist.getQueue()
                currentWallpaperUri = wallpaper.uri
                currentWallpaperName = wallpaper.name
                currentWallpaperFlipped = false
            }
        }

        fun setWallpaper(
            request: SetImageRequest,
            name: String,
        ) {
            viewModelScope.launch {
                currentWallpaperUri = request.uri
                currentWallpaperName = name
                currentWallpaperFlipped = request.isFlipped

                markAsSeen(name)
                repository.updateCurrentWallpaper(request.uri, name, request.isFlipped)
                updateImageInfo(request.uri)

                // Remove from queue if it was there
                playlist.removeFromQueue(request.uri)
                shuffledQueue = playlist.getQueue()
            }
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

        private suspend fun updateImageInfo(uri: Uri) {
            currentImageInfo = getImageInfo(uri)
        }

        suspend fun getImageInfo(uri: Uri): ImageInfo = repository.getImageInfo(uri)

        private suspend fun markAsSeen(name: String) {
            if (name !in seenImageNames) {
                val newSeen = seenImageNames + name
                seenImageNames = newSeen
                repository.saveSeenImages(newSeen)
                playlist.updateSeenHistory(newSeen)
            }
        }

        fun toggleFavorite(name: String? = null) {
            val targetName = name ?: currentWallpaperName ?: return
            val newFavorites =
                if (targetName in favoriteNames) {
                    favoriteNames - targetName
                } else {
                    favoriteNames + targetName
                }
            favoriteNames = newFavorites
            viewModelScope.launch {
                repository.saveFavorites(newFavorites)
            }
        }

        fun toggleToRemove(name: String? = null) {
            val targetName = name ?: currentWallpaperName ?: return
            val newToRemove =
                if (targetName in toRemoveNames) {
                    toRemoveNames - targetName
                } else {
                    toRemoveNames + targetName
                }
            toRemoveNames = newToRemove
            viewModelScope.launch {
                repository.saveToRemoveImages(newToRemove)
            }
            playlist.updateToRemoveNames(newToRemove)
            shuffledQueue = playlist.getQueue()
        }

        fun resetSeen() {
            viewModelScope.launch { clearSeen() }
        }

        /** Suspends until the empty history is saved, so a save that follows can't be overwritten by it. */
        private suspend fun clearSeen() {
            seenImageNames = emptySet()
            playlist.updateSeenHistory(emptySet())
            shuffledQueue = playlist.getQueue()
            repository.saveSeenImages(emptySet())
        }

        fun saveLibraryTabIndex(index: Int) {
            libraryTabIndex = index
            viewModelScope.launch {
                repository.saveLibraryTabIndex(index)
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

        fun updateToRemoveSortOption(option: SortOption) {
            toRemoveSortOption = option
        }

        fun updateNotchSettings(settings: NotchSettings) {
            notchSettings = settings
            viewModelScope.launch {
                repository.updateNotchSettings(settings)
            }
        }
    }

/**
 * Internal helper class that manages a shuffled queue of images.
 * It automatically regens the queue when empty based on the unseen subset.
 */
private class WallpaperPlaylist {
    private var allImages: List<Wallpaper> = emptyList()
    private var seenNames: Set<String> = emptySet()
    private var toRemoveNames: Set<String> = emptySet()
    private val queue = mutableListOf<Wallpaper>()

    /**
     * Updates the master list and history, and regenerates the queue.
     */
    fun updateData(
        all: List<Wallpaper>,
        seen: Set<String>,
        toRemove: Set<String>,
    ) {
        allImages = all
        seenNames = seen
        toRemoveNames = toRemove
        regenerateQueue()
    }

    /**
     * Updates the history set. If the history is cleared, regens the queue immediately.
     */
    fun updateSeenHistory(seen: Set<String>) {
        seenNames = seen
        if (seen.isEmpty()) regenerateQueue()
    }

    fun updateToRemoveNames(toRemove: Set<String>) {
        toRemoveNames = toRemove
        // Remove any newly added 'toRemove' items from the active queue
        queue.removeAll { it.name in toRemoveNames }
    }

    private fun regenerateQueue() {
        queue.clear()
        queue.addAll(allImages.filter { it.name !in seenNames && it.name !in toRemoveNames }.shuffled())
    }

    /**
     * Returns the next image from the shuffled queue.
     * If the queue is empty, it attempts to regenerate from unseen images.
     * Returns null only if NO unseen images exist.
     */
    fun getNext(): Wallpaper? {
        if (queue.isEmpty()) {
            regenerateQueue()
        }
        return if (queue.isNotEmpty()) queue.removeAt(0) else null
    }

    fun getQueue(): List<Wallpaper> = queue.toList()

    fun removeFromQueue(uri: Uri) {
        queue.removeAll { it.uri == uri }
    }
}
