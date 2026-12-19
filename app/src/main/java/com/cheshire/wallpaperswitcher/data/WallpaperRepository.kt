package com.cheshire.wallpaperswitcher.data

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Log
import androidx.core.net.toUri
import androidx.core.util.readText
import androidx.core.util.tryWrite
import androidx.core.util.writeText
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.cheshire.wallpaperswitcher.service.ScrollingWallpaperService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "WallpaperRepository"

// v2 is sorted by date. The v1 file is deleted on the first load, so every install rebuilds its list once.
internal const val CACHE_FILE_NAME = "image_cache_v2.txt"
private const val OLD_CACHE_FILE_NAME = "image_cache.txt"
private const val SEEN_IMAGES_FILE = "seen_images.txt"
private const val FAVORITES_FILE = "favorites.txt"
private const val TO_REMOVE_FILE = "to_remove.txt"

data class CacheData(
    val folderUri: Uri? = null,
    val lastModified: Long? = null,
    val images: List<Pair<Uri, String>> = emptyList(),
)

data class NotchSettings(
    val enabled: Boolean = false,
    val color: Int = 0xFF000000.toInt(),
    val height: Int = 100,
    val cornerRadius: Int = 0,
)

@Singleton
class WallpaperRepository
    @Inject
    constructor(
        @param:ApplicationContext
        private val context: Context,
        private val dataStore: DataStore<Preferences>,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) {
        private object PreferenceKeys {
            val FOLDER_URI = stringPreferencesKey("folder_uri")
            val CURRENT_WALLPAPER_NAME = stringPreferencesKey("current_wallpaper_name")
            val CURRENT_WALLPAPER_URI = stringPreferencesKey("current_wallpaper_uri")
            val CURRENT_WALLPAPER_FLIPPED = booleanPreferencesKey("current_wallpaper_flipped")
            val LAST_LIBRARY_TAB = intPreferencesKey("last_library_tab")
            val NOTCH_ENABLED = booleanPreferencesKey("notch_enabled")
            val NOTCH_COLOR = intPreferencesKey("notch_color")
            val NOTCH_HEIGHT = intPreferencesKey("notch_height")
            val NOTCH_CORNER_RADIUS = intPreferencesKey("notch_corner_radius")
        }

        private val fileMutexes = ConcurrentHashMap<String, Mutex>()

        private fun mutexFor(fileName: String) = fileMutexes.computeIfAbsent(fileName) { Mutex() }

        /** Writes go to a new file that replaces the old one, so a crash mid-write keeps the old contents. */
        private fun atomicFile(fileName: String) = AtomicFile(File(baseDir, fileName))

        val baseDir: File
            get() =
                context.getExternalFilesDir("wallpapers") ?: context.externalCacheDir
                    ?: context.cacheDir

        fun getFolderUri(): Flow<Uri?> =
            dataStore.data
                .map { preferences -> preferences[PreferenceKeys.FOLDER_URI]?.toUri() }

        suspend fun saveFolderUri(uri: Uri) {
            dataStore.edit { preferences ->
                preferences[PreferenceKeys.FOLDER_URI] = uri.toString()
            }
        }

        suspend fun getSeenImages(): Set<String> = readSetFromFile(SEEN_IMAGES_FILE)

        suspend fun getFavoriteImages(): Set<String> = readSetFromFile(FAVORITES_FILE)

        suspend fun getToRemoveImages(): Set<String> = readSetFromFile(TO_REMOVE_FILE)

        fun getCurrentWallpaperName(): Flow<String?> =
            dataStore.data
                .map { preferences -> preferences[PreferenceKeys.CURRENT_WALLPAPER_NAME] }

        fun getCurrentWallpaperUri(): Flow<Uri?> =
            dataStore.data
                .map { preferences -> preferences[PreferenceKeys.CURRENT_WALLPAPER_URI]?.toUri() }

        /**
         * The current wallpaper and its flip, read from one DataStore snapshot so the two always match.
         * Emits null until a wallpaper has been chosen.
         */
        fun getCurrentWallpaper(): Flow<SetImageRequest?> =
            dataStore.data
                .map { preferences ->
                    preferences[PreferenceKeys.CURRENT_WALLPAPER_URI]?.let { uri ->
                        SetImageRequest(
                            uri = uri.toUri(),
                            isFlipped = preferences[PreferenceKeys.CURRENT_WALLPAPER_FLIPPED] ?: false,
                        )
                    }
                }

        fun isCurrentWallpaperFlipped(): Flow<Boolean> =
            dataStore.data
                .map { preferences -> preferences[PreferenceKeys.CURRENT_WALLPAPER_FLIPPED] ?: false }

        fun getLibraryTabIndex(): Flow<Int> =
            dataStore.data
                .map { preferences -> preferences[PreferenceKeys.LAST_LIBRARY_TAB] ?: 0 }

        suspend fun saveLibraryTabIndex(index: Int) {
            dataStore.edit { preferences ->
                preferences[PreferenceKeys.LAST_LIBRARY_TAB] = index
            }
        }

        fun getNotchSettings(): Flow<NotchSettings> =
            dataStore.data.map { prefs ->
                NotchSettings(
                    enabled = prefs[PreferenceKeys.NOTCH_ENABLED] ?: false,
                    color = prefs[PreferenceKeys.NOTCH_COLOR] ?: 0xFF000000.toInt(),
                    height = prefs[PreferenceKeys.NOTCH_HEIGHT] ?: 100,
                    cornerRadius = prefs[PreferenceKeys.NOTCH_CORNER_RADIUS] ?: 0,
                )
            }

        suspend fun updateNotchSettings(settings: NotchSettings) {
            dataStore.edit { prefs ->
                prefs[PreferenceKeys.NOTCH_ENABLED] = settings.enabled
                prefs[PreferenceKeys.NOTCH_COLOR] = settings.color
                prefs[PreferenceKeys.NOTCH_HEIGHT] = settings.height
                prefs[PreferenceKeys.NOTCH_CORNER_RADIUS] = settings.cornerRadius
            }
        }

        private suspend fun readSetFromFile(fileName: String): Set<String> =
            withContext(ioDispatcher) {
                mutexFor(fileName).withLock {
                    try {
                        atomicFile(fileName)
                            .readText()
                            .lines()
                            .filter { it.isNotBlank() }
                            .toSet()
                    } catch (e: Exception) {
                        if (e !is FileNotFoundException) Log.e(TAG, "Error reading $fileName: ${e.message}")
                        emptySet()
                    }
                }
            }

        private suspend fun saveSetToFile(
            fileName: String,
            set: Set<String>,
        ) = withContext(ioDispatcher) {
            mutexFor(fileName).withLock {
                try {
                    atomicFile(fileName).writeText(set.joinToString("\n"))
                } catch (e: Exception) {
                    Log.e(TAG, "Error saving $fileName: ${e.message}")
                }
            }
        }

        /** True while the app still holds the read permission it took when the folder was picked. */
        fun hasFolderAccess(uri: Uri): Boolean =
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }

        /** The folder's last-modified time, or null if the folder can't be opened. */
        suspend fun getDirectoryLastModified(uri: Uri): Long? =
            withContext(ioDispatcher) {
                try {
                    val documentId = DocumentsContract.getTreeDocumentId(uri)
                    val documentUri = DocumentsContract.buildDocumentUriUsingTree(uri, documentId)
                    context.contentResolver
                        .query(
                            documentUri,
                            arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                            null,
                            null,
                            null,
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getLong(0) else null
                        }
                } catch (e: Exception) {
                    Log.e(TAG, "Error getting last modified: ${e.message}")
                    null
                }
            }

        suspend fun loadCache(): CacheData =
            withContext(ioDispatcher) {
                mutexFor(CACHE_FILE_NAME).withLock {
                    var folderUri: Uri? = null
                    var lastModified: Long? = null
                    val list = mutableListOf<Pair<Uri, String>>()
                    try {
                        File(baseDir, OLD_CACHE_FILE_NAME).delete()
                        atomicFile(CACHE_FILE_NAME).openRead().bufferedReader().useLines { lines ->
                            lines.forEach { line ->
                                when {
                                    line.startsWith("# dir=") -> {
                                        folderUri = line.substring(6).toUri()
                                    }

                                    line.startsWith("# lastModified=") -> {
                                        lastModified = line.substring(15).toLongOrNull()
                                    }

                                    line.isNotBlank() && !line.startsWith("#") -> {
                                        val parts = line.split("|", limit = 2)
                                        if (parts.size == 2) {
                                            list.add(parts[0].toUri() to parts[1])
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e !is FileNotFoundException) Log.e(TAG, "Error loading cache: ${e.message}")
                    }
                    CacheData(folderUri, lastModified, list)
                }
            }

        /** Lists the folder's images, oldest first by last-modified date, and saves the list as the cache. */
        suspend fun refreshCache(uri: Uri): List<Pair<Uri, String>> =
            withContext(ioDispatcher) {
                var newList = emptyList<Pair<Uri, String>>()
                try {
                    val childrenUri =
                        DocumentsContract.buildChildDocumentsUriUsingTree(
                            uri,
                            DocumentsContract.getTreeDocumentId(uri),
                        )
                    val imageExtensions = listOf(".jpg", ".jpeg", ".png", ".webp", ".bmp", ".gif")

                    context.contentResolver
                        .query(
                            childrenUri,
                            arrayOf(
                                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                            ),
                            null,
                            null,
                            null,
                        )?.use { cursor ->
                            val idCol =
                                cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                            val nameCol =
                                cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                            val modifiedCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                            val found = mutableListOf<Pair<Long, Pair<Uri, String>>>()
                            while (cursor.moveToNext()) {
                                val name = cursor.getString(nameCol) ?: ""
                                if (imageExtensions.any { name.endsWith(it, ignoreCase = true) }) {
                                    val docId = cursor.getString(idCol)
                                    val modified =
                                        if (modifiedCol >= 0 && !cursor.isNull(modifiedCol)) cursor.getLong(modifiedCol) else 0L
                                    found.add(modified to (DocumentsContract.buildDocumentUriUsingTree(uri, docId) to name))
                                }
                            }
                            // The sort order the grid calls "Oldest First". Stable, so ties keep the provider's order.
                            newList = found.sortedBy { it.first }.map { it.second }
                        }

                    val currentModified = getDirectoryLastModified(uri)
                    saveCacheToFile(uri, currentModified, newList)
                } catch (e: Exception) {
                    Log.e(TAG, "Error refreshing cache: ${e.message}")
                }
                newList
            }

        private suspend fun saveCacheToFile(
            folderUri: Uri,
            lastModified: Long?,
            list: List<Pair<Uri, String>>,
        ) = withContext(ioDispatcher) {
            mutexFor(CACHE_FILE_NAME).withLock {
                try {
                    // tryWrite replaces the file only if the block finishes, and finishWrite closes the stream.
                    atomicFile(CACHE_FILE_NAME).tryWrite { stream ->
                        val writer = stream.bufferedWriter()
                        writer.write("# dir=$folderUri")
                        writer.newLine()
                        writer.write("# lastModified=${lastModified ?: 0}")
                        writer.newLine()
                        list.forEach { (uri, name) ->
                            writer.write("$uri|$name")
                            writer.newLine()
                        }
                        writer.flush()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error saving cache to file: ${e.message}")
                }
            }
        }

        suspend fun getImageResolution(uri: Uri): String =
            withContext(ioDispatcher) {
                var size = "Unknown"
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeStream(input, null, options)
                        size = "${options.outWidth}x${options.outHeight}"
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error getting image resolution: ${e.message}")
                }
                size
            }

        suspend fun getImageSize(uri: Uri): String =
            withContext(ioDispatcher) {
                var sizeMb = "0.0 MB"
                try {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (cursor.moveToFirst() && sizeIndex != -1) {
                            val sizeBytes = cursor.getLong(sizeIndex)
                            sizeMb =
                                String.format(Locale.US, "%.2f MB", sizeBytes.toDouble() / (1024 * 1024))
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error getting image size: ${e.message}")
                }
                sizeMb
            }

        suspend fun isManagingLockScreen(): Boolean =
            withContext(ioDispatcher) {
                val wm = WallpaperManager.getInstance(context)
                val packageName = context.packageName
                val serviceName = ScrollingWallpaperService::class.java.name

                // 1. Check if our service is explicitly set as a Live Wallpaper for either screen
                val systemInfo = wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) ?: wm.wallpaperInfo
                val lockInfo = wm.getWallpaperInfo(WallpaperManager.FLAG_LOCK)

                val isOurSystem =
                    systemInfo?.let { it.packageName == packageName && it.serviceName == serviceName }
                        ?: false
                val isOurLock =
                    lockInfo?.let { it.packageName == packageName && it.serviceName == serviceName }
                        ?: false

                // 2. Check if the lock screen is currently "Inheriting" from the system wallpaper.
                // getWallpaperId(FLAG_LOCK) returns -1 if no specific wallpaper (static or live) is set for the lock screen.
                val hasSeparateLockWallpaper = wm.getWallpaperId(WallpaperManager.FLAG_LOCK) >= 0

                // We manage the lock screen if:
                // - It's explicitly set to our Live Wallpaper service.
                // - OR it's inherited from the system screen AND our service is set on the system screen.
                isOurLock || (isOurSystem && !hasSeparateLockWallpaper)
            }

        suspend fun updateCurrentWallpaper(
            uri: Uri,
            name: String,
            isFlipped: Boolean = false,
        ) {
            dataStore.edit { preferences ->
                preferences[PreferenceKeys.CURRENT_WALLPAPER_URI] = uri.toString()
                preferences[PreferenceKeys.CURRENT_WALLPAPER_NAME] = name
                preferences[PreferenceKeys.CURRENT_WALLPAPER_FLIPPED] = isFlipped
            }
        }

        /** Sets the image as the lock screen wallpaper. Returns false if it couldn't be read or set. */
        suspend fun setLockScreen(request: SetImageRequest): Boolean =
            withContext(ioDispatcher) {
                try {
                    val wallpaperManager = WallpaperManager.getInstance(context)
                    context.contentResolver.openInputStream(request.uri)?.use { inputStream ->
                        // Both calls return 0 when the system refuses, for example under a device policy.
                        val id =
                            if (request.isFlipped) {
                                val original = BitmapFactory.decodeStream(inputStream) ?: return@use false
                                val matrix = Matrix().apply { postScale(-1f, 1f) }
                                val flipped =
                                    Bitmap.createBitmap(
                                        original,
                                        0,
                                        0,
                                        original.width,
                                        original.height,
                                        matrix,
                                        true,
                                    )
                                val id = wallpaperManager.setBitmap(flipped, null, true, WallpaperManager.FLAG_LOCK)
                                original.recycle()
                                if (flipped !== original) flipped.recycle()
                                id
                            } else {
                                wallpaperManager.setStream(inputStream, null, true, WallpaperManager.FLAG_LOCK)
                            }
                        id != 0
                    } ?: false
                } catch (e: Exception) {
                    Log.e(TAG, "Error setting lock screen: ${e.message}")
                    false
                }
            }

        suspend fun saveSeenImages(seenNames: Set<String>) {
            saveSetToFile(SEEN_IMAGES_FILE, seenNames)
        }

        suspend fun saveFavorites(favNames: Set<String>) {
            saveSetToFile(FAVORITES_FILE, favNames)
        }

        suspend fun saveToRemoveImages(names: Set<String>) {
            saveSetToFile(TO_REMOVE_FILE, names)
        }
    }
