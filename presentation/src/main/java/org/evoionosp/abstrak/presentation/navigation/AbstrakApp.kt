package org.evoionosp.abstrak.presentation.navigation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.bookdetails.rememberBookDetailsOpener
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.AbstrakSnackbar
import org.evoionosp.abstrak.presentation.permissions.LocalNetworkPermissionEffect
import org.evoionosp.abstrak.presentation.permissions.LocalNetworkPermissionViewModel
import org.evoionosp.abstrak.presentation.permissions.RequestNotificationPermissionEffect
import org.evoionosp.abstrak.presentation.player.MiniPlayerRoute
import org.evoionosp.abstrak.presentation.player.NowPlayingRoute
import org.evoionosp.abstrak.presentation.player.NowPlayingViewModel
import org.evoionosp.abstrak.presentation.player.gesture.SheetDragState
import org.evoionosp.abstrak.presentation.player.overlay.MINI_BOTTOM_GAP
import org.evoionosp.abstrak.presentation.player.overlay.NowPlayingOverlay
import org.evoionosp.abstrak.presentation.player.rememberMiniPlayerHeight
import org.evoionosp.abstrak.presentation.settings.AppearanceAction
import org.evoionosp.abstrak.presentation.settings.SettingsUiState
import org.evoionosp.abstrak.presentation.splash.SplashUiState
import org.evoionosp.abstrak.presentation.splash.StartupState
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailabilityViewModel
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.image.CoverReloads
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.image.LocalCoverReloads
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.ShowSnackbarMessages
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.model.toDomain

@Composable
fun AbstrakApp(
    splashState: SplashUiState,
    settingsState: SettingsUiState,
    onRetryCatalogBootstrap: () -> Unit,
    onLogout: () -> Unit,
    onAppearanceAction: (AppearanceAction) -> Unit,
    snackbarController: SnackbarController,
    coverReloads: CoverReloads,
    onTurnOffOfflineMode: () -> Unit = {},
    nowPlayingViewModel: NowPlayingViewModel = hiltViewModel(),
    catalogAvailabilityViewModel: CatalogAvailabilityViewModel = hiltViewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    ShowSnackbarMessages(controller = snackbarController, hostState = snackbarHostState)
    val baseRoute =
        when (splashState.startup) {
            // under the system splash: nothing to draw yet
            StartupState.Starting -> return

            StartupState.SignedOut -> AppRoute.Auth

            is StartupState.Ready -> AppRoute.Home

            is StartupState.CatalogLoadError -> AppRoute.CatalogError
        }
    // made past the splash, so its ask comes after the first frame
    val localNetworkPermission: LocalNetworkPermissionViewModel = hiltViewModel()
    LocalNetworkPermissionEffect(viewModel = localNetworkPermission)
    val localNetworkAskSettled by localNetworkPermission.launchAskSettled.collectAsStateWithLifecycle()
    key(baseRoute) {
        val navController = rememberNavController()
        val playerBook by nowPlayingViewModel.playingAudiobook.collectAsStateWithLifecycle()
        val playingAudiobook = playerBookOver(baseRoute, playerBook)
        var isNowPlayingExpanded by rememberSaveable { mutableStateOf(false) }
        val sheetScope = rememberCoroutineScope()
        val sheetDrag =
            remember(sheetScope) {
                SheetDragState(
                    scope = sheetScope,
                    onCollapsed = { isNowPlayingExpanded = false },
                    onExpanded = { isNowPlayingExpanded = true },
                )
            }
        LaunchedEffect(isNowPlayingExpanded, sheetDrag.travelKnown) {
            if (!sheetDrag.travelKnown) return@LaunchedEffect
            if (isNowPlayingExpanded) {
                sheetDrag.expand()
            } else {
                sheetDrag.collapse()
            }
        }
        LaunchedEffect(playingAudiobook == null) {
            if (playingAudiobook == null) isNowPlayingExpanded = false
        }
        var bottomInsetDp by remember { mutableStateOf(0.dp) }
        val miniHeight = rememberMiniPlayerHeight()
        val layoutDirection = LocalLayoutDirection.current
        val currentBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = routeOnScreen(currentBackStackEntry?.destination?.route, baseRoute)
        LaunchedEffect(currentRoute, isNowPlayingExpanded) {
            ScreenLog.opened(if (isNowPlayingExpanded) ScreenLog.PLAYER else currentRoute)
        }
        val openBook =
            rememberBookDetailsOpener { book ->
                // a page that took over while the book was read keeps the screen
                val onScreen = navController.currentBackStackEntry?.lifecycle?.currentState
                if (onScreen?.isAtLeast(Lifecycle.State.RESUMED) == true) {
                    navController.navigate(bookDetailsRoute(book.libraryId, book.id))
                }
            }
        val ready = splashState.startup as? StartupState.Ready
        val accessToken = ready?.session?.accessToken.orEmpty()
        // after the launch's local network ask: Android shows one permission dialog at a time
        if (ready != null && localNetworkAskSettled) {
            RequestNotificationPermissionEffect()
        }
        val catalogAvailability by catalogAvailabilityViewModel.availability.collectAsStateWithLifecycle()
        CompositionLocalProvider(
            LocalSnackbarController provides snackbarController,
            LocalAccessToken provides accessToken,
            LocalCoverReloads provides coverReloads,
            LocalCatalogAvailability provides catalogAvailability,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    bottomBar = {
                        RootNavigationBottomBar(
                            navController = navController,
                            currentRoute = currentRoute,
                            sheetDrag = sheetDrag,
                        )
                    },
                ) { innerPadding ->
                    bottomInsetDp = innerPadding.calculateBottomPadding()
                    val miniTrailPadding =
                        if (playingAudiobook != null) {
                            miniHeight + MINI_BOTTOM_GAP
                        } else {
                            0.dp
                        }
                    AbstrakNavHost(
                        navController = navController,
                        startDestination = baseRoute.route,
                        splashState = splashState,
                        settingsState = settingsState,
                        contentPadding =
                            PaddingValues(
                                start = innerPadding.calculateStartPadding(layoutDirection),
                                top = innerPadding.calculateTopPadding(),
                                end = innerPadding.calculateEndPadding(layoutDirection),
                                bottom =
                                    innerPadding.calculateBottomPadding() +
                                        if (playingAudiobook != null) miniHeight else 0.dp,
                            ),
                        miniTrailPadding = miniTrailPadding,
                        onRetryCatalogBootstrap = onRetryCatalogBootstrap,
                        onTurnOffOfflineMode = onTurnOffOfflineMode,
                        onLogout = onLogout,
                        onAppearanceAction = onAppearanceAction,
                        onOpenAudiobook = { audiobook -> openBook(audiobook.toDomain()) },
                        onOpenPlayer = { isNowPlayingExpanded = true },
                    )
                }
                NowPlayingOverlay(
                    targetExpanded = isNowPlayingExpanded,
                    sheetDrag = sheetDrag,
                    playingAudiobook = playingAudiobook,
                    themeFromCover = settingsState.useCoverTheme,
                    bottomInset = { bottomInsetDp },
                    miniHeight = miniHeight,
                    onMinimize = { isNowPlayingExpanded = false },
                    onExpandMini = { isNowPlayingExpanded = true },
                    onDismissMini = nowPlayingViewModel::stopPlayback,
                    miniPlayer = { audiobook ->
                        MiniPlayerRoute(audiobook = audiobook, viewModel = nowPlayingViewModel)
                    },
                    fullPlayer = { audiobook ->
                        NowPlayingRoute(
                            audiobook = audiobook,
                            onMinimize = { isNowPlayingExpanded = false },
                            onOpenBookDetails = { book ->
                                isNowPlayingExpanded = false
                                val entry = navController.currentBackStackEntry
                                val alreadyThere =
                                    entry?.destination?.route == AppRoute.BookDetails.route &&
                                        entry.arguments?.getString(BOOK_DETAILS_ARG_AUDIOBOOK_ID) == book.id
                                if (!alreadyThere) openBook(book)
                            },
                            viewModel = nowPlayingViewModel,
                        )
                    },
                )
                val navigationBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                bottom =
                                    when {
                                        playingAudiobook == null -> bottomInsetDp
                                        isNowPlayingExpanded -> navigationBarHeight
                                        else -> bottomInsetDp + miniHeight + MINI_BOTTOM_GAP
                                    },
                            ),
                    snackbar = { AbstrakSnackbar(it) },
                )
            }
        }
    }
}

/**
 * The route on screen: the back stack's, or [startDestination] before the back stack is read, on the first frame, so
 * the bottom bar and the mini player above it draw on that frame.
 */
internal fun routeOnScreen(
    backStackRoute: String?,
    startDestination: AppRoute,
): String = backStackRoute ?: startDestination.route

/**
 * The book the player shows over [baseRoute]'s pages: none over the sign-in screen, under which a sign-in brings back
 * the account's last book before Home opens.
 */
internal fun playerBookOver(
    baseRoute: AppRoute,
    book: Audiobook?,
): Audiobook? = book.takeUnless { baseRoute == AppRoute.Auth }
