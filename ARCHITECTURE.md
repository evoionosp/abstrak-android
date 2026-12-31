# Architecture

This document describes how Abstrak is built: the system around it, its modules, how data moves
through the app, and the decisions behind it. The rules that keep it this way are in
[AGENTS.md](AGENTS.md).

## System overview

Abstrak talks to one Audiobookshelf server at a time: it signs in, mirrors the catalog into a local
database, streams or downloads audio, and syncs listening progress and bookmarks back. It plays
audiobooks only: podcast libraries are skipped, and items without audio (e-books) show grayed out. Playback runs in
a Media3 service, so the phone UI, the media notification, headsets and future car and watch surfaces
all control the same player.

```mermaid
flowchart TB
    server[("Audiobookshelf server<br/>REST API, audio files, covers")]

    subgraph phone["Android phone"]
        subgraph abstrak["Abstrak app"]
            ui[":presentation<br/>Compose UI and ViewModels"]
            connection[":playback<br/>PlaybackConnection<br/>MediaController side"]
            service[":playback<br/>PlaybackService<br/>MediaLibraryService + ExoPlayer"]
            domain[":domain<br/>use cases and rules"]
            data[":data<br/>repositories"]
            room[("Room database<br/>catalog, progress, progress queue,<br/>downloads, bookmarks, listening")]
            prefs[("DataStore and SharedPreferences<br/>session, settings")]
            files[("Downloaded audio<br/>app storage")]
            work["WorkManager<br/>downloads, progress sync,<br/>bookmark sync"]
        end
        system["System media controls<br/>notification, lock screen,<br/>headsets, Bluetooth"]
        auto["Android Auto host<br/>planned"]
    end

    subgraph car["Car with Android Automotive OS, planned"]
        center["AAOS media center"]
        carApp["Abstrak automotive build<br/>same playback core"]
    end

    ui --> domain
    ui --> connection
    connection -- "commands, state" --> service
    connection --> domain
    data -. implements .-> domain
    data --> room
    data --> prefs
    data --> work
    work --> files
    data -- "HTTPS" --> server
    work -- "downloads, sync" --> server
    service -- "streams" --> server
    service -- "plays" --> files
    system -- "media session" --> service
    auto -. "browse and control" .-> service
    center -. "browse and control" .-> carApp
    carApp -.-> server

    classDef planned stroke-dasharray: 5 5
    class auto,center,carApp planned
```

- The phone UI never touches the player directly: it sends commands through `PlaybackConnection`,
  which owns a `MediaController`, and reads `PlaybackState` back as a flow.
- Other controllers (the notification, the lock screen, headsets, Bluetooth, and later Android Auto)
  connect to the same `MediaLibrarySession` that `PlaybackService` hosts. The session's player is
  `SessionPlayer`, a wrapper around ExoPlayer that makes their skip buttons jump the app's skip lengths, or
  go by chapter, through the same `ChapterNavigator` as the app's own buttons.
- On Android Automotive OS the app runs in the car itself, as its own build of the same playback
  core, and the car's media center is its client.

## Modules

```mermaid
flowchart LR
    app[":app"] --> presentation[":presentation"]
    app --> playback[":playback"]
    app --> data[":data"]
    app --> domain[":domain"]
    presentation --> playback
    presentation --> domain
    playback --> data
    playback --> domain
    data --> domain
```

| Module | Responsibility |
|---|---|
| `:domain` | Pure Kotlin. Models, repository and store interfaces, use cases, and the rules every surface shares: progress ordering and merging (`ProgressReadOrder`, `ProgressMerge`, `ProgressSyncPolicy`), playback position and chapter math (`PlaybackPositionCalculator`, `ChapterSkipPolicy`), sync eligibility (`LibrarySyncPolicy`), session ownership (`SessionRefreshCoordinator`, `SessionOwnership`), and the logout flow (`LogoutUserUseCase`). |
| `:data` | Implements the domain interfaces: Retrofit services for the Audiobookshelf API, the Room database, DataStore and SharedPreferences stores, the OkHttp clients (`ManagedOkHttpClients`), WorkManager workers for downloads, progress, bookmarks and listening, connectivity, offline mode and local network access, and diagnostics (the log file, crash and app exit records, and the report). |
| `:playback` | The playback core: `PlaybackService` (a Media3 `MediaLibraryService` with ExoPlayer), `PlaybackConnection` (the `MediaController` side, with a class in `playback.connection` for each of its jobs: loading and resuming books, saving progress, following the server's place and downloads), `PlaybackState`, chapter and seek skips for every controller (`ChapterNavigator`), the sleep timer, what controllers outside the app get (`SessionPlayer`, the notification's buttons and its bookmark command), and the last book's return after the app closes (`PlaybackSessionCallback`'s playback resumption and `PlaybackButtonReceiver`). Surface-agnostic: it has no UI. |
| `:presentation` | The phone UI: Compose screens and their ViewModels, the theme and design system, navigation, and the now-playing surfaces (mini player, full player, sheets). |
| `:app` | The application shell: `AbstrakApplication`, app-wide coordinators (catalog sync triggers, changes still to send, downloads and covers to pick up again, the theme, the launcher icon switch), dispatcher and application-scope providers, and DI wiring that needs every module. It installs the crash recorder and plants the log trees. It also holds the build flavors: `play` for Google Play and `foss` for F-Droid. |

Inside `:presentation`, packages are layered and `PackageDependencyTest` keeps them that way:

```mermaid
flowchart TB
    navigation["navigation<br/>app shell"] --> features
    features["features<br/>home, library, search, downloads,<br/>bookdetails, player, settings, auth, ..."] --> ui
    features --> designsystem
    ui["ui<br/>domain-aware shared pieces"] --> designsystem["designsystem<br/>theme and generic components"]
```

Features never import each other, so any of them can become its own Gradle module later without
untangling imports first.

## How data flows

### Sign-in and session

1. The login screen checks the server first (`/ping`, `/healthcheck`, `/status`) through the
   unauthenticated client, and signs in only with the address that check passed for. On Android 17, a server on the
   local network needs local network access first (below).
2. `POST /login` returns an access token and a refresh token. They are stored as a `LoginSession` with
   its own sign-in id, in app-private storage that backups leave out.
3. Every API request goes through the authenticated client. `GetValidSessionUseCase` rotates an
   expired token before a request, and `TokenAuthenticator` handles a 401 after one. Both go through
   `SessionRefreshCoordinator` (`POST /auth/refresh`), which saves the new tokens only if the session
   is still the one it refreshed. Covers and streams load on copies of that client, which add the token to
   requests to the session's own server (`SessionTokenInterceptor`).
4. Local data belongs to the account that wrote it. Signing in as someone else clears it first.
   `SaveSessionUseCase` publishes the session under `AccountDataLock`, the same lock that guards the progress and
   bookmark queues' ownership checks and acknowledgements.
5. Logging out runs `LogoutUserUseCase`: stop playback (flushing progress), send queued bookmarks and listening,
   clear the session, delete downloads, clear cached covers, wipe the catalog, forget the last book,
   then forget whose the data was. `SessionChangeLock` holds session saves until the whole logout, cleanup included,
   finishes, even for the same account. When a session expires, the data stays and the app asks to sign in again.

Connection settings (custom headers, a client certificate, a custom user agent, and an option to trust
a self-signed server) apply to both OkHttp clients, which `ManagedOkHttpClients` builds and keeps
current. Custom headers that are still invalid after cleaning, or invalid when read from storage, stay out of requests.

Servers on plain HTTP work too: the app allows cleartext traffic, since a self-hosted server on a home
network often has no TLS.

On Android 17, reaching a server on the local network needs local network access, a permission the user grants.
What's local is the platform's own rule (`LocalNetwork`): the subnets of the device's own addresses, multicast and
broadcast, so a server beside the phone on its Wi-Fi is, and one behind a router or on the internet isn't. Without
access, the clients turn a request to a local host away at once (`LocalNetworkGate`), where Android would drop it after
the connect limit, and the server doesn't count as out of reach. The app asks with Android's dialog at sign-in when
the server check is held back, carrying on at once if it's granted and saying why if not. Signed in, it asks at a launch
only when the server is on the local network and access is missing, and otherwise with a prompt that offers Allow, or
the app's settings once Android won't ask; it keeps that answer, out of backups, until access is granted. Granting it
refreshes the catalog, as the network coming back does.

A request is let go at its kind's time limit (`ServerCallLimits`): 20 s for a small answer from the API,
5 minutes for a whole library's books, 15 s for a cover; a stream has 10 s for each read. Downloads and streaming
have no limit on the whole call. Covers and streaming load on clients of their own, so what a hung server holds of
them never keeps the API's requests waiting.
A request that times out or can't connect marks the server out of reach for a minute
(`ServerReachability`): what the user waits for skips its wait for the server meanwhile, and asks
anyway in the background. A pull to refresh, the startup error's Retry and Turn off offline mode, Play of a book
whose details aren't on the device and a retry in Book Details still try, once, for 5 s per request. A catalog
refresh keeps that short limit through token renewal and the rest of the refresh if it starts out of reach.
A short request that gets a 401 waits for renewal only for the time left on that request. Background work keeps
its limits. The next answer, or the network coming back, ends the wait.

### Startup and the first screen

1. The system splash stays up while `SplashViewModel`'s `StartupState` is `Starting`. It waits only for
   what is on the device, for at most 3 seconds: the stored session (read, never refreshed), the stored
   theme, Home's shelves and listening stats, what can play offline (`CatalogAvailabilitySource`: the network, offline
   mode and the downloaded books, which `DownloadedBooksSnapshot` keeps in memory for the whole app), and
   the sign-in's last book coming back into the mini player
   (`LastBookRestore`) with what the mini player draws of it (`NowPlayingReadiness`): Now Playing's
   state, with the book's chapters and the settings it draws, the cover and the cover's colors. A slow
   disk or a broken database ends the wait at 3 seconds, on Home's loading state, and without a mini
   player rather than one drawn with defaults.
2. `HomeShelvesSnapshot` reads Home's shelves once for the whole app (`ObserveHomeShelvesUseCase`: the
   libraries, the shown library's books, its Continue Listening and its sync status) and keeps them in
   memory, mapped off the main thread. The splash waits for it, and Home and the Library tab start from
   it, so their first frame is the library itself. `NowPlayingViewModel` keeps Now Playing's state from
   the start and tells `NowPlayingReadiness` once it's read for the book in the player; the readiness
   then decodes the device's copy of the cover and generates its color schemes, so the mini player's
   first frame is the book itself, chapter, skip lengths and colors included. The app shell draws the
   bottom bar and the mini player above it on that same frame, without waiting for the back stack or
   for the sheet's measurements: the mini player's height, which grows at large text, comes from its text styles.
3. Nothing on the way touches the network. `CatalogSyncCoordinator` refreshes the catalog in the
   background, token refresh included, at each sign-in and whenever the device comes online. A library
   that never synced gets its first sync there, while Home shows it loading and the cloud on the profile
   button shows the sync.
4. The startup error screen shows only when the device has no library and none can load now (offline,
   or the first load failed), with Retry, Turn off offline mode and Log out.

What Home and the Library tab draw from the catalog is a `ScreenState`: `Loading` until the device
answers or while a library's first sync runs, drawn as placeholders in the final layout; `Content`,
which a refresh, a sync or a failed sync never replaces; `Empty` only after a finished sync found
nothing; and `Error` for a library that never synced and can't sync now, which says so and offers
another library. `CatalogRefreshTracker` tells the library list's first load apart from a server that
has no audiobook library. The cloud on the profile button's corner is the only sign of a sync.

Pages opened later start the same way, from what the device has, read before they draw: Book Details from what a tap
read of the book (see Catalog), the settings pages, Search and Home's offline note from the app's copy of the settings
(`AppSettingsSnapshot`, `ui.settings`), read at startup with the theme, the Downloads tab and the storage page from the
app's copy of the downloads (`DownloadedBooksSnapshot`), and Search's scope from Home's shelves. The Downloads tab
keeps its state current from the start. A figure measured on the disk (the storage page's) draws as a placeholder
in its final layout until it's in.

### Catalog

- Libraries and their books sync from `GET /api/libraries` and `GET /api/libraries/{id}/items` into
  Room. Every screen reads Room, so the catalog shows at once and offline.
- Automatic syncs run at each sign-in (app start included) and when the app comes back, when the
  network returns, on a library switch and from Search, but only if the library's last sync is 24 hours
  old (`LibrarySyncPolicy`,
  through `SyncLibraryBooksUseCase`). Ordinary syncs take one slot. Pull to refresh syncs any time. There is no
  scheduled background job; `CatalogSyncCoordinator` in `:app` listens for the triggers.
- Refreshes are single-flight: one asked for while the same one is on its way joins it. A pull to
  refresh during an automatic sync normally joins it too. A short try skips both the sync on its way and the sync slot.
  A successful answer lands unless a later-started sync already saves a snapshot; a failure never discards one.
  Library lists apply in request order, so an older reply, an empty one included, never replaces a newer one.
- How the Library tab shows a library (`LibraryView`: grid or list, finished books hidden, grouped by series, the
  sort) is an app setting, changed in the sheet behind the button beside its name. `LibraryView.arrange` (`:domain`)
  arranges the books on the device, so it works offline. Home's shelves and the library's stats don't follow it.
- Where the user is in every book, finished or not, is kept on the device (`book_progress`), read from
  `GET /api/me` on every trigger, alongside the library's books, since it follows listening on other
  devices. A 401 or 403 from `/api/me` leaves that progress in place and makes the refresh fail while the session stays.
  Each library's Continue Listening is its books in progress there, but those taken off it on the server, and its cards
  show each one's time left, offline too.
- Home's other two shelves are picked in `:domain` (`ShelfPicks`), 12 books at most, as Audiobookshelf picks its own:
  Recently Added is the library's books with audio, the newest added first (each item's `addedAt`, which the sync
  keeps; a book with no date comes last). Discover is a pick of the books with audio not started or finished, by the
  device's progress records, seeded with the library and the local date. It picks again at local midnight and reads
  the date on each shelf update. Home leaves either shelf out when it's empty.
- Book Details opens on what the device has of the book. A tap on a book's card, row or the player reads it first
  (`BookDetailsReadiness`): the catalog's copy, the detail from an earlier open, its progress record, bookmarks and
  downloads (`BookDetailsSnapshot`), the device's copy of the cover and the cover's colors. The page opens once they're
  read, or after 300 ms on a slow device, and its view model starts from them, so its first frame is the book itself. A
  book never opened shows the catalog's copy (title, author, cover, length) at once, with placeholders in their final
  layout for the rest until the detail comes, or at once a note that it can't come while the server is out of reach.
  The detail comes from `GET /api/items/{itemId}` (expanded) unless the device has details of the catalog's version
  (the item's `updatedAt`, which the library's sync and the detail both keep). The page follows the catalog's title,
  author and cover, and keeps the cached detail on screen while that version loads.
  A missing or stale detail retries when the server answers again or the device comes online. If a load is in flight,
  recovery waits for it and tries again only if it fails and the detail is still missing or stale, at most once until
  the network comes back, so a stalled answer can't keep a load going. Bookmarks and
  downloads stay current even off screen. The detail brings the description, narrators, series, chapters and ordered
  audio tracks. Mark finished uses the length from the detail, or the catalog's, then the progress record's if
  neither supplies one. Its place and whether it's finished come from the device's progress record; the book's own
  progress (`GET /api/me/progress/{itemId}`) is read alongside and updates it when the record wins. The description is
  kept as the server's HTML and drawn with Compose's `AnnotatedString.fromHtml`; only its `http` and `https` links are
  tappable.
- Search runs on the cached catalog only.
- Covers load through Coil, on a client of their own, from the device's copy first: Audiobookshelf's covers carry
  no cache headers, so the copy is used as it is, and a cover's address carries when its book last changed (`ts`), so
  a changed book's cover comes anew. While the server is out of reach they come from the device only. A book without a
  cover, or whose cover can't load, gets a generated one; failed covers load again on a non-cover answer, a full cover
  response that confirms recovery, the network coming back or a grant of local network access. A minute out of reach
  without an answer also prompts a retry, held until the app is on screen if it's away (`CoverReloads`); a cover's
  headers alone don't cancel it.

### Listening stats

- `GET /api/me/listening-stats` adds up every listening session of the account on each request, whichever app they came
  from. The device keeps the last answer (`ListeningStatsStore`, a DataStore file of its own, out of backups):
  the totals and the days the charts show. The number of finished books comes from the device's own progress records.
- `ListeningSnapshot` keeps it in memory for the whole app, and the splash waits for it, so Home's card and the Your
  Stats page have it on their first frame. Until the server has answered once, Home has no card.
- `RefreshListeningStatsUseCase` reads it again after each background catalog refresh and when the app comes back, if
  the copy is 15 minutes old, and always on a pull to refresh and as Your Stats opens. A read that fails keeps the copy
  and says nothing.
- Audiobookshelf counts listening only from sessions, never from progress saves, so the app reports its own.
  `PlaybackConnection` measures what is heard once a second (`ListeningMeter`: time spent, whatever the speed, with no
  seek in it) and `RecordListeningUseCase` keeps it in Room as sessions (`listening_sessions`). A session goes on
  through short pauses and ends with its book, its day, a 5-minute pause or an hour of listening.
- `ListeningSyncWorker` sends the ended sessions once online (`POST /api/session/local-all`), as `SyncListeningUseCase`
  says. Until then the phone adds them to the server's answer, so the stats are right at once and offline.
- `ListeningStats` (`:domain`) works out the week, the best day and the year from it, for the date where the device is.

### Playback

1. A screen asks `PlaybackConnection` to play a book. The player shows it at once as preparing.
2. `PlaybackConnection` loads the book's detail and tracks (`PreparePlaybackUseCase`), swaps in downloaded
   files for tracks that have a usable download (`ResolveLocalTracksUseCase`), and picks where to start
   (`ResolveResumePositionUseCase`): the device's own place, or the server's when it's newer and comes
   within 1.5 s, not waited for at all while the server is out of reach. A slower answer is followed once
   the book plays (`LateServerPlace`), until the listener seeks, skips or switches books: a paused book
   moves to a newer place, and a book playing jumps ahead to it, or stays and offers to go back. The
   phone's own saves coming back from the server don't count. The last book's save isn't waited for: it's
   queued, and sent in the background. Play after a pause of more than a minute asks the server the same
   way, as another device may have moved the book on meanwhile. So does a skip back or forward after such a
   pause, even one made while Play still waits for the answer: it lands at once, and is saved once the
   server has answered, made again from another device's newer place if there is one, which it says, so a
   rewind on a phone left paused doesn't take every device back.
3. It hands the media items to `PlaybackService` through the `MediaController`. ExoPlayer reads
   downloaded files from disk and streams the rest on a client of its own, with audio focus, a pause when
   headphones disconnect, and a network wake lock while streaming. A stream that fails before the book played
   isn't tried again, so the player says at once that it couldn't reach the server; once the book has played,
   the player keeps trying while it plays on from what it has, and says so after 10 s of failed loads.
4. `PlaybackState`, the book shown with one `PlaybackStatus` at a time, flows back to the mini player, the full
   player and Book Details. The media notification and lock screen come from the Media3 session: skip back and
   forward buttons that jump the app's skip lengths (previous and next chapter instead, if the listener picks
   that in Settings) and an "Add bookmark" button, with the device's copy of the cover, which the server is asked
   for only while it's in reach. A headset's or car's previous and next do the same as those skip buttons.
   Every controller's chapter skips go through `ChapterNavigator`, so quick presses move one chapter, and
   skips by the skip lengths go across audio files and add up. A stop from an outside controller saves the place
   without a second save for the same pause, and keeps the last book; the app's Stop forgets it.
5. A book in the player follows its progress record on the device: when a refresh, or a queued save's check,
   brings a newer place from another device, a paused book moves to it. Book Details shows the player's place
   while it's the newest (`PlaybackState.placeUpdatedAtMillis`), so a book finished elsewhere shows finished.

### The last book

- The account's last book (`LastBookStore`) is kept in `session_store`. An app load records the place it starts
  from with that place's own date; progress saves move it. A sign-in to the same account keeps the last book, as
  it keeps the account's other data on the device.
- At each sign-in, the app's start included, `PlaybackConnection` shows it in the mini player, paused,
  from the device alone (`RestoreLastBookUseCase`): the catalog and chapters on the device, at the
  newer of the device's own place and its progress record's. A book already in the player stays. The
  splash waits for that sign-in's last book and for what the mini player draws of it, so it is there in
  full on Home's first frame, after signing in again as after a launch; the player stays off the
  sign-in screen meanwhile. Nothing is loaded and nothing is asked of the server until play, which
  resumes it as any book, from the place shown. While it shows, a newer place from the server moves
  it, as it does a paused book.
- A finished book (finished on another device too, when its progress record says so), a book gone from
  the catalog or the server, another account's book and a book the listener stops in the app don't come back.
  Logging out and switching accounts forget it; an expired session only stops the player, so signing in
  again brings it back.
- A play from outside the app with nothing loaded (a headset, a car, the system's media controls)
  asks the session for playback resumption. `PlaybackSessionCallback` gives the player the last book
  at its place, from the device alone, or only what the book is when the system's resumption controls
  ask, with its cover from the device's image cache when it's there. While the app isn't running, a headset's play reaches `PlaybackButtonReceiver`, Media3's media
  button receiver, which starts the service only when there's a last book to resume. A key that starts
  the service with nothing to play shows a brief notification and stops it (`MediaButtonStart`). Resumption checks
  its sign-in and reads details before checking progress again after its waits, so a finished book doesn't resume.
  A stop, disconnect or sign-in change cancels it; after 3 s it returns nothing and an empty media-button start stops.
  It keeps the shown book's place, Finished included, when that's newer, so a seek on the restored mini player isn't
  lost.

### Progress sync

```mermaid
sequenceDiagram
    participant P as PlaybackConnection
    participant S as SavePlaybackProgressUseCase
    participant DB as Room
    participant ABS as Audiobookshelf
    participant W as ProgressSyncWorker
    P->>S: position, read order, time read
    S->>DB: queue the save and update the shelf
    S->>ABS: PATCH /api/me/progress/{itemId}
    alt the server took it
        S->>DB: remove the queued row if it didn't change
    else offline, failing, or a 401 while a session remains
        S->>W: schedule the unique sync job
        W->>ABS: when online, merge with the server's record, then send or pull
    end
```

- A book saves nothing until it has played 15 seconds. After that it saves every 15 seconds while it
  plays, and on pause, seek, chapter jump, book switch, stop and at the end. Pauses and seeks from the
  notification, a headset or a car save too.
- Every save is written to `pending_progress` before it is sent and updates the device's progress record. It also
  moves the last book's place if it's the same book. The writes run under `AccountDataLock`, with the sign-in checked
  inside it, and a save made for an earlier sign-in is dropped. A save cut off by the app closing still goes out.
  Saves are ordered by when their position was read, not by the clock.
- Delivery happens one book at a time, under a lock that fresh saves and the background worker share. A save keeps
  the worker already on its way; one queued at the worker's final empty-queue check gets a successor instead.
  The first send that un-finishes a book is dated 1 ms before the queued save; the second carries the save's date.
  If only the first lands, the queue still has the newer place to send, and Play resumes from it.
- When the device and the server disagree, the most recently updated record wins, compared by each record's own
  update time. A removal, even of a row the device didn't have, fences the answers to
  requests from before it while they're on their way. A single-book read superseded by a removal, a sign-in change or
  a newer record on the device gives Play no place and settles neither the queue nor the last book. An acknowledgement
  checks the sign-in and settles an unchanged row under `AccountDataLock`. When the queue takes the server's place,
  it updates the last book there too.

### Downloads

- Downloading a book or a chapter enqueues WorkManager work, tracked per track in Room. A book has separate chains
  for Wi-Fi-only and any-network work, and a batch takes only the tracks its chain's setting allows. Batches run in
  the foreground when Android allows it, each chain with its own notification and Cancel. Work carries the account it
  was queued for and runs only while that account is signed in, so signing in to the same account carries on; without
  a session it waits and spends no retry. Turning Wi-Fi-only off moves the waiting tracks, a running Wi-Fi batch's
  included, to the any-network chain.
- A partial file resumes with `If-Range`. An accepted range keeps the partial's validators; a full response records
  its own only after the incompatible bytes are gone. A 416 finishes the partial only when the server confirms its
  length and the validator sent; otherwise the whole file is fetched.
- `DownloadRepositoryImpl` holds the one definition of a usable download: finished, on disk and readable, in the
  current track list, and still the server's version of the file. Screens, enqueueing and playback all use it.
- Auto-delete removes finished chapters behind the playhead. A track held back for local network access stays queued
  with its partial and validators, without a retry. With offline mode off, a grant, a sign-in or app start schedules
  queued tracks not already covered by pending work (`DownloadRecovery`), with each track's network setting. App start
  also reconciles storage. Logout and signing in to another account delete every download.

### Bookmarks

- Adding, renaming or deleting a bookmark changes its Room row at once, marked pending, offline too.
- A unique WorkManager job (`BookmarkSyncWorker`) sends pending changes oldest first: `POST` and `PATCH` go to
  `/api/me/item/{itemId}/bookmark`, and `DELETE` adds `/{time}`. `BookmarkRepositoryImpl` settles the row under
  `AccountDataLock` after the request, only if the sign-in still owns the change and the row is unchanged.
- Reads refresh every book's bookmarks from `GET /api/me`, at most every 30 seconds per sign-in, and
  merge them with pending changes (`BookmarkMerge`).

### Diagnostics

Diagnostics stay on the phone; they leave it only in a report the user shares or saves elsewhere.

- Every build keeps app events, warnings and errors in a log file in no-backup storage, two rotating
  files of 256 KB, written off the main thread (`DiagnosticsFileTree` and `DiagnosticsLog` in `:data`).
  App events are breadcrumbs of what led up to a failure: the app starting and moving between the
  foreground and the background, screens opened, playback, downloads, syncs, sign-ins and sessions,
  the network and offline mode, and every error the user is shown. Debug builds log to logcat too.
- `PlaybackService` logs player errors and playback events from its ExoPlayer, whatever drives it: the
  app, the notification, a headset or a car. Media3's own warnings and errors reach the file through
  Timber, a warning it repeats once a minute.
- `CrashRecorder` (`:data`), installed when the app's context is attached, before anything else runs,
  writes each uncaught exception to a file of its own, keeping the last 3, then passes the crash on to
  the system.
- `AppExitRecorder` (`:data`) reads, at each start on Android 11 and later, how earlier runs ended where
  no exception handler could see it: an ANR, with an excerpt of its trace, a native crash, or the system
  killing the app while it was in use. It keeps the last 5.
- `LogSanitizer` takes secrets, email addresses, URLs, hostnames, IP addresses and ports out of everything
  those files and the report hold.
- Settings > Report a bug asks `DiagnosticsRepository` (`:domain`, implemented in `:data`) for a
  report: one plain-text `.log` file in the cache with the app version and flavor, the Android version, the
  device and the installer, then the recorded crashes, the earlier app exits and the recent log. The page saves a
  copy to a file the user picks and offers to open it, shares it through `DiagnosticsFileProvider` and the system
  share sheet, or opens GitHub's bug report form with the version and device filled in.

## Offline-first behavior

The local database is the source of truth for everything the screens show.

- **Works offline:** browsing the cached catalog and Book Details, with where the user is in each book and
  every library's Continue Listening, searching it, playing downloaded tracks, saving progress, and adding,
  renaming or deleting bookmarks, and counting the time listened. Changes wait in Room queues and
  WorkManager delivers them once the device is online, even after the app was killed.
- **Needs the server:** signing in, syncing the catalog, streaming tracks that aren't downloaded, and
  downloading.
- **Offline mode** (a switch in the sheet the profile button opens on Home and Library) makes
  the app act as if there were no network: `ConnectivityObserver` reports offline, an OkHttp interceptor fails every request before it
  leaves the device, downloads pause, and books without a downloaded track show grayed out. Turning it
  off delivers queued progress and runs a due sync.
- **Book Details offline** opens for any book, from what the device has (the catalog's copy, the details from an
  earlier open, the place and Finished from the progress record). It knows the device is offline from
  `CatalogAvailabilitySource`: what needs the server is off, with a line saying why, nothing is asked of the server,
  and missing or stale details load by themselves once it's back online.
- **Freshness** is visible: the cloud on the profile button shows whether the library synced lately and whether
  the app is offline, and the button's sheet says when it last did.

## Key design decisions

1. **Layered modules with a pure Kotlin domain.** Repository interfaces and the sync, merge and
   playback rules live in `:domain`, so they are unit tested on the JVM and shared by every surface.
2. **Packages first, Gradle modules later.** `:presentation` is split into layered packages with an
   import test instead of feature modules. Feature modules come only if build times or boundary leaks
   call for them.
3. **Playback is a shared service, not a screen.** One playback core in `:playback` serves the phone UI,
   the notification, headsets, and later Android Auto, Android Automotive OS and Wear OS. There is no
   second playback stack.
4. **Device first, then sync.** User data the server also keeps (progress, bookmarks, time listened) changes locally
   at once and syncs through durable WorkManager queues, so nothing is lost offline.
5. **Order by reading, not by clocks.** Progress saves are ordered by when their position was read, and
   merges compare each record's own update time, so a device clock set back can't drop saves.
6. **Data and work belong to a sign-in.** Every sign-in has an id; late server answers, queued sends and
   Undo actions check it, and another account never opens over data that wasn't cleared.
7. **Migrations, never a reset.** The Room schemas are checked in, and every schema change ships a
   migration tested from the released schema, so an app update keeps users' data. Only a downgrade
   starts the database over (see AGENTS.md).
8. **Catalog sync without a scheduler.** A 24-hour eligibility rule on app triggers keeps the catalog
   fresh without a periodic background job; pull to refresh is always there.
9. **Generated colors and icons.** The theme is generated from seed colors (MaterialKolor), Book Details
   and the player can theme from the cover, and every launcher icon is generated from one vector at
   build time.
10. **Semantic versions and two distribution flavors.** Versions are `X.Y.Z`, with the `versionCode`
    derived from them and both written in the version catalog, where F-Droid can read them. The `play`
    and `foss` flavors keep store-only parts, such as Android Auto, out of the F-Droid build.
11. **A slow server goes unnoticed.** Screens read the device, requests have time limits by kind, a
    server that just timed out is skipped wherever the user would wait, and refreshes asked for together share a
    request unless the user needs a short try of their own.

## Where new code goes

| You are adding | Put it in |
|---|---|
| A business rule, model, or repository contract | `:domain`, in the feature's package (`audiobook`, `library`, `download`, `bookmark`, `session`, ...) |
| A new API call, database table or column, stored setting, or background worker | `:data`, behind a domain interface; a schema change bumps the database version and ships a migration (AGENTS.md section 8) |
| Player behavior, the media session, or anything the notification or a car must also see | `:playback`, with the rules it needs in `:domain` |
| A new screen | `:presentation`, as a feature package with an `XxxRoute`, a stateless `XxxScreen` and a ViewModel, registered in `navigation` |
| A component two features use | `:presentation` `ui` (knows domain types) or `designsystem` (doesn't) |
| A theme token or generic component | `:presentation` `designsystem` |
| App-wide startup work or DI that needs every module | `:app` |
| A multi-device end-to-end scenario | `e2e/` (its own Gradle build, outside CI): a class in `scenarios` using the household's phones, PC and server |
| Android Auto, Android Automotive OS or Wear OS code | Never `:presentation`. The browse tree and session callbacks belong with the playback core or in a dedicated module; propose the layout in an issue first |
