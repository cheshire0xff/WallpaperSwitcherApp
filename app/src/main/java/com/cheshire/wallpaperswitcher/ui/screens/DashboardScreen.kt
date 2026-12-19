package com.cheshire.wallpaperswitcher.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.ui.components.CurrentWallpaperCard
import com.cheshire.wallpaperswitcher.ui.components.EngineEnableCard
import com.cheshire.wallpaperswitcher.ui.components.EngineStatusSection
import com.cheshire.wallpaperswitcher.ui.components.EnlargedImageDialog
import com.cheshire.wallpaperswitcher.ui.components.FolderAccessLostCard
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel

/**
 * Main dashboard screen content.
 */
@Composable
fun DashboardScreen(
    modifier: Modifier = Modifier,
    viewModel: WallpaperViewModel,
    isEngineEnabled: Boolean,
    onSelectFolder: () -> Unit,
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Engine Status (Active label OR Enable Engine Card) at the top
        if (isEngineEnabled) {
            EngineStatusSection(
                managesLockScreen = viewModel.managesLockScreen,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (viewModel.folderUri == null) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Button(onClick = onSelectFolder) {
                    Text("Select Wallpaper Folder")
                }
            }
            return
        }
        if (viewModel.folderAccessLost) {
            FolderAccessLostCard(onSelectFolder = onSelectFolder)
        }
        if (isEngineEnabled) {
            CurrentWallpaperCard(
                name = viewModel.currentWallpaperName,
                uri = viewModel.currentWallpaperUri,
                info = viewModel.currentImageInfo,
                isFavorite = viewModel.currentWallpaperName in viewModel.favoriteNames,
                isToRemove = viewModel.currentWallpaperName in viewModel.toRemoveNames,
                isFlipped = viewModel.currentWallpaperFlipped,
                onToggleFavorite = { viewModel.toggleFavorite() },
                onToggleToRemove = { viewModel.toggleToRemove() },
                onClick = { showEnlarged = true },
            )
        } else {
            EngineEnableCard(
                context = LocalContext.current,
            )
        }

        // Extra space at bottom to prevent FAB overlap
        Spacer(modifier = Modifier.height(80.dp))
    }
}
