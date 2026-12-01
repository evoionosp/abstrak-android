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
            room[("Room database<br/>catalog, progress queue,<br/>downloads, bookmarks")]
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
  connect to the same `MediaLibrarySession` that `PlaybackService` hosts.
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
| `:domain` | Pure Kotlin. Models, repository and store interfaces, use cases, and the rules every surface shares: progress ordering and merging (`ProgressReadOrder`, `ProgressMerge`, `ProgressSyncPolicy`), playback position and chapter math (`PlaybackPositionCalculator`), sync eligibility (`LibrarySyncPolicy`), session ownership (`SessionRefreshCoordinator`, `SessionOwnership`), and the logout flow (`LogoutUserUseCase`). |
| `:data` | Implements the domain interfaces: Retrofit services for the Audiobookshelf API, the Room database, DataStore and SharedPreferences stores, the OkHttp clients (`ManagedOkHttpClients`), WorkManager workers for downloads, progress and bookmarks, connectivity and offline mode. |
| `:playback` | The playback core: `PlaybackService` (a Media3 `MediaLibraryService` with ExoPlayer), `PlaybackConnection` (the `MediaController` side that loads books, resumes, saves progress and follows downloads), `PlaybackState`, the sleep timer, and the notification's bookmark command. Surface-agnostic: it has no UI. |
| `:presentation` | The phone UI: Compose screens and their ViewModels, the theme and design system, navigation, and the now-playing surfaces (mini player, full player, sheets). |
| `:app` | The application shell: `AbstrakApplication`, app-wide coordinators (catalog sync triggers, the launcher icon switch), dispatcher and application-scope providers, and DI wiring that needs every module. It also holds the build flavors: `play` for Google Play and `foss` for F-Droid. |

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
   unauthenticated client, and signs in only with the address that check passed for.
2. `POST /login` returns an access token and a refresh token. They are stored as a `LoginSession` with
   its own sign-in id, in app-private storage that backups leave out.
3. Every API request goes through the authenticated client. `GetValidSessionUseCase` rotates an
   expired token before a request, and `TokenAuthenticator` handles a 401 after one. Both go through
   `SessionRefreshCoordinator` (`POST /auth/refresh`), which saves the new tokens only if the session
   is still the one it refreshed.
4. Local data belongs to the account that wrote it. Signing in as someone else clears it first, and
   answers or queued work made for one sign-in never write into another's data.
5. Logging out runs `LogoutUserUseCase`: stop playback (flushing progress), send queued bookmarks,
   clear the session, delete downloads, clear cached covers, wipe the catalog, then forget whose the
   data was. A session the server ends is not a logout: the data stays and the app asks to sign in again.

Connection settings (custom headers, a client certificate, a custom user agent, and an option to trust
a self-signed server) apply to both OkHttp clients, which `ManagedOkHttpClients` builds and keeps
current.

### Catalog

- Libraries and their books sync from `GET /api/libraries` and `GET /api/libraries/{id}/items` into
  Room. Every screen reads Room, so the catalog shows at once and offline.
- Automatic syncs run when the app starts or comes back, when the network returns, on a library
  switch and from Search, but only if the library's last sync is 24 hours old (`LibrarySyncPolicy`,
  through `SyncLibraryBooksUseCase`, one sync at a time). Pull to refresh syncs any time. There is no
  scheduled background job; `CatalogSyncCoordinator` in `:app` listens for the triggers.
- Continue Listening comes from `GET /api/me/items-in-progress` (with per-item progress when the list
  leaves it out) and refreshes on every trigger, since it follows listening on other devices.
- Book Details reads the cached detail first, then refreshes it from `GET /api/items/{id}` (expanded),
  which brings the description, narrators, series, chapters and the ordered audio tracks. The
  description is kept as the server's HTML and drawn with Compose's `AnnotatedString.fromHtml`; only
  its `http` and `https` links are tappable.
- Search runs on the cached catalog only.
- Covers load through Coil with the authenticated client. A book without a cover gets a generated one.

### Playback

1. A screen asks `PlaybackConnection` to play a book. The player shows it at once as preparing.
2. `PlaybackConnection` loads the book's detail and tracks (`PreparePlaybackUseCase`), swaps in
   downloaded files for tracks that have a usable download (`ResolveLocalTracksUseCase`), and picks
   where to start (`ResolveResumePositionUseCase`: the more recently updated of the server's and this
   device's queued progress; offline, the device's own record).
3. It hands the media items to `PlaybackService` through the `MediaController`. ExoPlayer reads
   downloaded files from disk and streams the rest through the authenticated OkHttp client, with audio
   focus, a pause when headphones disconnect, and a network wake lock while streaming.
4. `PlaybackState` flows back to the mini player, the full player and Book Details. The media
   notification and lock screen come from the Media3 session, including an "Add bookmark" button.
5. When progress pulled from the server is newer than this device's last listen, a paused book moves
   to it (`PulledProgressEvents`).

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
- Every save is written to the `pending_progress` queue before it is sent, so a save cut off by the app
  closing still goes out. Saves are ordered by when their position was read, not by the clock.
- Delivery happens one book at a time, under a lock that fresh saves and the background worker share.
- When the device and the server disagree, the most recently updated record wins, compared by each
  record's own update time.

### Downloads

- Downloading a book or a chapter enqueues WorkManager work, one unique job per book, tracked per
  track in Room. Downloads run as a foreground service with a notification and a Cancel action, and
  wait for Wi-Fi when the Wi-Fi-only setting is on.
- A partial file resumes with `If-Range`, and starts over when the server's file changed (ETag or
  Last-Modified no longer match).
- `DownloadRepositoryImpl` holds the one definition of a usable download: finished, still on disk and
  readable, and still the server's version of the file. Screens, enqueueing and playback all use it.
- Auto-delete removes finished chapters behind the playhead. App start reconciles the storage with the
  database, and logout deletes every download.

### Bookmarks

- Adding, renaming or deleting a bookmark changes its Room row at once, marked pending, offline too.
- A unique WorkManager job (`BookmarkSyncWorker`) sends pending changes oldest first through
  `POST`, `PATCH` and `DELETE /api/me/item/{id}/bookmark`. A send counts only if the row didn't change
  while it was out.
- Reads refresh every book's bookmarks from `GET /api/me`, at most every 30 seconds per sign-in, and
  merge them with pending changes (`BookmarkMerge`).

## Offline-first behavior

The local database is the source of truth for everything the screens show.

- **Works offline:** browsing the cached catalog and Book Details, searching it, playing downloaded
  tracks, saving progress, and adding, renaming or deleting bookmarks. Changes wait in Room queues and
  WorkManager delivers them once the device is online, even after the app was killed.
- **Needs the server:** signing in, syncing the catalog, streaming tracks that aren't downloaded, and
  downloading.
- **Offline mode** (a switch in the sync sheet, opened from the sync status on Home and Library) makes
  the app act as if there were no network: `ConnectivityObserver` reports offline, an OkHttp interceptor fails every request before it
  leaves the device, downloads pause, and books without a downloaded track show grayed out. Turning it
  off delivers queued progress and runs a due sync.
- **Freshness** is visible: the Library tab shows when the library last synced and whether the app is
  offline.

## Key design decisions

1. **Layered modules with a pure Kotlin domain.** Repository interfaces and the sync, merge and
   playback rules live in `:domain`, so they are unit tested on the JVM and shared by every surface.
2. **Packages first, Gradle modules later.** `:presentation` is split into layered packages with an
   import test instead of feature modules. Feature modules come only if build times or boundary leaks
   call for them.
3. **Playback is a shared service, not a screen.** One playback core in `:playback` serves the phone UI,
   the notification, headsets, and later Android Auto, Android Automotive OS and Wear OS. There is no
   second playback stack.
4. **Device first, then sync.** User data the server also keeps (progress, bookmarks) changes locally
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
| Android Auto, Android Automotive OS or Wear OS code | Never `:presentation`. The browse tree and session callbacks belong with the playback core or in a dedicated module; propose the layout in an issue first |
