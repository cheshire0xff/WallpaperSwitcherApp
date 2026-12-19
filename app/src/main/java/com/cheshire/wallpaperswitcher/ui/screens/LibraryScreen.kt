package com.cheshire.wallpaperswitcher.ui.screens

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel

// The saved list index. History and Up Next share the Queue tab, with a switch between them.
private const val HISTORY = 3
private const val UP_NEXT = 4
private const val QUEUE_TAB = 3

@Composable
fun LibraryScreen(
    viewModel: WallpaperViewModel,
    onBack: () -> Unit,
) {
    val tabs = listOf("All", "Favorites", "Trash", "Queue")
    // Which list is shown: 0 to 2 are the first three tabs, then HISTORY or UP_NEXT.
    var selectedIndex by rememberSaveable { mutableIntStateOf(viewModel.libraryTabIndex.coerceIn(0, UP_NEXT)) }
    // The Queue tab opens on whichever of its two lists was shown last. Both survive rotation.
    var queueIndex by rememberSaveable { mutableIntStateOf(if (selectedIndex == HISTORY) HISTORY else UP_NEXT) }

    // The latest index for onDispose, which would otherwise see the value from the first composition.
    val currentIndex by rememberUpdatedState(selectedIndex)
    DisposableEffect(Unit) {
        onDispose {
            viewModel.saveLibraryTabIndex(currentIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        val selectedTab = minOf(selectedIndex, QUEUE_TAB)
        EvenTabRow(
            tabs = tabs,
            selectedTab = selectedTab,
            onSelect = { index -> selectedIndex = if (index == QUEUE_TAB) queueIndex else index },
            modifier = Modifier.padding(bottom = 16.dp),
        )

        val queueSwitch: @Composable () -> Unit = {
            QueueSwitch(
                showHistory = selectedIndex == HISTORY,
                onShowHistoryChange = {
                    selectedIndex = if (it) HISTORY else UP_NEXT
                    queueIndex = selectedIndex
                },
            )
        }

        when (selectedIndex) {
            0 -> {
                ImageGridScreen(
                    images = viewModel.allImagesSorted,
                    viewModel = viewModel,
                    onBack = onBack,
                    currentSortOption = viewModel.allImagesSortOption,
                    onSortOptionChange = { viewModel.updateAllImagesSortOption(it) },
                    initialHideTrash = true,
                )
            }

            1 -> {
                ImageGridScreen(
                    images = viewModel.favoriteImages,
                    viewModel = viewModel,
                    onBack = onBack,
                    currentSortOption = viewModel.favoritesSortOption,
                    onSortOptionChange = { viewModel.updateFavoritesSortOption(it) },
                    initialHideTrash = true,
                )
            }

            2 -> {
                ImageGridScreen(
                    images = viewModel.trashImages,
                    viewModel = viewModel,
                    onBack = onBack,
                    currentSortOption = viewModel.trashSortOption,
                    onSortOptionChange = { viewModel.updateTrashSortOption(it) },
                    showHideTrashOption = false,
                    initialHideTrash = false,
                )
            }

            HISTORY -> {
                ImageGridScreen(
                    images = viewModel.historyImages,
                    viewModel = viewModel,
                    onBack = onBack,
                    currentSortOption = viewModel.historySortOption,
                    onSortOptionChange = viewModel::updateHistorySortOption,
                    initialHideTrash = false,
                    header = queueSwitch,
                )
            }

            UP_NEXT -> {
                ImageGridScreen(
                    images = viewModel.shuffledQueue,
                    viewModel = viewModel,
                    onBack = onBack,
                    showSort = false,
                    showHideTrashOption = false,
                    header = queueSwitch,
                )
            }
        }
    }
}

/** Switches the Queue tab between the images still to come and the ones already shown. */
@Composable
private fun QueueSwitch(
    showHistory: Boolean,
    onShowHistoryChange: (Boolean) -> Unit,
) {
    SingleChoiceSegmentedButtonRow {
        SegmentedButton(
            selected = !showHistory,
            onClick = { onShowHistoryChange(false) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
        ) { Text("Up next") }
        SegmentedButton(
            selected = showHistory,
            onClick = { onShowHistoryChange(true) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
        ) { Text("History") }
    }
}

/**
 * Tabs that fill the width with the same gap between every pair of labels. Material's fixed tabs are all the
 * same width instead, which leaves a wide gap around "All" and a narrow one between "Favorites" and "Trash".
 * If the labels don't fit (a narrow screen or large text), the row scrolls.
 */
@Composable
private fun EvenTabRow(
    tabs: List<String>,
    selectedTab: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = MaterialTheme.typography.titleSmall
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textWidths =
        remember(tabs, style, density) {
            tabs.map {
                with(density) {
                    measurer
                        .measure(it, style, maxLines = 1)
                        .size.width
                        .toDp()
                }
            }
        }
    BoxWithConstraints(modifier = modifier) {
        // The space left over, shared out equally on both sides of every label. 1 dp spare against rounding.
        val spare = maxWidth - textWidths.fold(0.dp) { sum, width -> sum + width } - 1.dp
        val sidePadding = (spare / (2 * tabs.size)).coerceAtLeast(12.dp)
        PrimaryScrollableTabRow(
            selectedTabIndex = selectedTab,
            edgePadding = 0.dp,
            minTabWidth = 0.dp,
            indicator = {
                TabRowDefaults.PrimaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(selectedTab, matchContentSize = true),
                    width = textWidths[selectedTab],
                )
            },
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { onSelect(index) },
                    modifier = Modifier.height(48.dp),
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Text(
                        text = title,
                        style = style,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = sidePadding),
                    )
                }
            }
        }
    }
}
