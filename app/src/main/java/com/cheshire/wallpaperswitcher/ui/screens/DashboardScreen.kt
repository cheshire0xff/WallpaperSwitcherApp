package com.cheshire.wallpaperswitcher.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.ui.components.ActionBar
import com.cheshire.wallpaperswitcher.ui.components.ActionBarButton
import com.cheshire.wallpaperswitcher.ui.components.ActionToggle
import com.cheshire.wallpaperswitcher.ui.components.CurrentWallpaperCard
import com.cheshire.wallpaperswitcher.ui.components.EngineEnableCard
import com.cheshire.wallpaperswitcher.ui.components.EngineStatusSection
import com.cheshire.wallpaperswitcher.ui.components.EnlargedImageDialog
import com.cheshire.wallpaperswitcher.ui.components.FolderAccessLostCard
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel

/** Home: the current wallpaper as big as it fits, and the action bar under it. It doesn't scroll. */
@Composable
fun DashboardScreen(
    viewModel: WallpaperViewModel,
    isEngineEnabled: Boolean,
    onSelectFolder: () -> Unit,
    onEnableEngine: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showEnlarged by remember { mutableStateOf(false) }

    if (showEnlarged) {
        val uri = viewModel.currentWallpaperUri
        val name = viewModel.currentWallpaperName
        if (uri != null && name != null) {
            EnlargedImageDialog(
                wallpaper = Wallpaper(uri, name),
                viewModel = viewModel,
                onDismiss = { showEnlarged = false },
                onSetWallpaper = { request ->
                    viewModel.setWallpaper(request, name)
                    showEnlarged = false
                },
            )
        }
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (isEngineEnabled) {
            EngineStatusSection(managesLockScreen = viewModel.managesLockScreen)
        }

        if (viewModel.folderUri == null) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Button(onClick = onSelectFolder) {
                    Text("Select Wallpaper Folder")
                }
            }
            return
        }
        if (viewModel.folderAccessLost) {
            FolderAccessLostCard(onSelectFolder = onSelectFolder)
        }

        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            CurrentWallpaperCard(
                name = viewModel.currentWallpaperName,
                uri = viewModel.currentWallpaperUri,
                info = viewModel.currentImageInfo,
                isFlipped = viewModel.currentWallpaperFlipped,
                onClick = { showEnlarged = true },
                modifier = Modifier.fillMaxSize(),
                dimmed = !isEngineEnabled,
            )
            if (!isEngineEnabled) {
                EngineEnableCard(onEnable = onEnableEngine)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        val name = viewModel.currentWallpaperName
        ActionBar {
            ActionToggle(
                checked = name in viewModel.trashNames,
                onCheckedChange = { viewModel.toggleTrash() },
                icon = Icons.Outlined.Delete,
                checkedIcon = Icons.Filled.Delete,
                contentDescription = "Trash",
                checkedContainerColor = MaterialTheme.colorScheme.errorContainer,
            )
            Spacer(modifier = Modifier.weight(1f))
            ActionToggle(
                checked = name in viewModel.favoriteNames,
                onCheckedChange = { viewModel.toggleFavorite() },
                icon = Icons.Outlined.FavoriteBorder,
                checkedIcon = Icons.Filled.Favorite,
                contentDescription = "Favorite",
                checkedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
            )
            Spacer(modifier = Modifier.weight(1f))
            // With the engine off, Next waits: the card above asks to turn the engine on first.
            ActionBarButton(
                text = "Next",
                icon = Icons.AutoMirrored.Filled.ArrowForward,
                onClick = { viewModel.nextWallpaper() },
                enabled = isEngineEnabled,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}
