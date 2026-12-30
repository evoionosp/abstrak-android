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
import androidx.compose.material.icons.automirrored.rounded.Rule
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
import org.evoionosp.abstrak.presentation.designsystem.component.state.EmptyState
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing
import org.evoionosp.abstrak.presentation.home.CatalogEffects
import org.evoionosp.abstrak.presentation.home.HomeUiState
import org.evoionosp.abstrak.presentation.home.HomeViewModel
import org.evoionosp.abstrak.presentation.library.components.LibraryOptionsSheet
import org.evoionosp.abstrak.presentation.library.components.LibraryPicker
import org.evoionosp.abstrak.presentation.library.components.LibraryStats
import org.evoionosp.abstrak.presentation.library.components.SeriesHeader
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookCardPlaceholder
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookGridCard
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookListCard
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookRowPlaceholder
import org.evoionosp.abstrak.presentation.ui.catalog.BookGroupUiModel
import org.evoionosp.abstrak.presentation.ui.catalog.CardSubtitle
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogEmptyState
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogPlaceholderDefaults
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryNotSynced
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryShelves
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryViewAction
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
    CatalogEffects(viewModel = viewModel, onSessionExpired = onSessionExpired)
    LibraryScreen(
        state = state,
        bottomBarPadding = bottomBarPadding,
        nowMillis = rememberCurrentTimeMillis(),
        onRefresh = viewModel::refresh,
        onLibrarySelected = viewModel::onLibrarySelected,
        onViewAction = viewModel::changeLibraryView,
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
    bottomBarPadding: Dp,
    nowMillis: Long,
    onRefresh: () -> Unit,
    onLibrarySelected: (String) -> Unit,
    onViewAction: (LibraryViewAction) -> Unit,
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
    val isGridView = !state.libraryView.asList
    var showOptions by rememberSaveable { mutableStateOf(false) }
    if (showOptions) {
        LibraryOptionsSheet(
            showAsList = state.libraryView.asList,
            hideFinished = state.isHidingFinished,
            groupBySeries = state.libraryView.groupBySeries,
            sort = state.libraryView.sort,
            onAction = onViewAction,
            onDismiss = { showOptions = false },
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
                // the pill's tap area already leaves room under it
                val firstSectionPadding = if (syncModel == null) SectionTopPadding else 0.dp
                when (val content = state.content) {
                    ScreenState.Loading -> {
                        booksPlaceholder(isGridView = isGridView, topPadding = firstSectionPadding)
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
                            firstSectionPadding = firstSectionPadding,
                            availability = availability,
                            onOpenOptions = { showOptions = true },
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
    firstSectionPadding: Dp,
    availability: CatalogAvailability,
    onOpenOptions: () -> Unit,
    onOpenAudiobook: (AudiobookUiModel) -> Unit,
) {
    val showAudiobooks = shelves.audiobooks.isNotEmpty() || shelves.ebooks.isEmpty()
    if (showAudiobooks) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader(
                modifier = Modifier.padding(top = firstSectionPadding),
                title = stringResource(R.string.library_audiobooks),
                subtitle =
                    shelves.audiobooks.bookCount().let {
                        pluralStringResource(R.plurals.library_audiobooks_count, it, it)
                    },
                trailing = { OptionsButton(onClick = onOpenOptions) },
            )
        }
        if (shelves.audiobooks.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    title = stringResource(R.string.library_all_finished),
                    subtitle = stringResource(R.string.library_all_finished_hint),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                )
            }
        }
        books(
            groups = shelves.audiobooks,
            isGridView = isGridView,
            availability = availability,
            onClick = onOpenAudiobook,
        )
    }
    if (shelves.ebooks.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader(
                modifier = Modifier.padding(top = if (showAudiobooks) SectionTopPadding else firstSectionPadding),
                title = stringResource(R.string.library_books),
                subtitle =
                    shelves.ebooks.bookCount().let { pluralStringResource(R.plurals.library_books_count, it, it) },
                trailing =
                    if (showAudiobooks) {
                        null
                    } else {
                        { OptionsButton(onClick = onOpenOptions) }
                    },
            )
        }
        books(
            groups = shelves.ebooks,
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
            booksCount = shelves.bookCount,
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
private fun LazyGridScope.booksPlaceholder(
    isGridView: Boolean,
    topPadding: Dp,
) {
    item(span = { GridItemSpan(maxLineSpan) }, contentType = "header_placeholder") {
        val loading = stringResource(R.string.catalog_loading)
        val color = CatalogPlaceholderDefaults.color()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(top = topPadding)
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

/** With their series' names over them, unless none is in a series. */
private fun LazyGridScope.books(
    groups: List<BookGroupUiModel>,
    isGridView: Boolean,
    availability: CatalogAvailability,
    onClick: (AudiobookUiModel) -> Unit,
) {
    val hasSeries = groups.any { it.series != null }
    groups.forEach { group ->
        if (hasSeries) {
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "series") {
                SeriesHeader(series = group.series, bookCount = group.books.size)
            }
        }
        books(group, isGridView, availability, onClick)
    }
}

private fun LazyGridScope.books(
    group: BookGroupUiModel,
    isGridView: Boolean,
    availability: CatalogAvailability,
    onClick: (AudiobookUiModel) -> Unit,
) {
    items(
        items = group.books,
        // a book in two series is there twice
        key = { "${group.series.orEmpty()}/${it.id}" },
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

private fun List<BookGroupUiModel>.bookCount(): Int = flatMap { it.books }.distinctBy { it.id }.size

@Composable
private fun OptionsButton(onClick: () -> Unit) {
    TonalCircleIconButton(
        imageVector = Icons.AutoMirrored.Rounded.Rule,
        contentDescription = stringResource(R.string.library_options),
        onClick = onClick,
        size = 48.dp,
    )
}
