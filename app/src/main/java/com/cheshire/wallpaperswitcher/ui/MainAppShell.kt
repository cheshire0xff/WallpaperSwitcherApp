package com.cheshire.wallpaperswitcher.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FabPosition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cheshire.wallpaperswitcher.ui.components.AppTopBar
import com.cheshire.wallpaperswitcher.ui.screens.DashboardScreen
import com.cheshire.wallpaperswitcher.ui.screens.LibraryScreen
import com.cheshire.wallpaperswitcher.ui.screens.NotchSettingsScreen
import com.cheshire.wallpaperswitcher.ui.screens.SettingsScreen
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel

/**
 * Available screens in the app for navigation.
 */
enum class Screen(
    val title: String,
) {
    Dashboard("Wallpaper Switcher"),
    Library("Library"),
    Settings("Settings"),
    Notch("Notch Settings"),
    ;

    /** The screen that Back goes to, or null on the top-level screen. */
    fun parent(): Screen? =
        when (this) {
            Dashboard -> null
            Notch -> Settings
            else -> Dashboard
        }
}

@Composable
fun MainAppShell(viewModel: WallpaperViewModel) {
    val context = LocalContext.current
    var currentScreen by rememberSaveable { mutableStateOf(Screen.Dashboard) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.refreshSystemStatus()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Composed before the screens, so a screen's own BackHandler (the grid closing its search) wins.
    BackHandler(enabled = currentScreen.parent() != null) {
        currentScreen.parent()?.let { currentScreen = it }
    }

    val launcher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
                viewModel.updateFolderUri(uri)
            }
        }

    Scaffold(
        topBar = {
            // The Notch screen is a full-screen preview, and the Library's top bar is its search bar.
            if (currentScreen != Screen.Notch && currentScreen != Screen.Library) {
                AppTopBar(
                    currentScreen = currentScreen,
                    onOpenSettings = { currentScreen = Screen.Settings },
                    // Until a folder is chosen, the Library would be empty.
                    onOpenLibrary = if (viewModel.folderUri != null) ({ currentScreen = Screen.Library }) else null,
                    onBack = { currentScreen.parent()?.let { currentScreen = it } },
                )
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            if (currentScreen == Screen.Dashboard && viewModel.folderUri != null) {
                ExtendedFloatingActionButton(
                    onClick = {
                        if (!viewModel.isEngineEnabled) {
                            Toast
                                .makeText(
                                    context,
                                    "Please enable the engine first",
                                    Toast.LENGTH_SHORT,
                                ).show()
                        } else {
                            viewModel.nextWallpaper()
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(text = "Next Wallpaper")
                }
            }
        },
    ) { innerPadding ->
        val contentPadding =
            when (currentScreen) {
                Screen.Notch -> PaddingValues(0.dp)

                // It keeps clear of the status bar itself, so its search bar can scroll away under it.
                Screen.Library -> PaddingValues(bottom = innerPadding.calculateBottomPadding())

                else -> innerPadding
            }
        Box(modifier = Modifier.padding(contentPadding)) {
            AnimatedContent(
                targetState = currentScreen,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "screen",
            ) { screen ->
                NavigationHost(
                    currentScreen = screen,
                    viewModel = viewModel,
                    onSelectFolder = { launcher.launch(null) },
                    onOpenLivePicker = { context.startActivity(viewModel.livePickerIntent()) },
                    onNavigate = { currentScreen = it },
                )
            }
        }
    }
}

@Composable
fun NavigationHost(
    currentScreen: Screen,
    viewModel: WallpaperViewModel,
    onSelectFolder: () -> Unit,
    onOpenLivePicker: () -> Unit,
    onNavigate: (Screen) -> Unit,
) {
    when (currentScreen) {
        Screen.Dashboard -> {
            DashboardScreen(
                viewModel = viewModel,
                isEngineEnabled = viewModel.isEngineEnabled,
                onSelectFolder = onSelectFolder,
                onEnableEngine = onOpenLivePicker,
            )
        }

        Screen.Library -> {
            LibraryScreen(
                viewModel = viewModel,
                onBack = { onNavigate(Screen.Dashboard) },
            )
        }

        Screen.Settings -> {
            SettingsScreen(
                viewModel = viewModel,
                onSelectFolder = onSelectFolder,
                onOpenLivePicker = onOpenLivePicker,
                onOpenNotchSettings = { onNavigate(Screen.Notch) },
                onBack = { onNavigate(Screen.Dashboard) },
            )
        }

        Screen.Notch -> {
            NotchSettingsScreen(
                viewModel = viewModel,
                onBack = { onNavigate(Screen.Settings) },
            )
        }
    }
}
