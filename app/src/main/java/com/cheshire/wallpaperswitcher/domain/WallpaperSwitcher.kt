package com.cheshire.wallpaperswitcher.domain

import com.cheshire.wallpaperswitcher.data.CurrentWallpaper
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.data.WallpaperRepository
import com.cheshire.wallpaperswitcher.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Switches the wallpaper: the shuffled queue of images not shown yet this round, Next, showing a chosen image,
 * and starting a new round. It doesn't need a screen, so a background trigger can use it too.
 *
 * A switch only writes the current wallpaper to DataStore. The engine follows it from there.
 */
@Singleton
class WallpaperSwitcher
    @Inject
    constructor(
        private val library: WallpaperLibrary,
        private val repository: WallpaperRepository,
        @param:ApplicationScope private val scope: CoroutineScope,
    ) {
        private val playlist = WallpaperPlaylist()

        // One switch at a time, so a tap and a background switch can't take the same image.
        private val mutex = Mutex()

        private val _queue = MutableStateFlow<List<Wallpaper>>(emptyList())

        /** The images not shown yet this round, in the order Next will show them. */
        val queue: StateFlow<List<Wallpaper>> = _queue.asStateFlow()

        /** The current wallpaper, as saved. It also shows a switch made somewhere else. Null until one is chosen. */
        val current: StateFlow<CurrentWallpaper?> =
            repository
                .getCurrentWallpaperState()
                .distinctUntilChanged()
                .stateIn(scope, SharingStarted.Eagerly, null)

        init {
            // Keep the queue in step with the library.
            scope.launch {
                library.images.collect { images ->
                    mutex.withLock {
                        playlist.updateData(images, library.seen.value, library.toRemove.value)
                        publishQueue()
                        // A folder was just chosen and nothing is shown yet: start with its first image.
                        if (images.isNotEmpty() && repository.getCurrentWallpaperState().first() == null) {
                            playlist.getNext()?.let { showLocked(it, flipped = false) }
                        }
                    }
                }
            }
            scope.launch {
                library.toRemove.collect { toRemove ->
                    mutex.withLock {
                        playlist.updateToRemoveNames(toRemove)
                        publishQueue()
                    }
                }
            }
        }

        /** Runs [block] in the app's scope, one switch at a time, so it finishes even if its caller goes away. */
        private suspend fun <T> switching(block: suspend () -> T): T = scope.async { mutex.withLock { block() } }.await()

        /**
         * Shows the next image from the queue. When the round is over, starts a new one first.
         * Returns the image, or null if there's nothing to show.
         */
        suspend fun next(): Wallpaper? =
            switching {
                if (library.images.value.isEmpty()) return@switching null
                val wallpaper =
                    playlist.getNext() ?: run {
                        // The empty history is saved before the next image is added to it, so it can't
                        // overwrite that image (commit 5db1342).
                        clearSeenLocked()
                        playlist.getNext() ?: return@switching null
                    }
                showLocked(wallpaper, flipped = false)
                wallpaper
            }

        /** Shows [wallpaper], chosen by hand, and takes it out of the queue. */
        suspend fun show(
            wallpaper: Wallpaper,
            flipped: Boolean,
        ) = switching {
            showLocked(wallpaper, flipped)
            playlist.removeFromQueue(wallpaper.uri)
            publishQueue()
        }

        /** Starts a new round: every image counts as not shown again. */
        suspend fun startNewRound() = switching { clearSeenLocked() }

        private suspend fun showLocked(
            wallpaper: Wallpaper,
            flipped: Boolean,
        ) {
            library.markSeen(wallpaper.name)
            playlist.updateSeenHistory(library.seen.value)
            repository.updateCurrentWallpaper(wallpaper.uri, wallpaper.name, flipped)
            publishQueue()
        }

        private suspend fun clearSeenLocked() {
            library.clearSeen()
            playlist.updateSeenHistory(emptySet())
            publishQueue()
        }

        private fun publishQueue() {
            _queue.value = playlist.getQueue()
        }
    }
