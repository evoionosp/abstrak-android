# Current State

## Summary

Abstrak now has a materially better foundation than the initial prototype, and it has crossed from a catalog-only app into one with real audio playback. It supports login, server checks, library discovery, local caching, selected-library persistence through local DB state, listing audiobook items for the selected library, a detail flow with server-backed detail/chapter/track loading cached locally, and Media3-based playback of selected audiobooks.

The remaining gap to a full playback product is not the player itself but the pieces around it, chiefly a queue model/UI (see below). Listening works offline: downloaded books play from the device and their progress syncs once the device is back online.

## Implemented Features

- Enter custom Audiobookshelf server URL.
- Validate server reachability and health. The login form signs in with the URL its check passed for; editing the URL hides the sign-in fields until it's checked again.
- Authenticate with username and password.
- Persist login session locally.
- Fetch audiobook libraries.
- Select one library.
- Fetch audiobook list for the selected library.
- Cache libraries and audiobooks in Room.
- Sync server-backed Continue Listening from the Audiobookshelf items-in-progress API and cache it locally, including per-book playback positions (hydrated per item when the list response omits them).
- Show per-book time left at 1x on Continue Listening cards, falling back to the author line when position or duration is unknown.
- Keep Continue Listening live without a refresh, offline too: every progress save records the book's position in the local cache before the server save, moving it to the front of its library's shelf; a finished book leaves the shelf. The next server refresh still replaces the shelf.
- Offline-first progress. Every save goes through `SavePlaybackProgressUseCase`, one at a time, the
  newest winning per book: it is written to the queue in Room first (`pending_progress`, one row per
  book, a conditional upsert that never replaces a newer row) and removed once the server has it, so
  a save cut off by the app closing still goes out. What the server can't take now (offline,
  unreachable, failing, or a 401 the authenticator couldn't fix) stays queued and a unique
  WorkManager job (`ProgressSyncWorker`: any network, backoff from the 15 s interval) delivers it
  once the device is online, even after the app is killed; a force stop holds it until the next
  launch, and app start schedules a sync for anything left queued. The merge rule (`ProgressMerge`)
  is most recently updated wins, a tie keeping the server's, comparing each record's own
  `lastUpdate`: every save carries the time the player read its position, which the queue row keeps
  and the save sends to the server as `lastUpdate`, so listening times are compared rather than
  upload times. Queued progress is sent only when more recent than the server's; otherwise the
  server's is pulled into Continue Listening and, through `PulledProgressEvents`, moves the loaded
  book to it, forwards or back, but only while the book is paused and only when the pulled record is
  newer than this device's last listen, seek or save of it. While a book has progress queued, each
  further save of it merges the same way instead of overwriting; saves made online all along go
  straight to the server, so going back in a book on purpose sticks. Resume takes the more recently
  updated of the server's and the queued progress; with the server unreachable, the device's own
  record (queued, else the Continue Listening position, else the position the caller showed). A
  Continue Listening refresh keeps the more recently updated of queued and server progress (a server
  row whose position failed to load still competes on its update time), including books only this
  device has listened to, and drops a book finished on this device when that finish is the newer
  record. Logout wipes the queue with the rest of the account's data. A save the server turns down
  for good (404, or 403: the book is gone or no longer the user's) leaves the queue and the local
  shelf. A queued save for a book finished on the server is sent twice, since Audiobookshelf drops
  the place sent with an un-finish; so is a fresh save that takes a finished book back into it
  (`unfinishFirst`, the online Undo of Mark finished).
- Saves are ordered by when their position was read, not by the wall clock: each carries a number
  from `ProgressReadOrder` (a process-wide counter taken with the read: the player's snapshot, the
  moment a change is asked for), and a save read before the newest one of its book is dropped, so a
  clock set back doesn't drop every save after it. The wall time is only the save's `lastUpdate`.
  A save reports what became of it (`ProgressSaveResult`: SAVED, QUEUED, NOT_SAVED; a dropped one
  is NOT_SAVED), which is also what Mark finished and Reset report. The queue's put replaces the
  book's row, the ordering being decided before it. Merges with the server still compare each
  record's `lastUpdate`.
- Progress is delivered one book at a time under one lock (`SyncPendingProgressUseCase.delivering`):
  a fresh save holds it from queueing its row to settling it, and the background sync takes it per
  book and reads the book's row again under it, so it never sends a save already on its way, which
  could land after a newer one.
- Progress belongs to its account. A save checks, under `AccountDataLock`, that its session still
  speaks for the signed-in account (`SessionOwnership`) before it writes the shelf and the queue, so
  one still waiting when its account signed out writes nothing; the catalog wipe takes the same
  lock. The sync reads the queue once the session that sends it is in hand and checks that session
  before each book. Its local steps (the conditional remove, then the shelf) run under the same lock
  as a save's, never across a request, so a Reset made while the sync settles a row ends with the
  shelf at 0 and the queue holding the Reset. A 401 while a session remains is retried; only a
  session that's gone stops the worker, and a sign-in reschedules it.
- One 15 s sync interval (`ProgressSyncPolicy.INTERVAL_SECONDS`): a book saves nothing until it has played 15 s since it loaded, so one started by accident and stopped again never reaches the shelf or the server (a just-started book missing from the shelf is expected). After that it saves every 15 s while playing and on pause, seek, chapter jumps, switching books and stop; playing to the end always saves. Saves capture the position synchronously, so a stop no longer drops its final save.
- Log out through a single ordered flow: stop playback (flushing progress first), send queued
  bookmarks, clear the session, wipe catalog/cover caches and downloads. The remembered server URL
  and app settings survive, except offline mode, which turns off (signing back in needs the server).
  A session the server ends is not a logout (see 3.5). The Profile page's logout also clears the
  app's snackbars, so an Undo for the account that left doesn't stay on screen
  (`SnackbarController.clear`).
- Profile button: Home and Library headers start with a person button (`RootHeader`'s optional `onOpenProfile`); their settings button is gone, while Search and Downloads keep theirs at the end. It opens the profile sheet, which the navigation shell shows (`ProfileSheet`): the account row (person icon, username, server URL under it) opens the Profile page, and a Preferences row opens Preferences.
- Profile page (`settings/ProfileScreen`, reached only from the profile sheet): the signed-in username under Account and the server URL under Server, as read-only text, then Log out (with its confirm dialog), which moved here from Preferences. `ProfileViewModel` reads both from the session and owns logging out.
- Tell audiobooks from ebooks: a library item with no audio to play (minified lists count its tracks, expanded items list them, and an ebook alone has no duration) is cached with `hasAudio = false`. Continue Listening never lists those, even when the server reports reading progress.
- Library tab: an Audiobooks section ("N Audiobooks", with the tiles/list toggle), then a Books
  section ("N Books") for books without audio, grayed out (grayscale cover, faded text; "Ebook" in
  place of a duration in the list). Tapping such a book there, on a Home shelf or in Search shows a
  short warning snackbar that only audiobooks are supported (`rememberCatalogBookClick`). Home and
  Library show one library at a time: `HomeViewModel` follows the selected library with one combined
  state, so its name, books, Continue Listening and sync status switch together.
- Show the current library's sync status as a small centered pill under the Library header (`ui/sync/LibrarySyncPill`, out of the library pill), counting the time since its last successful sync ("Synced 3 hours ago"): green with a done cloud within a day, amber with a cloud when the daily sync is overdue, red with a crossed-out cloud after two days or before any sync, and a syncing cloud on the card color while a sync runs. Whenever the app is offline (no network, or offline mode on) it is neutral gray with a crossed-out cloud and reads "Offline · …", however fresh the last sync (`librarySyncStatusModel` takes `isOnline`). Home shows the same status as a bare cloud icon right after "Hi, name", in the status color (`LibrarySyncIconButton`). Either opens the sync sheet (`ui/sync/LibrarySyncSheet`, no title): a Material 3 Expressive segmented list (`SegmentedListItem`) of the status with the exact last sync time and the switch to use the app offline. Header pills (library picker, search field, Downloads selection bar) are as tall as the round button beside them.
- Daily library sync (`LibrarySyncPolicy`): a library's books, and the library list with them, sync on their own at most once every 24 h, when a trigger finds the last sync a day old or older: app start, coming back to the app, the network coming back, a library switch, and Search (each library). Pull to refresh syncs whenever. `SyncLibraryBooksUseCase` runs syncs one at a time and checks they are due when their turn comes, so triggers firing together sync once. Startup opens a library that has synced before straight from Room; only a first start (or one after a failed first sync) waits on the server. Continue Listening still refreshes on every one of those triggers, since it follows listening on other devices. A sync cut short by the process dying is settled when the database next opens (`InterruptedSyncReset`), so the chip doesn't show syncing until the next daily sync.
- Offline catalog: while offline (no network, or offline mode on), books with no downloaded track show grayed out like ebooks on Home, Library and Search, and tapping one, Continue Listening included, explains in a snackbar that it isn't downloaded (offline mode or no connection) instead of opening or playing. Books with at least one downloaded track stay normal. The shell provides `LocalCatalogAvailability` (`CatalogAvailabilityViewModel`: connectivity, offline mode and downloaded book ids; a CompositionLocal on purpose), which the catalog cards and `rememberCatalogBookClick` read.
- Library picker: tapping the library pill opens a sheet of every library as a Material 3 Expressive segmented list, the selected one highlighted and checked (`LibraryPickerSheet`).
- Offline mode (the sync sheet's switch, `AppSettings.useOfflineMode`): the app acts as if there were no network, even with one. `ConnectivityObserver` reports offline (`OfflineAwareConnectivityObserver` over the device's network), so every offline path applies: syncs skip, progress saves queue, and only downloaded tracks play. `OfflineModeInterceptor` fails every request before it leaves the device, covering callers that don't check connectivity (cover art, streaming, downloads, token refresh); it throws an `IOException`, so a token refresh counts as retryable and the session is kept. Downloads pause (their batches are cancelled with the tracks still queued, so no retries are spent) and resume when offline mode is turned off, which also delivers queued progress at once (`ProgressSyncScheduler.scheduleNow`) and runs the daily sync if due. Pull to refresh says offline mode is on instead of trying. Signing out turns offline mode off (`FollowOfflineModeUseCase`), as signing back in needs the server.
- Switchable app icon (Settings > Appearance > App icon, below Color, `AppSettings.appIcon`): Forest or Island, each Light (white background) or Dark (the dark theme's background, `#101510`). Island Light is the default and the app's own icon. A Light/Dark pill (`SegmentedChoiceRow`, which now takes optional icons) switches the chosen icon between its variants, keeping the palette; tapping a preview picks the palette. Flipping Light/Dark animates both previews over 500 ms: their backgrounds blend, and the dark foreground fades in over the light one, so each facet changes color (the shapes are the same).
- One vector for every app icon: `presentation/src/main/app-icon/foreground_template.xml` is the Folded A with one path per facet, and `res/values/app_icon_palettes.xml` holds each icon's colors. At build time `GenerateAppIconsTask` (presentation build script) writes `@drawable/app_icon_<icon>_foreground` and the adaptive icon `@mipmap/app_icon_<icon>` for each palette. Each icon has a launcher entry, an `activity-alias` of MainActivity in the presentation manifest; `LauncherIconSwitcher` enables the chosen one and disables the rest. `AppIconCoordinator` (app) applies the stored choice only once the app is in the background, since switching entries redraws the launcher and can close the app or drop it from Recents on some devices. The download notification opens MainActivity itself, not the launcher entry, so it survives an icon change. The splash screen keeps showing Island Light. `VectorOnlyIconsTest` fails on any raster drawable or mipmap.
- Color palettes (Settings > Appearance > Color, `AppSettings.colorPalette`): the app's colors are generated with MaterialKolor from a palette's seed (`designsystem/theme/ColorPalette`). Hydrangea, the default, is the theme exported from MaterialKolor Builder (seed `#749FFF`, Expressive style, 2025 spec); Fern is the original green theme (seed `#388648`, Tonal Spot, 2021 spec, which regenerates the old Material Theme Builder colors within 1/255). Five more palettes, all Expressive on the 2025 spec, follow Hydrangea round the color wheel in the picker: Orchid (`#DA89F2`), Raspberry (`#BE3971`), Poppy (`#DC6B4F`), then Fern, Jade (`#008975`) and Spruce (`#007887`). Seed `#5B94E1` was left out because its colors come out nearly the same as Hydrangea's; `ColorPaletteTest` fails on any two palettes that close. The palette row scrolls sideways and opens on the selected palette. The picker shows each palette as a split swatch (primary over the secondary and tertiary containers) of the colors it would apply now, in the current light or dark mode and contrast; only the selected one is ringed, with a gap, like the app icon picker (`settings/components/SelectionRing`).
- Contrast (`AppSettings.contrastLevel`, a connected button group under the palettes, Material 3 Expressive: the selected button is a primary pill with a check and a little wider, the others in the primary container color, all labels one shared size that fits): Standard (default), Medium or High, MaterialKolor's contrast levels 0, 0.5 and 1. There is no Reduced: Material's 2025 color rules, which Hydrangea and the cover colors use, have no reduced level (MaterialKolor's -1 barely differs from standard there), and Android offers these three too; a stored Reduced reads as Standard. Every palette and the swatches follow it. Palette, contrast and light or dark changes animate over 300 ms (MaterialKolor's `animateColorScheme`), except the stored settings replacing the defaults at startup. The theme is `MaterialExpressiveTheme` with the expressive motion scheme.
- Use Dynamic Color (wallpaper colors, Android 12+) stays as a switch but is off by default, so the palette shows. While it is on, the palette and contrast controls are disabled and the colors follow the system's contrast.
- Moonless Night (off by default) is MaterialKolor's AMOLED mode (`isAmoled`): in the dark theme the page background and surface are pure black and the text on them pure white, while cards and sheets keep their dark tones. The palettes and the cover player's scheme are generated in that mode; wallpaper colors, which Android generates, get the same four colors from `ColorScheme.amoled()`.
- Book cover theme (the setting, `useCoverTheme`; it was "Now Playing cover theme"): MaterialKolor pulls the cover's colors the way Android themes from a wallpaper (`QuantizerCelebi` on a 64 px decode, `Score` for the seed; `ui/cover/ArtColors`) and generates the player's whole scheme from the seed in the Vibrant style, or Monochrome for a gray cover, at the app's light or dark mode and contrast (`ui/cover/coverColorScheme`, shared with Book Details, which themes its whole page from the cover through `rememberCoverScheme` when the setting is on, and keeps the app's colors when it's off). The card takes the cover's most common hue at the app surface's own tone, with 38% of its colorfulness (`playerCardColor`), so its text stays readable whatever the cover; the sheets, buttons and text use the cover scheme. Cover changes animate with the app's colors. Sampling a cover's colors doesn't replace its memory-cache entry.
- Book Details (`bookdetails/`), laid out as mockup A: the whole page in colors from the cover (`rememberCoverColorScheme`) on a glow of the cover decoded at 12 px and stretched (`ui/book/BookCoverBackdrop`), fading into the page. The cover, centered (`BookDetailsDefaults.coverSize`: 68% of the window's width, held to 42% of its height in landscape, at most 320dp), with a shadow. Now Playing's cover stays its own, larger size: it fills its space, playing or paused. Title (`headlineSmallEmphasized`), subtitle, author in primary, and "Read by" naming the first two narrators and counting the rest. Progress (only for a started or finished book): the book progress bar, "38% · Chapter 11 of 25" and the time left at 1x, or "Finished · Nov 26, 2026, 3:49 PM" (when it was finished, from the progress's `finishedAt`, in the device's date format and clock) by a check in the theme's success green, harmonized with the cover. One action card: an Expressive split button, play ("Continue · 12:48", "Play", or "Listen again" for a finished book, which starts over from 0) beside the whole book's download (download, cancel with a progress ring, delete), and under it connected tonal buttons Mark finished and Reset progress (off with nothing to reset), or Mark not finished once finished. Chips (length, chapters, bookmarks once the book has some, size in MB or GB by `formatStorageSize`, year, series #, genres, language) where only the chapters and bookmarks chips act, with a chevron: each opens its sheet (`BookDetailsSheets`, the open one held by the route as `BookSheet`). About: the description, four lines and the rest behind Show more; whether it needs Show more is measured as it's laid out (`rememberTextMeasurer`), so nothing under it shifts a frame later. The page ends there: chapters and bookmarks are in the sheets Now Playing uses too (below). The sheets and the page's dialogs render inside the page's cover theme (`BookDetailsScreen(overlays)`), and a sheet closes when the page opens the player, since a sheet is a window of its own that would sit over it. The back button floats over the header on a tinted chip; the bar fills in and takes the title once the header's title scrolls under it. Landscape puts the header in its own scrolling pane and the rest beside it. Its play state reads the live position while it is the loaded book, else the saved one (the Continue Listening cache's at once and offline, then the server's). Its chips and buttons grow with large fonts. The length chip and the time left are read in words for TalkBack ("9 hours, 12 minutes", ICU's `MeasureFormat`), while the screen shows "9h 12m".
- Fetch and display audiobook chapters from the Audiobookshelf item-detail API.
- Cache expanded audiobook detail, chapters, and ordered remote tracks in Room as a playback-ready catalog model.
- Real audio playback support using AndroidX Media3 (ExoPlayer + MediaSession), with the core extracted into the `:playback` module.
- Background playback with system media controls and notification: audio focus for speech (pausing
  for calls), a pause when headphones disconnect, a network wake lock while streaming.
  `PlaybackConnection` connects on demand and reconnects after the service dies; a lost controller
  stops cleanly. A pause or seek from outside the app saves progress; a pause or seek the app made
  itself saves once. A MediaController reports a seek it makes twice, while seeking and again when
  the session's update arrives: `PlaybackConnection` flags the first (`seekingHere`) and recognizes
  the second by where its own seek landed (`ownSeekLandings`). A move to pulled progress saves
  nothing, keeping the pulled record's date, and neither does pausing, stopping or switching books
  while the book is still at that place. `PlaybackConnectionControllerTest` runs this over a real
  controller and session (Robolectric). Only starting a book connects to the service again; play and
  pause don't.
- Real-time playback synchronization between UI surfaces (Bar, Overlay, Screen).
- Playing a book from Home's Continue Listening or from its Book Details page (the play button, a chapter, a confirmed chapter switch) opens the full player at once, on the book still loading; the shell clears the expanded flag once nothing plays, so a book that couldn't start never leaves the sheet stuck open.
- Mini player text (`player/MarqueeText`): the chapter title over the book title and author. A line that fits stays still. A longer one rests ellipsized at its start for 3 s, then scrolls its whole text through once at 30 dp/s, its start coming back round 48 dp behind, and rests ellipsized again; it clips at its edges only while it moves and never fades. With animations turned off on the device it stays ellipsized.
- Bookmarks (`domain/bookmark`, `data/bookmark`). Audiobookshelf keeps them on the user, each known by the book and its second (`time`, matched exactly, so a server value is stored and sent back as is; new ones use whole seconds). Read: `GET /api/me` (every server version), which refreshes every book's at once. Write: `POST /api/me/item/:id/bookmark` (an upsert: an existing second just gets the new title), `PATCH` (rename), `DELETE …/bookmark/:time`. Device first: every change writes the `bookmarks` row at once with a `syncState` (SYNCED, PENDING_CREATE, PENDING_RENAME, PENDING_DELETE, which hides it) and a `changedAtMillis` stamp, then a unique WorkManager job (`BookmarkSyncWorker`, `APPEND_OR_REPLACE` so a change made mid-run still goes out) sends pending changes oldest first. A sent change only counts if the row's stamp still matches; 400/403/404 settle it (a 404 delete or rename means it's gone on the server), a 401 ends the run (tried again while a session remains), anything else retries. A change isn't sent with a session that no longer speaks for the signed-in account. A change the device can't store is reported, from the app and the notification, instead of crashing; default titles use plain digits whatever the locale. A read (`RefreshBookmarksUseCase`: when Now Playing loads a book and when its Bookmarks sheet opens, at most every 30 s per sign-in, while changes are sent every time) sends first, then merges (`BookmarkMerge`: the server's copy replaces synced rows and removes ones it no longer lists; pending creates stay, pending renames and deletes win). App start and offline mode turning off schedule the job; signing out first gives it 5 s (`SendPendingBookmarksBeforeSignOut`, the `SEND_BOOKMARKS` logout step), then the wipe clears the table. Now Playing: a fourth footer action, Bookmarks (filled icon once the book has some), opens the sheet (`ui/bookmark/BookmarksSheet`, with `AddBookmarkButton` in its add slot): an Expressive "Add bookmark · 12:34" button bookmarks the current whole second, titled "<chapter> · <time into it>" (`BookmarkTitles`; the book's title stands in without a chapter), with a "Bookmark added · Rename" snackbar; the same second again says it's already bookmarked. Rows (`ui/bookmark/BookmarkRow`) show the title and time in the book; tapping goes there keeping play or pause (asking first, as below); the menu (Expressive `DropdownMenuPopup`) renames (`RenameBookmarkDialog`) or deletes with "Bookmark deleted · Undo". Snackbars can carry one action (`SnackbarAction`). Bookmark feedback comes from `NowPlayingViewModel.bookmarkMessages`; while the Bookmarks sheet is open it shows in the sheet's own snackbar host, since a modal sheet covers the app's. The media notification and lock screen offer "Add bookmark" too: a custom session command (`PlaybackCommands.ADD_BOOKMARK`, offered in `onConnect` only to the media notification, car and watch controllers and trusted apps; it answers once the bookmark is in) shown through `setMediaButtonPreferences` with Media3's own `ICON_BOOKMARK_UNFILLED`; `PlaybackBookmarks` bookmarks the second the player is at (`PlaybackConnection.currentBookPositionSeconds()`) and confirms in a toast. Book Details opens the same sheet from its bookmarks chip, without the add button (its empty state says bookmarks are made in Now Playing), refreshing them as it opens: tapping one plays from it.
- Now Playing preferences (`AppSettings`). How it looks is Appearance's last group, Now Playing (after App icon): the Book cover theme switch, then "Show book progress bar" and "Show wavy progress bar" (`AppearanceAction`). How far its skip buttons jump is the Now Playing page (Settings > Preferences > Now Playing, its row under Appearance; `settings/NowPlayingSettingsScreen`, one Skip buttons group). "Show book progress bar" (off by default) shows the whole-book bar under the cover in Now Playing (`BookArtworkPanel(showProgress)`; Book Details always shows its own). "Show wavy progress bar" (on by default) picks the wavy seek bar or Material 3 Expressive's standard `Slider(state = rememberSliderState(...))`; both seek when a drag ends (`PlayerSeekBar(wavy)`). "Skip backward" (15 s) and "Skip forward" (30 s) are dropdown rows (`DropdownListItem`, Expressive `DropdownMenuPopup` with a `DropdownMenuGroup` of `SelectableDropdownMenuItem`s) offering 5, 10, 15, 30 and 45 s; the full and mini players' skip buttons show and skip by them (`NowPlayingViewModel.seekForward/seekBackward` pass the length to `PlaybackConnection`). A stored length no longer offered reads as the default. The system media notification shows previous/next rather than skip buttons, so it is unaffected. The Preferences and Now Playing settings screens each take a sealed action (`PreferencesAction`, `NowPlayingSettingsAction`).
- The whole-book progress bar (Book Details' progress block, Now Playing's artwork panel) is Material 3 Expressive's thin linear progress indicator (`ui/book/BookProgressBar`): 4dp, round ends, a gap between the listened part and the rest of the track, and a stop dot at the end.
- One Chapters sheet and one Bookmarks sheet for Now Playing and Book Details (`ui/chapter/ChaptersSheet`, `ui/bookmark/BookmarksSheet`), on the screen's surface (`SurfaceBottomSheet`, in the cover's colors where the screen uses them). Chapters: each chapter's download button (`DownloadIconButton`: download, cancel with its progress ring, delete after the shared confirm dialog), the listener's own in primary with the playing equalizer (moving while the book plays) and its "12:20 · 0:28 / 1:27" line; it opens scrolled to their chapter (`chapterListScrollTarget`). A book not started on Book Details has no chapter of the listener's. Now Playing gets its chapter download states from the same helper (`ui/download/ChapterDownloads`: states, download, cancel, the delete target to confirm, delete), and both view models share the bookmark rename, delete-with-Undo and message logic (`ui/bookmark/BookmarkListController`); `ShowBookmarkMessages` puts those messages in the bookmarks sheet's own snackbar host while it's open, else the app's. Picking a chapter or a bookmark asks first on both screens ("Play from “…”? Your current progress will be replaced…", `ui/book/PlayFromConfirmation` and `PlayFromDialog`, tied to the book it was asked for and dropped when another book loads) whenever the listener has a place past the very start: Now Playing then goes there (keeping play or pause, the sheet staying open), Book Details plays from there and opens the player. Picking the listener's own chapter on Book Details just continues. The question comes on every pick, on purpose. Now Playing shows the cached chapters before the network refresh; bookmark messages show only while their screen is started.
- Book Details shows the Expressive loading indicator, pull to refresh's in its colors at four times its size (192dp), in the middle of the page and in the app's colors, until the page can show as it will look: the book loaded, its cover's colors worked out (`CoverScheme.Ready`, also when the cover gives none; not waited for with the Book cover theme off), and its cover and backdrop images loaded into memory as the page will ask for them (`rememberBookImagesLoader`), so they draw on the page's first frame. Then the page fades in (300 ms). It stops waiting after 3 s (`rememberPageReady`), showing whatever has loaded and finishing in place. With nothing cached and the server out of reach (or no session), it says it couldn't load the book, with Retry, instead of spinning.
- Mark finished, Reset progress and Mark not finished (`SetBookPositionUseCase`) set the book's place as if listened to just now, through the same device-first path as playback's saves (queued when the server can't be reached), so they win over older progress either side: finished at the end, not started at 0. A finishing save sends `finishedAt` (when it was recorded, or the earlier time an Undo puts back), which the server otherwise stamps on arrival. A book back at 0 leaves the local Continue Listening shelf, as on the server. If the player has the book it stops first without its last save (`PlaybackConnection.stopWithoutSaving`), which would otherwise land after the change. Each shows a snackbar with Undo, which puts the previous place back the same way. The change and its Undo run on the application scope (`ui/book/BookPlaceEditor`), so both finish after the page closes; one that could be neither saved nor queued puts the old place back and says so, and a server read that started before a change can't overwrite it, nor one that started after it while its save waited to be queued (the page keeps its change, dated, and applies a fetch only when it's newer). The page hears back on the main thread (`BookPlaceEditor` runs in the app scope on `@Named("main")`), and a change a newer save overtook says it wasn't kept. The Undo acts only for the sign-in that made the change (`BookPlaceEditor` hands its sign-in to the Undo, `SetBookPositionUseCase(expectedSignInKey)`): after a logout or another sign-in, the same account's included, it saves nothing and the page says so.
- The book's info comes from the item detail the app already fetches (`?expanded=1`) into the detail cache: subtitle, narrators (the expanded list, else the joined name), the series' own name and the book's number in it (the expanded series, else "Name #7"), genres, published year ("0" counts as none), language and size (the audio files', `media.size`, else the item's), lists kept one per line through `StringListConverters`. The description is kept as plain text, its HTML converted with line breaks kept and entities decoded in one pass, a stray "<" staying text (`htmlToText`); the server's `descriptionPlain` runs paragraphs together, so it is only the fallback.
- The whole book's download button spins only while a download of the whole book runs: every track in its scope asked for (finished, queued, running or failed) and one still running (`bookDownloadUiState`). Downloading single chapters shows on their rows only.
- Playing a book shows it in the player at once (`PlaybackState.isPreparing`) while its detail and resume position load; the book playing before pauses right away. A newer request or a stop cancels one still preparing, and a book that can't play falls back to the book loaded before, saying why in an error snackbar (`PlaybackNotice`, which `NowPlayingViewModel` turns into snackbars): offline with that part not downloaded (offline, a book starts only from a track on the device), the server unreachable or failing, no audio, or gone from the server. Playback that stops on a player error says why the same way, and play after an error prepares the player again, so it retries. Play/pause (mini and full) shows a spinner while the book prepares or buffers (`isBuffering`: buffering while it would play) and stays tappable, pausing a book that buffers. While a book prepares the player still holds the last one: positions read then are null, so a save can't land on the book before, a bookmark asked for then (from Now Playing or the notification) adds nothing and says the book is still loading, and seeks (the bar, skips) are ignored. A chapter or bookmark pick names its book (`seekToBookSeconds(expectedAudiobookId)`): picked in the book still preparing, it's where that book starts once loaded; for any other book it's ignored. Now Playing keeps the book with a pending chapter delete. Play after an error plays the track the player was on from the device when it finished downloading while that track streamed.
- Server-side playback progress sync and resume-from-saved-position.
- Chapter navigation and playback speed control (0.5x–4x).
- The full player's transport sizes its buttons to the row: 12 dp always between buttons; on narrow phones the seek and play/pause buttons shrink together (never below the 48 dp touch target) instead of touching. A seek the player ignores lets go after its timeout; both sliders read "0:30 of 5:00".
- Basic settings and appearance screens.
- Download books and chapters as durable WorkManager work (one unique work per book), tracked per track in Room; cancel and delete from Book Details. A resume checks the server's ETag/Last-Modified and starts over on a mismatch. Deleting a chapter says which other chapters' downloads go with it when they share its audio file, and that the whole book's goes when the book is one file (`DeleteDownloadTargetDialog`, both screens).
- Downloads tab: every book with download rows, across libraries, with its size on disk (partial files included), under a plain "Downloads" heading with no total size. A row menu deletes one book; a long press starts multi-select (select all, delete). Both confirm through the shared delete dialog, which names the book when there is one and counts them otherwise ("Delete 3 downloads?"). Deleting a book that is still downloading cancels it and removes its partial files; a playing book keeps streaming. The header's settings button opens Downloads & Storage.
- Search tab: searches the cached catalog by title and author (case- and accent-insensitive, every word must match, title matches first), across all libraries or only the selected one per the "Search across all libraries" preference. Queries are normalized: folded letters and curly quotes, with optional marks stripped for Latin, Greek, Cyrillic, Arabic and Hebrew. While the list is at the top it stays there as new results arrive above; a new query starts at the top, and a saved scroll position survives a tab switch or rotation. While it covers all libraries, it refreshes every library but the selected one when it opens and whenever the preference is turned back on.
- Root tabs: Home, Library, Search, Downloads (the placeholder search FAB is gone).
- The startup error ("Couldn't load your library") knows about offline mode: with it on, every request fails as a network error, so the screen says offline mode is on and offers "Turn off offline mode" (`SplashViewModel.turnOffOfflineModeAndRetry`, which waits up to 2 s for connectivity to follow, then loads the catalog) instead of a Retry that can't work. It shows when the catalog cache is empty, such as right after a schema change resets the database, while offline mode is on.
- Build and release: `versionCode` is the commit count, so the CI jobs that build APKs (Android CI's
  assemble job, instrumentation, release) check out the whole history, and building an APK in a
  shallow clone warns that its count is wrong; a release built without the signing secrets is a
  debug-signed prerelease. The release workflow skips a day that already has a release, or no
  commits since the newest one, counting prereleases; it fails when it can't read the releases, and
  tags the commit it built. Backups leave out the session, connection settings, downloads and the
  database. Kover floors per module (milestone 07).
- Downloads & Storage settings page, opened from Preferences or the Downloads tab's settings button (back returns there): the Downloads group (Wi-Fi-only and auto-delete download toggles) first, then the Manage storage group with a storage summary whose bar splits Abstrak's downloads, its cache and the device's free space, a divider, and clearing all downloaded media.

## Current Architecture Assessment

### Good Foundations

- Separate modules already exist: `app`, `presentation`, `domain`, `data`, `playback`.
- Domain layer defines repository interfaces and use cases.
- Data layer owns Retrofit and Room implementations.
- Compose UI uses screen ViewModels and `StateFlow`.
- The app already uses local cache instead of depending entirely on the network.
- Root navigation now uses Navigation Compose.
- Session storage is app-private SharedPreferences (`session_store`), kept out of backups; the app doesn't encrypt it itself.
- Hardcoded dispatcher usage has been replaced in the main repository and coordinator paths.
- The application scope (`@Named("application_scope")`) logs a job that fails unexpectedly instead of crashing the app, so one failed save or Undo doesn't take the rest down.
- One snackbar for the whole app: `SnackbarController` (a singleton ViewModels inject; composables use `LocalSnackbarController`) queues typed messages and `AbstrakApp` shows them in `AbstrakSnackbar`, above the player so they stay visible with the full player open, clearing the mini player and navigation bar. Types follow Material 3: info uses the standard inverse surface, error the error role, and success (green) and warning (orange) are Material custom color roles (`AbstrakExtendedColors`: seeds harmonized with the theme's primary, dynamic or not, then the error role's tones), each with an icon TalkBack names. Refresh failures, login and server errors, failed deletes, and a book that couldn't play or stopped on an error are errors; offline, no audiobook library, an expired session and the ebook tap are warnings; deleted downloads and a cleared download store are successes; the player moving a book to where another device got to is info.
- Playback is service-backed via a Media3 `MediaLibraryService`, not embedded in a screen ViewModel.

### Important Weaknesses

#### 1. Playback works offline too, but is not yet complete

Playback is implemented with Media3 (ExoPlayer + `MediaLibrarySession`), with the core extracted into the `:playback` module (`PlaybackService`, `PlaybackConnection`, `PlaybackState`) and exposed to the now-playing surfaces. Progress syncs with the Audiobookshelf server: the resume position merges server and queued device progress on play, and progress is saved once a book has played 15 s, then every 15 s while playing plus on pause, seek, chapter jump, book switch, stop and playback end; saves made offline queue and sync in the background (see Implemented Features). Downloaded tracks play from the device. Chapter navigation and speed control (0.5x–4x) work. Still missing:

- No playback queue/queue-source model or queue UI (tracks play in order; no queue management).

Impact:

- Resume across sessions and devices works online and offline; offline listening reaches the server once the device is back online.
- The player is usable but not yet a complete listening experience.

#### 2. Downloads play from the device

Books and chapters download through WorkManager into app storage, with per-track rows in Room, and the Downloads tab manages them. Playback reads every downloaded track from its file (`ResolveLocalTracksUseCase` over `DownloadRepository.localFileForTrack`; the player's `DefaultDataSource` reads file URIs and sends the rest to the authorized HTTP stack) and streams the others. Logout deletes downloads through `DownloadStore`.

Impact:

- A downloaded book plays offline; a partly downloaded one plays its downloaded tracks.
- Deleting a download of the loaded book never breaks playback: the player watches the book's
  download rows, swaps a deleted track behind or ahead of the playhead to streaming in place
  (`replaceMediaItem`), and reloads at the same spot when the deleted track is the one playing.
  Auto-delete of finished chapters only ever removes tracks behind the playhead. A chapter counts as
  finished when it was listened past, not seeked past (a seek restarts the sample the player
  compares), and playing off the end of the book finishes the last one.

#### 3. Catalog detail data is cached, but still needs richer playback semantics

The audiobook detail screen observes a Room-backed expanded detail model and refreshes item detail from the server. Chapters and ordered remote tracks are cached locally, which gives playback a stable catalog source.

Impact:

- Playback resolves cached detail and remote track URLs from the repository layer.
- Bookmarks are cached and queued in the `bookmarks` table (see Bookmarks below).

#### 3.5 Session lifetime is now handled centrally

Audiobookshelf 2.26.0+ issues short-lived JWT access tokens with a longer-lived refresh token.
Token rotation is centralised in `SessionRefreshCoordinator` (domain) and driven from an OkHttp
`Authenticator` (`data.network.TokenAuthenticator`) plus a proactive `GetValidSessionUseCase`
that rotates an expired token before a request rather than after it 401s.

Rules that must be preserved:

- Only the coordinator clears the session, and only when the server definitively rejects the
  refresh token. Transient failures must never log the user out.
- Session writes compare and set: the coordinator saves or clears only if the session is still
  the one it refreshed (`replaceSessionIfCurrent`, `clearSessionIfCurrent`), so a refresh that
  finishes after a logout or another sign-in can't bring the old session back
  (`TokenRefreshResult.Superseded`), and it returns the session it put in. Tokens it rotated map
  to their sign-in, so requests that 401 together share one refresh.
- Every sign-in has its own id (`LoginSession.signInId`, kept through refreshes; `signInKey`
  falls back to the account for older sessions). Server data a request brings back is written
  only while its token speaks for the current sign-in (`SessionOwnership`, checked inside the
  write's transaction by `withTransactionIfOwned`), so a late answer after a logout or another
  sign-in, even to the same account, writes nothing. Delayed actions carry the sign-in they were
  made for (Book Details' Undo).
- An expired session is shown only when it is actually gone (`GetValidSessionUseCase` returns null
  after a 401/403); it never logs out or clears data. A refresh that finds its session replaced by
  another sign-in (`Superseded`) hands back no session either, so a caller carrying work for the
  replaced one (a playback save, queued progress it read) stops instead of sending it as the new
  sign-in. Local data belongs to the account that wrote it (`SessionStore.dataOwner`, kept through a
  cleared session): signing back in as that account keeps it and sends what it queued meanwhile;
  signing in as another clears it first (`ClearAccountDataUseCase`) and doesn't sign in when that
  fails (the login screen says so). A logout whose wipe failed keeps the owner, so the next account
  must clear the data first.
- What this guarantees: another account never opens over data that wasn't cleared, and server
  answers and progress writes made for one sign-in don't land in another's data. It doesn't
  isolate storage per account, and a progress save that was still waiting when its session ended
  is dropped rather than kept for that account.
- Services get a `Call.Factory` that reads the current OkHttp client on every call
  (`ManagedOkHttpClients.apiCallFactory`/`authCallFactory`). Clients are still built under that
  class's monitor; what keeps a rebuild from deadlocking startup is that nothing invalidates a
  cached service or takes a second lock while it's held (the invalidation callbacks are gone).
- The authenticated OkHttp client and the auth client (login / server check / refresh) are
  separate on purpose. See `NetworkModule`.
- Cache fallbacks must not absorb `CatalogError.AUTH`: a 401/403 reports AUTH even with a cache;
  serving stale content over a dead session is what made an expired token look like a working
  signed-in app. Progress is the exception: a 403 there means the book is no longer the user's,
  which no sign-in fixes, so it reads as NOT_FOUND (no progress, a save turned down for good).

#### 4. Catalog sync is still app-process scoped

Catalog refresh is still coordinated from `Application` with an application-scoped coroutine pattern. Downloads and progress sync, which must survive the process, already run as WorkManager work.

Impact:

- Catalog refresh has no durable retries or process-death-safe work; a sync that is due reruns when the app next starts, comes back to the foreground or comes back online.

#### 5. The module layout is cleaner, but still transitional

Session persistence lives in `:data` (`SessionDataStore`, app-private SharedPreferences) with contracts in `:domain/session`. Playback core is already extracted into `:playback`, with now-playing UI in `presentation.player`, but the app still uses broad modules like `presentation` and `data` rather than feature-oriented or capability-oriented splits. Inside `presentation`, packages are layered (`designsystem`, `ui`, features, `navigation`) and `PackageDependencyTest` enforces the boundaries, so feature modules can be split out later without untangling imports first.

Impact:

- Acceptable for the current project size.
- No further playback extraction is needed before Auto and Wear; new surfaces should reuse `:playback` plus the domain playback rules.

## What Was Improved Recently

- Startup/auth/catalog state separation.
- Dedicated authenticated catalog error route instead of routing failures back to auth.
- Root Navigation Compose graph.
- Session storage owned by `:data` (`SessionDataStore`), kept out of backups.
- Safer debug logging for authenticated traffic.
- Injected dispatchers and better coroutine cancellation handling.
- One-off UI events with an explicit delivery: app snackbars and download/storage events through a `Channel` (they wait for a collector), bookmark messages through a `SharedFlow` (dropped while no screen shows them).
- `ConnectivityObserver` moved out of `data` contract ownership.
- A glance-mode detail overlay, since replaced by the Book Details page (`AppRoute.BookDetails`).
- Chapter loading from server item detail.
- Room-backed expanded audiobook detail cache with chapters and ordered remote tracks.
- Server-backed Continue Listening shelf sync cached locally for Room-first home reads.
- Presentation UI files have been split into screen-specific and component-specific Kotlin files for home/catalog, detail, and now-playing surfaces.
- App navigation, route definitions, transition helpers, root bottom navigation, and now-playing scaffold state have been extracted from `MainActivity` into a dedicated `presentation.navigation` package.
- Real Media3 playback wired behind the detail `Play` action, with a background media session service and now-playing surfaces synchronized through shared playback state.
- Continuous mini-bar-to-full-sheet transition: one hoisted bidirectional `SheetDragState` (offset + expansion fraction with a unit-tested settle policy) drives a unified sheet that morphs from the mini card (16dp corners) to full-bleed, with a staged mini/full handoff and parallax; tap-to-expand/minimize behavior is preserved. Both surfaces share one cover-tinted background; the mini shows the chapter title over "book - author" with 15/30 seek buttons; the nav bar slides away with expansion.
- Centralised access-token refresh: `SessionRefreshCoordinator`, an OkHttp `Authenticator`, JWT
  expiry tracking on the stored session, and proactive rotation via `GetValidSessionUseCase`.
- The login form remembers the last server URL and protocol across logout, so signing back in
  does not start from a blank field.
- Logout is a single ordered flow that always signs out (`LogoutUserUseCase` in domain, Hilt-bound
  cleaners per module; every step runs even when one fails): stop playback with an awaited progress
  flush, clear the session, delete downloads, clear Coil cover caches, wipe the Room catalog, then
  forget the data owner (`FORGET_DATA_OWNER`, its own step in `LogoutResult`). A wipe that fails
  leaves the data the account's, for another account's sign-in to clear first. The Profile page and
  the startup error's sign-out run it (an expired session doesn't); the Profile page shows a
  Material3 confirm dialog with logout progress. The remembered server URL and app settings survive,
  except offline mode, which turns off.
- Continue Listening cards show time left at 1x (`"5h 30m left"`), computed from cached
  per-book positions; grid cover art is square with 4dp rounded corners.
- Presentation layering (plan `2026-10-26-compose-component-modularization.md`): a
  `designsystem` package (theme tokens, list items, headers, sheets, dialogs, pickers) and a
  domain-aware `ui` package (covers, chapters, downloads, catalog cards, formatters) shared by
  the features. Every destination is a route plus a stateless screen; the player runs under a
  scoped `PlayerTheme` and its sheet morph is a pure, tested function; Book Details reads the
  cache before refreshing, and Continue listening always plays.
- Pre-release schema policy (`best_practices.md`): Room stays at version 1 and changes in place —
  no migrations, migration tests or exported schemas. `fallbackToDestructiveMigration`
  covers version mismatches, and `ResettingOpenHelperFactory` (wrapping Room's open
  helper) starts the database over only when Room itself refuses the file's schema (an
  `IllegalStateException` with one of Room's messages): a schema changed in place at the same
  version (its identity check), a file it can't validate, or a migration that's missing or
  leaves the schema wrong. Anything else (a full or failing disk, a locked or read-only file, a
  generic SQLite error, a bug in a callback) fails the open and keeps the file with its unsent
  progress and bookmarks. No reinstall needed; the catalog refetches, and the startup storage
  sweep removes the downloads whose rows went with it. Decided: no separate database for the
  progress and bookmark queues; migrations start at the final release (milestone 07), and until
  then a schema reset can drop unsent changes.
- Downloads and Search tabs. Deleting a book's download now removes its rows before stopping
  its work (as a cancel does), so a racing worker finds its row gone and drops its temp file.
  Search reads Room only; the "Search across all libraries" preference lives in app settings
  next to the appearance settings. No schema version change.
- Downloads have no paused state (milestone 4's model minus paused). Cancelling a book or a
  chapter deletes its unfinished rows and `.part` files before stopping any work, so a racing
  worker finds its row gone and skips; finished tracks stay on device. The notification
  action is Cancel too.
- Review pass on the Downloads and Search work: one downloads API (the parallel summaries
  path is gone), one delete dialog, one byte formatter, `AudiobookListCard` built on
  `AudiobookListRow`, a shared dropdown menu style, shared root-tab chrome
  (`RootScreenSurface`, `RootHeaderDefaults`), and the tab order defined once
  (`rootNavItems`). `StorageMeter` (`:data`) measures the cache once per collection and the
  device's free space for `observeStorageUsage`. Download deletes run on the application
  scope and a multi-select delete starts them all at once, so leaving the screen mid-delete
  can't leave books or files behind. The theme defines the M3 fixed color roles.
  `:app` lint passes again: WorkManager's foreground service type lives in `:data`'s
  manifest. Shared test fakes live in `:domain`'s testFixtures, which `:presentation`'s
  tests use too.
- Failed downloads no longer overstate their size: when a corrupt resume discards the temp file, the row's `bytesDownloaded` is set to 0 in the same update; rows that keep a partial file for a later resume keep their bytes.
- Deleting downloads on a full disk no longer crashes: the row delete frees space once and retries once on `SQLiteFullException`; a delete that still fails says so, in one message when only some failed ("Couldn't delete 1 download. Deleted 2 downloads.", each count with its own plural), and clearing all downloads reports its failure the same way.
- Search queries are normalized (folded letters and curly quotes; optional marks stripped per script, including Arabic and Hebrew), the results list stays at the top as new results arrive above, a new query starts at the top, and a saved scroll position survives a tab switch or rotation.
- Book rows grow with large text instead of clipping: the row is minimum-height rather than fixed-height, and the cover keeps its fixed size, centered.
- Download and storage events use a `Channel` instead of a `SharedFlow`, so an event sent with no collector waits instead of being dropped; `ObserveAsEvents` takes any `Flow`. The Downloads & Storage page waits for its first combined state, the search scope stays unknown until the setting loads, and Search takes focus only once (a saved flag survives rotation and tab switches).
- The list-to-UI mapping in `DownloadsViewModel` and `SearchViewModel` runs on the injected default dispatcher (`flowOn` before `stateIn`).
- The Downloads tab header is a plain heading with no total size, and the Downloads & Storage page is reordered: the Downloads group first, then the Manage storage group with the storage summary, a divider, and clear-all.
- The theme preference also sets the system's per-app night mode (API 31+, `applyAppNightMode`), which the splash screen is drawn with, so the splash follows the app theme from the next cold start. `AbstrakApplication` keeps the two in step without blocking startup; a change recreates the activity.
- Server URLs are checked by the HTTP stack's own parser: `ServerUrlValidator` in domain, implemented over OkHttp's `HttpUrl` in data (also refusing user info, a query, a fragment, or a mistyped scheme such as `ftp://`). Connect stays disabled for an invalid URL and the field says why; a pasted URL is trimmed.
- A completed download that can't play (its file empty, unreadable or not a file, or the server's file replaced since) counts as missing everywhere: the repository reports it as failed to the screens (Book Details, the Downloads tab), playback streams that track, downloading again replaces it, and the start-up storage check prunes the row.
- Navigation transitions follow Material motion, set once on the nav host (`navMotion` in `NavTransitions.kt`): fade through between root tabs, and shared axis X (30dp, mirrored in RTL) for everything else — forward on navigate, backward on pop and on landing on login (logout). The direction comes from which transition lambda runs, not from tab indices, so a tab and the settings page it opens slide the same way.

## Current Product Fit

### Good enough for current scope

- Login and server validation.
- Logout with full local wipe (session, caches, downloads).
- Initial catalog browsing.
- Basic cached library experience.
- Detail-oriented catalog browsing.
- Streaming playback of selected audiobooks with background controls.

### Not ready yet for future scope

- Playback queue management.
- Android Auto.
- Wear OS.

## Recommended Immediate Priorities

1. Introduce a playback queue/queue-source model plus queue UI on top of the cached tracks.
2. Finish polishing the main authenticated browsing shell across `Home` and `Library` (the Library's Authors section was removed), including filtering and sort affordances (search shipped as its own tab).
3. Keep reusing the `:playback` module for Android Auto and Wear OS — no further extraction needed.
