package com.cheshire.wallpaperswitcher.domain

import android.net.Uri
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import com.cheshire.wallpaperswitcher.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The folder's images, and the lists of names: seen this round, favorites, and to remove.
 * The one owner of this state. Screens show it, and anything can change it, with or without a screen open.
 */
@Singleton
class WallpaperLibrary
    @Inject
    constructor(
        private val repository: WallpaperRepository,
        @param:ApplicationScope private val scope: CoroutineScope,
    ) {
        private val _folderUri = MutableStateFlow<Uri?>(null)
        val folderUri: StateFlow<Uri?> = _folderUri.asStateFlow()

        /** Oldest first, by the files' last-modified dates. */
        private val _images = MutableStateFlow<List<Wallpaper>>(emptyList())
        val images: StateFlow<List<Wallpaper>> = _images.asStateFlow()

        private val _isScanning = MutableStateFlow(false)
        val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

        /** The saved folder can't be opened (permission gone, or moved or renamed), so the list is empty. */
        private val _folderAccessLost = MutableStateFlow(false)
        val folderAccessLost: StateFlow<Boolean> = _folderAccessLost.asStateFlow()

        private val _seen = MutableStateFlow<Set<String>>(emptySet())
        val seen: StateFlow<Set<String>> = _seen.asStateFlow()

        private val _favorites = MutableStateFlow<Set<String>>(emptySet())
        val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

        private val _toRemove = MutableStateFlow<Set<String>>(emptySet())
        val toRemove: StateFlow<Set<String>> = _toRemove.asStateFlow()

        private val loadMutex = Mutex()
        private var loaded = false
        private val scanMutex = Mutex()

        // One lock per list, so two callers changing the same list can't lose each other's change.
        private val seenMutex = Mutex()
        private val favoritesMutex = Mutex()
        private val toRemoveMutex = Mutex()

        /** Runs [block] in the app's scope, so it finishes even if the caller, such as a screen, goes away. */
        private suspend fun <T> inAppScope(block: suspend () -> T): T = scope.async { block() }.await()

        /**
         * Reads the saved folder and lists the first time, then lists the folder's images. Each call lists them
         * again, so reopening the app finds images added since, or notices the folder was lost.
         */
        suspend fun load() =
            inAppScope {
                loadMutex.withLock {
                    if (loaded) return@withLock
                    _folderUri.value = repository.getFolderUri().first()
                    _seen.value = repository.getSeenImages()
                    _favorites.value = repository.getFavoriteImages()
                    _toRemove.value = repository.getToRemoveImages()
                    loaded = true
                }
                scanMutex.withLock { scan() }
            }

        /** Lists the folder's images again, or reuses the saved list if the folder hasn't changed since. */
        suspend fun refresh() = inAppScope { scanMutex.withLock { scan() } }

        suspend fun setFolder(uri: Uri) =
            inAppScope {
                _folderUri.value = uri
                _folderAccessLost.value = false
                repository.saveFolderUri(uri)
                scanMutex.withLock { scan() }
            }

        private suspend fun scan() {
            val uri = _folderUri.value ?: return
            _isScanning.value = true
            try {
                val cache = repository.loadCache()
                val currentModified = repository.getDirectoryLastModified(uri)
                val isCacheValid =
                    cache.folderUri == uri &&
                        cache.lastModified != null &&
                        currentModified == cache.lastModified &&
                        cache.images.isNotEmpty()
                val images = if (isCacheValid) cache.images else repository.refreshCache(uri)
                // Another folder was chosen meanwhile: its own scan will set the list.
                if (_folderUri.value != uri) return
                _images.value = images
                // Only when the list came back empty: a folder that lists its images isn't lost, even if
                // its provider doesn't report the folder's date.
                _folderAccessLost.value = images.isEmpty() && (!repository.hasFolderAccess(uri) || currentModified == null)
            } finally {
                _isScanning.value = false
            }
        }

        suspend fun toggleFavorite(name: String) =
            inAppScope {
                favoritesMutex.withLock {
                    val favorites = _favorites.value.toggled(name)
                    _favorites.value = favorites
                    repository.saveFavorites(favorites)
                }
            }

        suspend fun toggleToRemove(name: String) =
            inAppScope {
                toRemoveMutex.withLock {
                    val toRemove = _toRemove.value.toggled(name)
                    _toRemove.value = toRemove
                    repository.saveToRemoveImages(toRemove)
                }
            }

        suspend fun markSeen(name: String) =
            inAppScope {
                seenMutex.withLock {
                    if (name in _seen.value) return@withLock
                    val seen = _seen.value + name
                    _seen.value = seen
                    repository.saveSeenImages(seen)
                }
            }

        /** Returns once the empty history is saved, so a save that follows can't be overwritten by it. */
        suspend fun clearSeen() =
            inAppScope {
                seenMutex.withLock {
                    _seen.value = emptySet()
                    repository.saveSeenImages(emptySet())
                }
            }

        private fun Set<String>.toggled(name: String) = if (name in this) this - name else this + name
    }
