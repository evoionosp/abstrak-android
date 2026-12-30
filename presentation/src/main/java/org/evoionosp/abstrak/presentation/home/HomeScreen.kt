package org.evoionosp.abstrak.presentation.home
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.domain.stats.model.ListeningStats
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing
import org.evoionosp.abstrak.presentation.designsystem.theme.screenBackgroundBrush
import org.evoionosp.abstrak.presentation.home.components.HorizontalBookRow
import org.evoionosp.abstrak.presentation.home.components.PlaceholderSectionCard
import org.evoionosp.abstrak.presentation.home.components.SectionBlock
import org.evoionosp.abstrak.presentation.home.components.SectionList
import org.evoionosp.abstrak.presentation.home.components.ShelvesPlaceholder
import org.evoionosp.abstrak.presentation.home.components.StatsCard
import org.evoionosp.abstrak.presentation.ui.catalog.CardSubtitle
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogEmptyState
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryNotSynced
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryShelves
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.RootHeader
import org.evoionosp.abstrak.presentation.ui.catalog.rememberCatalogBookClick
import org.evoionosp.abstrak.presentation.ui.catalog.rememberCatalogBookPlay
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.stats.rememberListeningStats
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncIconButton
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncSheet
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.evoionosp.abstrak.presentation.ui.sync.librarySyncStatusModel
import org.evoionosp.abstrak.presentation.ui.time.rememberCurrentTimeMillis

@Composable
fun HomeRoute(
    onOpenProfile: () -> Unit,
    onSessionExpired: () -> Unit,
    onOpenAudiobook: (AudiobookUiModel) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenStats: () -> Unit,
    bottomBarPadding: Dp,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CatalogEffects(viewModel = viewModel, onSessionExpired = onSessionExpired)
    HomeScreen(
        state = state,
        bottomBarPadding = bottomBarPadding,
        nowMillis = rememberCurrentTimeMillis(),
        onRefresh = viewModel::refresh,
        onOfflineModeChange = viewModel::setOfflineMode,
        onOpenProfile = onOpenProfile,
        onOpenAudiobook = rememberCatalogBookClick(onOpenAudiobook),
        // offline, a book with nothing downloaded opens its page instead, which says why it can't play
        onPlayAudiobook =
            rememberCatalogBookPlay(
                onPlayAudiobook = { audiobook ->
                    viewModel.playAudiobook(audiobook)
                    onOpenPlayer()
                },
                onOpenAudiobook = onOpenAudiobook,
            ),
        onLibrarySelected = viewModel::onLibrarySelected,
        onOpenStats = onOpenStats,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    bottomBarPadding: Dp,
    nowMillis: Long,
    onRefresh: () -> Unit,
    onOfflineModeChange: (Boolean) -> Unit,
    onOpenProfile: () -> Unit,
    onOpenAudiobook: (AudiobookUiModel) -> Unit,
    onPlayAudiobook: (AudiobookUiModel) -> Unit,
    onLibrarySelected: (String) -> Unit,
    onOpenStats: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stats = rememberListeningStats(state.listening, nowMillis)
    val syncModel = librarySyncStatusModel(state.syncIndicator, LocalCatalogAvailability.current, nowMillis)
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
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
    ) { innerPadding ->
        val pullToRefreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(screenBackgroundBrush())
                    .padding(top = innerPadding.calculateTopPadding()),
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullToRefreshState,
                    isRefreshing = state.isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        top = 16.dp,
                        bottom = bottomBarPadding + 16.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    RootHeader(
                        onOpenProfile = onOpenProfile,
                        modifier = Modifier.padding(horizontal = AbstrakSpacing.catalog, vertical = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text =
                                    if (state.username.isNotBlank()) {
                                        stringResource(R.string.home_greeting_named, state.username)
                                    } else {
                                        stringResource(R.string.home_greeting)
                                    },
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (syncModel != null) {
                                LibrarySyncIconButton(model = syncModel, onClick = { showSyncSheet = true })
                            }
                        }
                    }
                }
                when (val content = state.content) {
                    ScreenState.Loading -> {
                        item { ShelvesPlaceholder() }
                    }

                    ScreenState.Empty -> {
                        item {
                            CatalogEmptyState(
                                hasLibrary = state.libraries.isNotEmpty(),
                                modifier = Modifier.fillParentMaxHeight(0.8f),
                            )
                        }
                    }

                    is ScreenState.Error -> {
                        item {
                            LibraryNotSynced(
                                libraryName = state.selectedLibraryName,
                                reason = content.reason,
                                isOfflineMode = state.isOfflineMode,
                                libraries = state.libraries,
                                selectedLibraryId = state.selectedLibraryId,
                                onLibrarySelected = onLibrarySelected,
                                modifier = Modifier.padding(horizontal = AbstrakSpacing.catalog),
                            )
                        }
                    }

                    is ScreenState.Content -> {
                        item {
                            // another library's shelves start at their beginning, not where these were scrolled to
                            key(state.selectedLibraryId) {
                                Shelves(
                                    shelves = content.value,
                                    stats = stats,
                                    onOpenAudiobook = onOpenAudiobook,
                                    onPlayAudiobook = onPlayAudiobook,
                                    onOpenStats = onOpenStats,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Shelves(
    shelves: LibraryShelves,
    stats: ListeningStats?,
    onOpenAudiobook: (AudiobookUiModel) -> Unit,
    onPlayAudiobook: (AudiobookUiModel) -> Unit,
    onOpenStats: () -> Unit,
) {
    SectionList {
        SectionBlock(title = stringResource(R.string.home_continue_listening)) {
            if (shelves.continueListening.isEmpty()) {
                PlaceholderSectionCard(
                    title = stringResource(R.string.home_continue_empty),
                    body = stringResource(R.string.home_continue_empty_hint),
                )
            } else {
                HorizontalBookRow(
                    audiobooks = shelves.continueListening,
                    subtitle = CardSubtitle.TimeLeft,
                    onBookClick = onPlayAudiobook,
                )
            }
        }
        if (shelves.recentlyAdded.isNotEmpty()) {
            SectionBlock(title = stringResource(R.string.home_recently_added)) {
                HorizontalBookRow(
                    audiobooks = shelves.recentlyAdded,
                    subtitle = CardSubtitle.Author,
                    onBookClick = onOpenAudiobook,
                )
            }
        }
        if (shelves.discover.isNotEmpty()) {
            SectionBlock(title = stringResource(R.string.home_discover)) {
                HorizontalBookRow(
                    audiobooks = shelves.discover,
                    subtitle = CardSubtitle.Author,
                    onBookClick = onOpenAudiobook,
                )
            }
        }
        if (stats != null) StatsCard(stats = stats, onClick = onOpenStats)
    }
}
