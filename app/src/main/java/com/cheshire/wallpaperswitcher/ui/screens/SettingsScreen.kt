package com.cheshire.wallpaperswitcher.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cheshire.wallpaperswitcher.BuildConfig
import com.cheshire.wallpaperswitcher.data.GrantResult
import com.cheshire.wallpaperswitcher.data.ScrollingStatus
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel
import java.text.NumberFormat
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: WallpaperViewModel,
    onSelectFolder: () -> Unit,
    onOpenLivePicker: () -> Unit,
    onOpenNotchSettings: () -> Unit,
    onBack: () -> Unit,
) {
    var showNewRoundDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val versionName =
        remember(context) {
            try {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.7"
            } catch (e: Exception) {
                "1.7"
            }
        }
    val gitHash = BuildConfig.GIT_HASH

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
    ) {
        SectionHeader("Library")
        ListItem(
            onClick = onSelectFolder,
            overlineContent = { Text("Image folder") },
            supportingContent = {
                if (viewModel.folderUri != null) {
                    Column {
                        Text(
                            libraryStats(
                                images = viewModel.cachedImages.size,
                                notShown = viewModel.shuffledQueue.size,
                                favorites = viewModel.favoriteImages.size,
                                trash = viewModel.trashImages.size,
                            ),
                        )
                        // Saved names that match no file, after a rename or with another folder picked. Not while
                        // the folder is still being listed, or when it can't be opened, which a card already says.
                        if (!viewModel.isScanning && !viewModel.folderAccessLost) {
                            missingNames(
                                favorites = viewModel.favoriteNames.size - viewModel.favoriteImages.size,
                                trash = viewModel.trashNames.size - viewModel.trashImages.size,
                                shown = viewModel.seenImageNames.size - viewModel.historyImages.size,
                            )?.let { Text(it) }
                        }
                    }
                } else {
                    Text("Tap to choose one")
                }
            },
            leadingContent = { Icon(Icons.Default.Folder, contentDescription = null) },
        ) {
            Text(
                when {
                    viewModel.folderUri == null -> "No folder selected"
                    else -> viewModel.folderLabel ?: "Unknown folder"
                },
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        SectionHeader("Wallpaper")
        ListItem(
            onClick = { showNewRoundDialog = true },
            supportingContent = { Text("Every image counts as not shown again") },
            leadingContent = { Icon(Icons.Default.Refresh, contentDescription = null) },
        ) {
            Text("Start a new round")
        }
        ListItem(
            onClick = onOpenLivePicker,
            supportingContent = { Text("Set or restart the live wallpaper") },
            leadingContent = { Icon(Icons.Default.Wallpaper, contentDescription = null) },
        ) {
            Text("Live wallpaper picker")
        }
        viewModel.scrollingStatus?.let { status ->
            ListItem(
                onClick = {
                    viewModel.turnOnScrolling { result ->
                        Toast.makeText(context, scrollingMessage(result), Toast.LENGTH_LONG).show()
                    }
                },
                supportingContent = {
                    Text(
                        when (status) {
                            ScrollingStatus.OFF -> "Off, so wide images stay still. Tap to turn it on with Shizuku"
                            ScrollingStatus.ON -> "On, but the phone may turn it off. Tap to keep it on with Shizuku"
                            ScrollingStatus.KEPT_ON -> "On. The live wallpaper turns it back on if the phone turns it off"
                        },
                    )
                },
                leadingContent = { Icon(Icons.Default.SwapHoriz, contentDescription = null) },
            ) {
                Text("Scroll with the home screen")
            }
        }
        ListItem(
            onClick = onOpenNotchSettings,
            supportingContent = { Text("Configure virtual notch and colors") },
            leadingContent = { Icon(Icons.Default.Brush, contentDescription = null) },
        ) {
            Text("Notch Settings")
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        SectionHeader("About")
        ListItem(
            supportingContent = { Text("$versionName ($gitHash)") },
            leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
        ) {
            Text("Version")
        }
        ListItem(
            supportingContent = { Text(viewModel.appDataDir) },
            leadingContent = { Icon(Icons.Default.Storage, contentDescription = null) },
        ) {
            Text("App data folder")
        }
    }

    if (showNewRoundDialog) {
        AlertDialog(
            onDismissRequest = { showNewRoundDialog = false },
            title = { Text("Start a new round?") },
            text = { Text("Every image counts as not shown again, and the history is cleared.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resetSeen()
                        showNewRoundDialog = false
                    },
                ) {
                    Text("Start")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewRoundDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

private fun scrollingMessage(result: GrantResult): String =
    when (result) {
        GrantResult.GRANTED -> "Scrolling is on"
        GrantResult.NOT_RUNNING -> "Start Shizuku first, then try again"
        GrantResult.DENIED -> "Allow this app in Shizuku, then try again"
        GrantResult.REFUSED -> "Turn on USB debugging (Security settings) in Developer options first"
        GrantResult.FAILED -> "Couldn't turn it on. Restart Shizuku, then try again"
    }

/** The folder's counts in one line: "1,234 images · 210 not shown yet · 56 favorites · 7 in Trash". */
internal fun libraryStats(
    images: Int,
    notShown: Int,
    favorites: Int,
    trash: Int,
    locale: Locale = Locale.getDefault(),
): String {
    val number = NumberFormat.getIntegerInstance(locale)
    return listOf(
        number.count(images, "image", "images"),
        number.count(notShown, "not shown yet"),
        number.count(favorites, "favorite", "favorites"),
        number.count(trash, "in Trash"),
    ).joinToString(" · ")
}

/**
 * The names in the lists that match no image in the folder, as "Not in this folder: 3 favorites · 40 shown", or null
 * when every name matches. Only the lists with such names are named.
 */
internal fun missingNames(
    favorites: Int,
    trash: Int,
    shown: Int,
    locale: Locale = Locale.getDefault(),
): String? {
    val number = NumberFormat.getIntegerInstance(locale)
    val counts =
        listOfNotNull(
            number.count(favorites, "favorite", "favorites").takeIf { favorites > 0 },
            number.count(trash, "in Trash").takeIf { trash > 0 },
            number.count(shown, "shown").takeIf { shown > 0 },
        )
    return if (counts.isEmpty()) null else "Not in this folder: " + counts.joinToString(" · ")
}

/** "1,234 images", with non-breaking spaces, so a long line wraps between the counts, not inside one. */
private fun NumberFormat.count(
    n: Int,
    one: String,
    many: String = one,
) = "${format(n)} ${if (n == 1) one else many}".replace(' ', '\u00A0')

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}
