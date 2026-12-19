package com.cheshire.wallpaperswitcher.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.cheshire.wallpaperswitcher.data.Wallpaper
import com.cheshire.wallpaperswitcher.ui.viewmodel.SortOption
import com.cheshire.wallpaperswitcher.ui.viewmodel.WallpaperViewModel
import kotlinx.coroutines.launch

// The saved list index. History and Up Next share the Queue tab, with a switch between them.
private const val HISTORY = 3
private const val UP_NEXT = 4
private const val QUEUE_TAB = 3

/** One of the Library's lists, and how its grid behaves. */
private class LibraryList(
    // Saved with the settings that are kept for each list: don't rename.
    val key: String,
    val images: List<Wallpaper>,
    val emptyText: String,
    // Null for a list with a fixed order (Up next).
    val sortOption: SortOption? = null,
    val onSortOptionChange: (SortOption) -> Unit = {},
    val showHideTrashOption: Boolean = true,
    val initialHideTrash: Boolean = true,
)

@OptIn(ExperimentalMaterial3Api::class)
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

    val list =
        when (selectedIndex) {
            0 -> {
                LibraryList(
                    key = "all",
                    images = viewModel.allImagesSorted,
                    emptyText = "No images in this folder.",
                    sortOption = viewModel.allImagesSortOption,
                    onSortOptionChange = viewModel::updateAllImagesSortOption,
                )
            }

            1 -> {
                LibraryList(
                    key = "favorites",
                    images = viewModel.favoriteImages,
                    emptyText = "No favorites yet. Tap \u2665 on an image to add it.",
                    sortOption = viewModel.favoritesSortOption,
                    onSortOptionChange = viewModel::updateFavoritesSortOption,
                )
            }

            2 -> {
                LibraryList(
                    key = "trash",
                    images = viewModel.trashImages,
                    emptyText = "Trash is empty.",
                    sortOption = viewModel.trashSortOption,
                    onSortOptionChange = viewModel::updateTrashSortOption,
                    showHideTrashOption = false,
                    initialHideTrash = false,
                )
            }

            HISTORY -> {
                LibraryList(
                    key = "history",
                    images = viewModel.historyImages,
                    emptyText = "Nothing shown yet.",
                    sortOption = viewModel.historySortOption,
                    onSortOptionChange = viewModel::updateHistorySortOption,
                    initialHideTrash = false,
                )
            }

            else -> {
                LibraryList(
                    key = "up_next",
                    images = viewModel.shuffledQueue,
                    emptyText = "Every image has been shown. Next starts a new round.",
                    showHideTrashOption = false,
                )
            }
        }

    val showBadges = list.key !in viewModel.listsWithoutBadges

    val queryState = rememberTextFieldState()
    val query = queryState.text.toString()
    val searchedImages =
        remember(list.images, query) {
            if (query.isBlank()) list.images else list.images.filter { it.name.contains(query.trim(), ignoreCase = true) }
        }
    val searchBarState = rememberSearchBarState()
    val scrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
    val scope = rememberCoroutineScope()
    // The list the viewer pages through, and where it opened.
    var viewerPages by remember { mutableStateOf<Pair<List<Wallpaper>, Int>?>(null) }

    // A search left in the bar is cleared before Back leaves the Library. The open drop-down handles Back itself.
    BackHandler(enabled = query.isNotEmpty()) { queryState.clearText() }

    val inputField: @Composable () -> Unit = {
        SearchInputField(
            queryState = queryState,
            searchBarState = searchBarState,
            onCollapse = { scope.launch { searchBarState.animateToCollapsed() } },
        )
    }

    // The column keeps clear of the status bar, so the tabs stop below it when the search bar scrolls away.
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        AppBarWithSearch(
            state = searchBarState,
            inputField = inputField,
            scrollBehavior = scrollBehavior,
            windowInsets = WindowInsets(0.dp),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                ListMenuButton(
                    currentSortOption = list.sortOption,
                    onSortOptionChange = list.onSortOptionChange,
                    showBadges = showBadges,
                    onShowBadgesChange = { viewModel.setBadgesShown(list.key, it) },
                )
            },
        )
        // The drop-down: the names that match, with small thumbnails.
        ExpandedFullScreenSearchBar(state = searchBarState, inputField = inputField) {
            SearchResults(
                images = searchedImages,
                onImageClick = { index ->
                    viewerPages = searchedImages to index
                    scope.launch { searchBarState.animateToCollapsed() }
                },
            )
        }

        EvenTabRow(
            tabs = tabs,
            selectedTab = minOf(selectedIndex, QUEUE_TAB),
            onSelect = { index -> selectedIndex = if (index == QUEUE_TAB) queueIndex else index },
            modifier = Modifier.padding(bottom = 8.dp),
        )

        // Each list keeps its own scroll position and chip while it's shown, and starts fresh when you come back.
        key(selectedIndex) {
            ImageGridScreen(
                images = searchedImages,
                viewModel = viewModel,
                emptyText = list.emptyText,
                query = query,
                sortOption = list.sortOption,
                showBadges = showBadges,
                onImageClick = { images, index -> viewerPages = images to index },
                showHideTrashOption = list.showHideTrashOption,
                initialHideTrash = list.initialHideTrash,
                header =
                    if (selectedIndex >= QUEUE_TAB) {
                        {
                            QueueSwitch(
                                showHistory = selectedIndex == HISTORY,
                                onShowHistoryChange = {
                                    selectedIndex = if (it) HISTORY else UP_NEXT
                                    queueIndex = selectedIndex
                                },
                            )
                        }
                    } else {
                        null
                    },
            )
        }
    }

    viewerPages?.let { (images, startIndex) ->
        WallpaperViewer(
            viewModel = viewModel,
            images = images,
            startIndex = startIndex,
            onDismiss = { viewerPages = null },
            onWallpaperSet = {
                viewerPages = null
                onBack()
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchInputField(
    queryState: TextFieldState,
    searchBarState: SearchBarState,
    onCollapse: () -> Unit,
) {
    val expanded = searchBarState.currentValue == SearchBarValue.Expanded
    SearchBarDefaults.InputField(
        textFieldState = queryState,
        searchBarState = searchBarState,
        onSearch = { onCollapse() },
        placeholder = { Text("Search names") },
        leadingIcon = {
            if (expanded) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search")
                }
            } else {
                Icon(Icons.Default.Search, contentDescription = null)
            }
        },
        trailingIcon = {
            if (queryState.text.isNotEmpty()) {
                IconButton(onClick = { queryState.clearText() }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                }
            }
        },
    )
}

/** The names that match the search, with small thumbnails. */
@Composable
private fun SearchResults(
    images: List<Wallpaper>,
    onImageClick: (Int) -> Unit,
) {
    val context = LocalContext.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(images, key = { _, image -> image.name }) { index, image ->
            ListItem(
                onClick = { onImageClick(index) },
                leadingContent = {
                    AsyncImage(
                        model =
                            remember(image.uri) {
                                ImageRequest
                                    .Builder(context)
                                    .data(image.uri)
                                    .size(100, 100)
                                    .precision(Precision.INEXACT)
                                    .build()
                            },
                        contentDescription = null,
                        modifier =
                            Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop,
                    )
                },
            ) {
                Text(image.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
