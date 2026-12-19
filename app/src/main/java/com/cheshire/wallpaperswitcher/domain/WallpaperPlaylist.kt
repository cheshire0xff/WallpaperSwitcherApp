package com.cheshire.wallpaperswitcher.domain

import android.net.Uri
import com.cheshire.wallpaperswitcher.data.Wallpaper

/**
 * Internal helper class that manages a shuffled queue of images.
 * It automatically regens the queue when empty based on the unseen subset.
 */
internal class WallpaperPlaylist {
    private var allImages: List<Wallpaper> = emptyList()
    private var seenNames: Set<String> = emptySet()
    private var trashNames: Set<String> = emptySet()
    private val queue = mutableListOf<Wallpaper>()

    /**
     * Updates the master list and history, and regenerates the queue.
     */
    fun updateData(
        all: List<Wallpaper>,
        seen: Set<String>,
        trash: Set<String>,
    ) {
        allImages = all
        seenNames = seen
        trashNames = trash
        regenerateQueue()
    }

    /**
     * Updates the history set. If the history is cleared, regens the queue immediately.
     */
    fun updateSeenHistory(seen: Set<String>) {
        seenNames = seen
        if (seen.isEmpty()) regenerateQueue()
    }

    fun updateTrashNames(trash: Set<String>) {
        trashNames = trash
        // Images just moved to Trash leave the queue.
        queue.removeAll { it.name in trashNames }
    }

    private fun regenerateQueue() {
        queue.clear()
        queue.addAll(allImages.filter { it.name !in seenNames && it.name !in trashNames }.shuffled())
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
