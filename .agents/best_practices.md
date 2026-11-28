# Best Practices

## Architecture

- Keep `domain` as pure Kotlin. No `android.*` imports and no AndroidX runtime dependencies unless there is a deliberate, documented exception.
- Keep repository interfaces in domain and implementations in data.
- Keep the data layer as the single source of truth for app data.
- Do not inject Room, Retrofit, DataStore, or platform services directly into Compose UI or screen ViewModels unless there is a very strong reason.
- Prefer feature-oriented modules over one large presentation module as the app grows.
- Keep `app` thin. Avoid putting business logic in `Application` or activities.

## State Modeling

- Model auth state, bootstrap state, sync state, and feature UI state separately.
- Do not use one boolean to represent multiple unrelated states.
- Treat startup as a state machine, not a sequence of ad hoc checks.
- Prefer explicit sealed models when state transitions matter.
- Expose screen state as read-only `StateFlow` backed by private `MutableStateFlow`.
- For one-off events (navigation, snackbars, transient UI actions), choose the delivery on purpose: a `Channel` exposed with `receiveAsFlow` when the event must wait for its collector (app snackbars, download and storage results), a `SharedFlow` without replay when it means nothing once no one shows it (bookmark messages, which would otherwise show later out of context). Collect either lifecycle-aware (`ObserveAsEvents`, `repeatOnLifecycle`).
- Work that must outlive the screen that started it (an Undo, a progress change, a delete) runs on the application scope (`@Named("application_scope")`), never only in `viewModelScope`. When a screen hears back from it, launch it there on the main dispatcher (`@Named("main")`, as `BookPlaceEditor` does), so the screen's state is only touched on the main thread. The scope logs a failed job instead of crashing.
- Show every snackbar through the injected `SnackbarController` (`ui.message`; composables use `LocalSnackbarController`) with a type: `error` for failures, `warning` (orange) for things the user should know but didn't fail, `success` (green) for completed actions, `info` otherwise. Text is `UiText`, so ViewModels never hold a Context. The app shell shows them all in `AbstrakSnackbar`. Layers below presentation report events (e.g. `PlaybackConnection.notices`) and a ViewModel maps them to messages.
- Do not expose `MutableStateFlow` or `MutableSharedFlow` publicly.

## Navigation

- Use Navigation Compose as the default navigation approach for all new multi-screen work.
- Keep route arguments small and stable.
- Pass IDs through navigation, not large objects.
- Let screens and ViewModels resolve data from IDs rather than passing models through routes.

## Data and Sync

- Design local DB schema for incremental evolution.
- Until release, keep Room at version 1 and change the schema in place — no migrations, migration tests or exported schemas. A version mismatch falls back to a destructive migration, and `ResettingOpenHelperFactory` starts the database over only when Room itself refuses the file's schema (changed in place, one it can't validate, a missing migration or one that leaves the schema wrong, which Room reports as an `IllegalStateException` with a known message), never for anything else, such as a full disk or a bug in a callback, which fails the open and keeps the file. From release on, every schema change ships a migration from the released schema; the steps that switch this on are in milestone 07 ("Schema Migrations at Release"). This is the rule's one home; other docs point here.
- Local data belongs to one account (`SessionStore.dataOwner`): signing in as another account clears it first (`ClearAccountDataUseCase`) and installs nothing if that fails, an expired session never clears it, and a logout keeps the owner until its wipe succeeds.
- Work that outlives the moment it was asked for (a delayed action, a worker, a queued send) carries the sign-in it was made for (`LoginSession.signInKey`) or its access token, and checks it at the boundary where it acts (`SessionOwnership.isCurrent`, `SetBookPositionUseCase(expectedSignInKey)`). Read queued work after the session that will send it is in hand.
- Write data a server request brought back through `withTransactionIfOwned` with that request's access token, so an answer that arrives after a sign-out or another sign-in writes nothing.
- Progress saves go through `SavePlaybackProgressUseCase`: one at a time, the newest winning per book, written to the queue before they're sent. Never write the queue around it. Which save is newest is the order positions were read in: take `ProgressReadOrder.next()` when you read the position, alongside its wall time, never compare wall-clock times for it. Progress reaches the server one book at a time, under the delivery lock a fresh save and the background sync share. Local writes of where books are (the shelf and the queue) run under `AccountDataLock` with the ownership check inside it, and never hold it across a request.
- A 401 that survives the authenticator isn't the session's end while a session remains (its refresh failed for now): keep the change queued and retry. Only a reply no retry can change (a 404, or a 403 for one item) settles it for good.
- Prefer offline-first reads backed by local storage where practical.
- Use stale-while-revalidate behavior where it fits the product: show cached data quickly, then refresh in background.
- Keep sync metadata explicit: last synced, stale state, failure reason, retry policy.
- Separate catalog sync from media download sync.
- Gate automatic catalog syncs on `LibrarySyncPolicy` through `SyncLibraryBooksUseCase` (due when the last sync is 24 hours old, checked on app triggers, one sync at a time; there is no scheduled job); only an explicit user refresh forces one. Check connectivity through `ConnectivityObserver`, never the device network directly, so offline mode applies.
- Main-safe suspend functions are required in data and domain APIs.
- Prefer `Flow` for observable data changes and `suspend` functions for one-shot operations.

## Security

- Do not log tokens, credentials, or authenticated response bodies.
- Keep session secrets in app-private storage and out of backups (`session_store` today; the app relies on the sandbox, not encryption of its own). Encrypt them before storing anything the sandbox shouldn't be trusted with.
- Anything that saves or clears the session after awaiting work compares first (`replaceSessionIfCurrent`, `clearSessionIfCurrent`), so a slow refresh can't bring back a session the user logged out of or replaced.
- Keep auth header handling centralized.
- Validate and normalize base URLs consistently.

## Playback and Download Readiness

- Build playback around Media3, not UI-specific abstractions.
- Build download orchestration as durable background work.
- Never drop a server write that failed offline: queue it locally and deliver it from WorkManager (see `SavePlaybackProgressUseCase` and `SyncPendingProgressUseCase`). When the device and server disagree about where a book is, merge with `ProgressMerge` (most recently updated wins by each record's own lastUpdate, which every save sends; a tie keeps the server's) instead of overwriting either side.
- User data the server also keeps (progress, bookmarks) changes on the device first and syncs through a queue: mark the row pending, deliver it from a unique WorkManager job, and treat a send as done only when the row didn't change meanwhile (see `BookmarkRepositoryImpl`).
- Persist playback position and queue state centrally.
- Treat local/offline media as first-class data, not a later patch. Whether a download can play is decided once, in `DownloadRepositoryImpl.isUsable`, and every reader (screens, enqueue, playback) gets that answer.
- A playback command for a particular book names it (`seekToBookSeconds(expectedAudiobookId)`), and the player ignores seeks while a book prepares: the book shown then isn't the one loaded. A place picked in the preparing book itself is where it starts.
- `PlaybackConnection` saves for the pauses and seeks it makes itself and its listener saves those from outside the app. A MediaController reports an app seek twice (while seeking, and when the session confirms it), so mark both as the app's (`seekHere` with where it lands), never only the first. Test listener-driven behavior over a real controller (`PlaybackConnectionControllerTest`), not only by calling `PlayerListener` by hand.

## ViewModels and Use Cases

- ViewModels should coordinate UI state, not contain networking or storage details.
- Keep use cases small and focused.
- Prefer one clear use case over leaking repository logic into presentation.
- If logic is reused by multiple surfaces, move it below presentation early.
- Launch ViewModel work in `viewModelScope`.
- Do not expose suspend functions from ViewModels to UI callers.

## UI

- Keep UI composables stateless where practical.
- Hoist screen state into ViewModels.
- Use lifecycle-aware state collection.
- Use `collectAsStateWithLifecycle()` for screen state in Compose.
- Keep one-off event collection out of recomposition-sensitive code paths.
- Avoid making phone UI assumptions that would block tablet, Auto, or Wear reuse.

### Structure

- `presentation` has two shared layers. `designsystem` holds the theme and generic components and knows no domain types. `ui` holds domain-aware shared pieces (covers, chapters, downloads, catalog cards, formatters, events). Features build on both and never import each other; `navigation` is the shell that wires them together. `PackageDependencyTest` enforces this, with the few known exceptions listed in it.
- Promote a component to a shared layer only when a second feature needs it (rule of two). Until then it stays in its feature.
- One destination is an `XxxRoute` (ViewModel, collected state, dialogs, mapping intents to ViewModel methods) plus a stateless `XxxScreen`. A screen with more than about six callbacks takes one sealed `XxxAction` instead.
- Sections go in the feature's `components/`, each under about 200 lines. A private helper lives next to its only caller.

### Components

- Take `modifier: Modifier = Modifier` as the first optional parameter and apply it to the root.
- Get colors and sizes from an `XxxDefaults` object, never inject a ViewModel, and never read a feature's CompositionLocal.
- Read theme roles from `MaterialTheme`. A surface with its own palette scopes a `MaterialTheme` around itself (the player's `PlayerTheme`, Book Details' `rememberCoverColorScheme`) instead of adding color locals.
- A whole page that is loading shows the Expressive `ContainedLoadingIndicator` in pull to refresh's colors (`PullToRefreshDefaults.loadingIndicator*`), not a `CircularProgressIndicator`.
- A snackbar for something done inside a modal bottom sheet shows in that sheet's own `SnackbarHost` (see `BookmarksSheet`, and `ShowBookmarkMessages` for routing a screen's messages there while the sheet is open): the app's snackbar host sits behind the sheet, so its Undo would be invisible.
- A sheet two screens show is one composable in `ui` taking plain values and callbacks (`ChaptersSheet`, `BookmarksSheet`); what differs goes in through a parameter or slot (the bookmarks sheet's `addButton`), and the logic behind it through a shared helper the view models use (`ChapterDownloads`, `BookmarkListController`, `PlayFromConfirmation`), never a copy.
- A screen themed apart from the app renders its sheets and dialogs inside its theme (Book Details' `overlays` slot), and closes its sheet before handing over to the player: a modal sheet is a window of its own and would sit over the player.
- Robolectric can't capture a modal sheet with `captureToImage` (it draws the activity's window); for a render, draw `ShadowDialog.getLatestDialog()`'s window decor view into a bitmap.
- A setting that picks one of a few values is a `DropdownListItem` (Material 3 Expressive menu: `DropdownMenuPopup`, `DropdownMenuGroup`, `SelectableDropdownMenuItem`), with an `optionDescription` when its label is an abbreviation ("15s" reads "15 seconds").
- Progress bars are Material's `LinearProgressIndicator` with its default gap and stop indicator (as `BookProgressBar` draws it), never a plain filled track.
- Scrolling text uses `MarqueeText`: no edge fade, ellipsized at rest so no letter shows sliced, clipped at its edges only while it moves.
- Read values that change every frame (drag offsets, animations) in layout or draw lambdas such as `Modifier.layout {}`, `offset {}` and `graphicsLayer {}`, and turn thresholds into booleans with `derivedStateOf`, so a gesture doesn't recompose the subtree.
- Give lazy list items a `contentType`, and a `key` only when the items have a stable identity.
- Keep the math behind gestures and morphs in pure functions with unit tests (for example `sheetMorphGeometry`, `nowPlayingUiState`).

### Accessibility and strings

- Strings come from resources, with plurals for counts.
- Every actionable icon has a content description, and custom clickables declare a `Role`.
- An image next to a visible title gets a `null` content description, so TalkBack doesn't read the title twice.

### Colors

- The app's colors are generated, never hard-coded: `AbstrakTheme` takes a `ColorPalette` and a `ContrastLevel` and builds the scheme with MaterialKolor. A new palette is one `ColorPalette` entry (seed, style, spec version) plus its name in `ColorPalettePicker`.
- Call MaterialKolor with `seedColor =` by name (a positional color binds to a deprecated overload that takes it as the primary color) and set `specVersion` explicitly.
- Code that generates colors of its own (the player's cover scheme, the picker's swatches) reads the light or dark mode, contrast and the scheme the app is settling on from `MaterialTheme.colorMode`, so its colors match the app's and animate with them.
- Moonless Night is MaterialKolor's `isAmoled`: pass it to whatever generates a scheme. Only a scheme MaterialKolor didn't generate (the wallpaper's) takes `ColorScheme.amoled()`, which a test keeps identical to MaterialKolor's.
- Generating a scheme takes a few milliseconds: `ColorPalette.colorScheme` keeps each one it generates, and anything generated per cover runs off the main thread.

### App icons

- Every launcher icon is generated from one vector. Change the A in `src/main/app-icon/foreground_template.xml` and the colors in `res/values/app_icon_palettes.xml`, never the generated `app_icon_*` drawables. A new icon also needs an `AppIcon` entry and its `activity-alias` in the presentation manifest.
- Drawables and mipmaps are vectors only; `VectorOnlyIconsTest` fails on a raster image.

### Previews

- There are none yet. When they are added (with `ui-tooling` as a debug dependency and shared sample data), every component gets a light and dark preview and every screen a preview per state: loading, empty, content and error.

## Coroutines

- Inject dispatchers instead of hardcoding `Dispatchers.IO` or `Dispatchers.Default` inside classes (`@Named("io")`, `"default"`, `"main"`). The exception: composables (`withContext(Dispatchers.Default)` for per-cover color work) and Android-owned components and their scopes (`PlaybackService`, the playback connection's scope) may name `Dispatchers` directly.
- Never use `GlobalScope`.
- Do not swallow `CancellationException` inside broad exception handlers.
- Use structured concurrency for parallel work.
- Use an application-scoped coroutine scope only for truly app-lifetime work, and prefer durable background APIs when the work must survive process death.

## Networking

- Keep Retrofit service definitions declarative. Use `@Path`, `@Query`, and `@Body` instead of manual URL construction when possible.
- Handle HTTP and connectivity failures in repositories so UI state stays simple.
- Use `Response<T>` when status code handling matters.
- Keep auth header creation centralized rather than repeating `Bearer` formatting throughout UI or feature code.

## Testing

- Unit test domain use cases first.
- Add repository tests around cache and sync behavior.
- Add tests for startup state decisions and selection/sync edge cases.
- When playback and downloads are introduced, treat those areas as high-test-priority.
- Prefer testing emitted state and events over implementation details.
- A Robolectric test that depends on text wrapping (overflow, Show more) runs with `@GraphicsMode(GraphicsMode.Mode.NATIVE)`; the default graphics don't measure text.
- A screen with a horizontally scrolling row inside its list has two scrollable nodes: find the lazy list with `hasScrollToIndexAction()`.
- A screen test that shows several states sets content once and changes a `mutableStateOf` it reads; `setContent` can run only once per test.
- Use coroutine test utilities such as `runTest` and test dispatchers.
- Use Flow testing utilities such as Turbine where helpful.
- Use MockK or similarly capable mocking only where fakes are not the clearer choice.

## Project Hygiene

- Keep README and `.agents` docs updated as the architecture evolves.
- Record major architectural decisions before large refactors.
- Prefer small, targeted changes over broad rewrites without milestones.
