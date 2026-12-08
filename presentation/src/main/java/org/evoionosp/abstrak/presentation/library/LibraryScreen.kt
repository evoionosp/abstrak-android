package org.evoionosp.abstrak.presentation.library
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.button.TonalCircleIconButton
import org.evoionosp.abstrak.presentation.designsystem.component.header.SectionHeader
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing
import org.evoionosp.abstrak.presentation.home.CatalogEffects
import org.evoionosp.abstrak.presentation.home.HomeUiState
import org.evoionosp.abstrak.presentation.home.HomeViewModel
import org.evoionosp.abstrak.presentation.library.components.LibraryPicker
import org.evoionosp.abstrak.presentation.library.components.LibraryStats
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookCardPlaceholder
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookGridCard
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookListCard
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookRowPlaceholder
import org.evoionosp.abstrak.presentation.ui.catalog.CardSubtitle
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogEmptyState
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogPlaceholderDefaults
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryNotSynced
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryShelves
import org.evoionosp.abstrak.presentation.ui.catalog.LinePlaceholder
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.RootHeader
import org.evoionosp.abstrak.presentation.ui.catalog.RootScreenSurface
import org.evoionosp.abstrak.presentation.ui.catalog.rememberCatalogBookClick
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncPill
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncSheet
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.evoionosp.abstrak.presentation.ui.sync.librarySyncStatusModel
import org.evoionosp.abstrak.presentation.ui.time.rememberCurrentTimeMillis

private val ItemGap = 12.dp
private val SectionTopPadding = 12.dp

/** A screenful of placeholders on the tallest phone. */
private const val PLACEHOLDER_BOOKS = 12

@Composable
fun LibraryRoute(
    onOpenProfile: () -> Unit,
    onSessionExpired: () -> Unit,
    onOpenAudiobook: (AudiobookUiModel) -> Unit,
    bottomBarPadding: Dp,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var isGridView by rememberSaveable { mutableStateOf(true) }
    CatalogEffects(viewModel = viewModel, onSessionExpired = onSessionExpired)
    LibraryScreen(
        state = state,
        isGridView = isGridView,
        bottomBarPadding = bottomBarPadding,
        nowMillis = rememberCurrentTimeMillis(),
        onRefresh = viewModel::refresh,
        onLibrarySelected = viewModel::onLibrarySelected,
        onToggleLayout = { isGridView = !isGridView },
        onOfflineModeChange = viewModel::setOfflineMode,
        onOpenProfile = onOpenProfile,
        onOpenAudiobook = rememberCatalogBookClick(onOpenAudiobook),
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryScreen(
    state: HomeUiState,
    isGridView: Boolean,
    bottomBarPadding: Dp,
    nowMillis: Long,
    onRefresh: () -> Unit,
    onLibrarySelected: (String) -> Unit,
    onToggleLayout: () -> Unit,
    onOfflineModeChange: (Boolean) -> Unit,
    onOpenProfile: () -> Unit,
    onOpenAudiobook: (AudiobookUiModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val availability = LocalCatalogAvailability.current
    val syncModel = librarySyncStatusModel(state.syncIndicator, availability, nowMillis)
    var showSyncSheet by rememberSaveable { mutableStateOf(false) }
    if (showSyncSheet && syncModel != null) {
        LibrarySyncSheet(
            model = syncModel,
            lastSyncedAtMillis = (state.syncIndicator as? SyncIndicator.Known)?.status?.lastSyncedAtMillis,
            isOfflineMode = state.isOfflineMode,
            onOfflineModeChange = onOfflineModeChange,
            onDismiss = { showSyncSheet = false },
        )
    }
    RootScreenSurface(modifier = modifier) {
        val pullToRefreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullToRefreshState,
                    isRefreshing = state.isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            LazyVerticalGrid(
                columns = LibraryGridCells,
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = AbstrakSpacing.catalog,
                        end = AbstrakSpacing.catalog,
                        top = 16.dp,
                        bottom = bottomBarPadding + 16.dp,
                    ),
                horizontalArrangement = Arrangement.spacedBy(ItemGap),
                verticalArrangement = Arrangement.spacedBy(ItemGap),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    RootHeader(onOpenProfile = onOpenProfile) {
                        LibraryPicker(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            libraries = state.libraries,
                            selectedLibraryId = state.selectedLibraryId,
                            selectedLibraryName = state.selectedLibraryName,
                            onLibrarySelected = onLibrarySelected,
                        )
                    }
                }
                if (syncModel != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            LibrarySyncPill(model = syncModel, onClick = { showSyncSheet = true })
                        }
                    }
                }
                when (val content = state.content) {
                    ScreenState.Loading -> {
                        booksPlaceholder(isGridView = isGridView)
                    }

                    ScreenState.Empty -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            CatalogEmptyState(
                                hasLibrary = state.libraries.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            )
                        }
                    }

                    is ScreenState.Error -> {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            // the header's library picker is the way to another library here
                            LibraryNotSynced(
                                libraryName = state.selectedLibraryName,
                                reason = content.reason,
                                isOfflineMode = state.isOfflineMode,
                                libraries = state.libraries,
                                selectedLibraryId = state.selectedLibraryId,
                                onLibrarySelected = onLibrarySelected,
                                modifier = Modifier.padding(top = SectionTopPadding),
                                offerOtherLibraries = false,
                            )
                        }
                    }

                    is ScreenState.Content -> {
                        shelves(
                            shelves = content.value,
                            isGridView = isGridView,
                            availability = availability,
                            onToggleLayout = onToggleLayout,
                            onOpenAudiobook = onOpenAudiobook,
                        )
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.shelves(
    shelves: LibraryShelves,
    isGridView: Boolean,
    availability: CatalogAvailability,
    onToggleLayout: () -> Unit,
    onOpenAudiobook: (AudiobookUiModel) -> Unit,
) {
    val showAudiobooks = shelves.audiobooks.isNotEmpty() || shelves.ebooks.isEmpty()
    if (showAudiobooks) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader(
                modifier = Modifier.padding(top = SectionTopPadding),
                title = stringResource(R.string.library_audiobooks),
                subtitle =
                    pluralStringResource(
                        R.plurals.library_audiobooks_count,
                        shelves.audiobooks.size,
                        shelves.audiobooks.size,
                    ),
                trailing = { LayoutToggle(isGridView = isGridView, onClick = onToggleLayout) },
            )
        }
        books(
            books = shelves.audiobooks,
            isGridView = isGridView,
            availability = availability,
            onClick = onOpenAudiobook,
        )
    }
    if (shelves.ebooks.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader(
                modifier = Modifier.padding(top = SectionTopPadding),
                title = stringResource(R.string.library_books),
                subtitle =
                    pluralStringResource(
                        R.plurals.library_books_count,
                        shelves.ebooks.size,
                        shelves.ebooks.size,
                    ),
                trailing =
                    if (showAudiobooks) {
                        null
                    } else {
                        { LayoutToggle(isGridView = isGridView, onClick = onToggleLayout) }
                    },
            )
        }
        books(
            books = shelves.ebooks,
            isGridView = isGridView,
            availability = availability,
            onClick = onOpenAudiobook,
        )
    }
    item(span = { GridItemSpan(maxLineSpan) }) {
        SectionHeader(
            modifier = Modifier.padding(top = SectionTopPadding),
            title = stringResource(R.string.library_stats),
        )
    }
    item(span = { GridItemSpan(maxLineSpan) }) {
        LibraryStats(
            booksCount = shelves.audiobooks.size + shelves.ebooks.size,
            authorsCount = shelves.authorCount,
            hoursCount = shelves.durationHours,
            modifier =
                Modifier.layout { measurable, constraints ->
                    val bleed = AbstrakSpacing.catalog.roundToPx()
                    val width = constraints.maxWidth + bleed * 2
                    val placeable =
                        measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
                },
        )
    }
}

/** The shapes of the books in the layout they'll come in, under a header TalkBack reads as the loading. */
private fun LazyGridScope.booksPlaceholder(isGridView: Boolean) {
    item(span = { GridItemSpan(maxLineSpan) }, contentType = "header_placeholder") {
        val loading = stringResource(R.string.catalog_loading)
        val color = CatalogPlaceholderDefaults.color()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = SectionTopPadding)
                    .clearAndSetSemantics { contentDescription = loading },
        ) {
            LinePlaceholder(MaterialTheme.typography.titleLarge, widthFraction = 0.4f, color = color)
            LinePlaceholder(MaterialTheme.typography.bodyMedium, widthFraction = 0.25f, color = color)
        }
    }
    items(
        count = PLACEHOLDER_BOOKS,
        span = { GridItemSpan(if (isGridView) 1 else maxLineSpan) },
        contentType = { if (isGridView) "tile_placeholder" else "row_placeholder" },
    ) {
        if (isGridView) {
            AudiobookCardPlaceholder()
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                AudiobookRowPlaceholder()
            }
        }
    }
}

private fun LazyGridScope.books(
    books: List<AudiobookUiModel>,
    isGridView: Boolean,
    availability: CatalogAvailability,
    onClick: (AudiobookUiModel) -> Unit,
) {
    items(
        items = books,
        key = { it.id },
        span = { GridItemSpan(if (isGridView) 1 else maxLineSpan) },
        contentType = { if (isGridView) "tile" else "row" },
    ) { audiobook ->
        if (isGridView) {
            AudiobookGridCard(
                audiobook = audiobook,
                subtitle = CardSubtitle.Author,
                onClick = { onClick(audiobook) },
                enabled = availability.isPlayable(audiobook),
            )
        } else {
            AudiobookListCard(
                audiobook = audiobook,
                onClick = { onClick(audiobook) },
                enabled = availability.isPlayable(audiobook),
            )
        }
    }
}

@Composable
private fun LayoutToggle(
    isGridView: Boolean,
    onClick: () -> Unit,
) {
    TonalCircleIconButton(
        imageVector =
            if (isGridView) {
                Icons.AutoMirrored.Rounded.FormatListBulleted
            } else {
                Icons.Rounded.GridView
            },
        contentDescription =
            stringResource(
                if (isGridView) R.string.library_show_list else R.string.library_show_grid,
            ),
        onClick = onClick,
        size = 48.dp,
    )
}
