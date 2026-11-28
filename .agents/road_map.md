# Road Map

## Intent

This roadmap is designed for the current actual state of the project: login, catalog fetch, Media3 playback with offline-safe progress, and downloads that play offline are in place, while a playback queue, Android Auto, and Wear OS are future work.

The goal is not to add features as quickly as possible. The goal is to add them in an order that avoids architectural rework.

## Current Progress

- Milestone 1 is largely complete.
- Milestone 2 has started.
- Book Details is its own destination (`AppRoute.BookDetails`) with Room-backed expanded detail, chapters, and ordered remote track caching; it replaced the earlier glance overlay in the Now Playing surfaces.
- The app syncs server-backed Continue Listening into Room for the home dashboard.
- Milestone 2.5 established a playback-ready detail cache as the bridge from catalog browsing to playback.
- Milestone 3 has started: real Media3 playback (ExoPlayer + MediaSession) in the `:playback` module, a background media session service, now-playing surfaces, progress sync/resume (offline saves queue in Room and sync through WorkManager, most recently updated winning), chapter navigation, and speed control are implemented. A queue model/UI is still outstanding.
- Foundation additions since: centralized token refresh (`SessionRefreshCoordinator` + OkHttp `Authenticator` + proactive rotation), and a single ordered logout flow (`LogoutUserUseCase`) that stops playback, clears the session, and wipes catalog/cover caches and downloads.
- Continue Listening now carries per-book playback positions with time-left-at-1x subtitles.
- Downloads have shipped: WorkManager downloads tracked per track in Room, a Downloads tab, and a Downloads & Storage settings page. Downloaded tracks play from the device, offline too.

## Cross-Cutting Standards

All milestones should follow these rules consistently:

- Keep `domain` pure Kotlin and independent from Android framework concerns.
- Treat repositories as the single source of truth and prefer offline-first data flow.
- Make all data and domain APIs main-safe.
- Inject dispatchers rather than hardcoding them inside classes.
- Use `StateFlow` for persistent screen state. For one-off UI events choose the delivery on purpose: a `Channel` when an event must wait for its collector, a `SharedFlow` when it should be dropped while no one shows it (see `best_practices.md`).
- Use Navigation Compose for expanding multi-screen flows.
- Pass route IDs, not full models.
- Prefer testing state emission and repository behavior rather than implementation details.

## Milestones

### Milestone 1: Foundation Hardening

Stabilize startup state handling, clean up boundaries, make domain/data APIs align with Android architecture guidance, improve security handling, and prepare the app for growth.

Status: mostly complete

Details: `milestones/01-foundation-hardening.md`

### Milestone 2: Catalog Expansion

Move from basic library listing to a more complete browsing foundation with better models, Navigation Compose routes, and detail-oriented catalog flows.

Status: in progress

Details: `milestones/02-catalog-expansion.md`

### Milestone 3: Playback Core

Introduce Media3-based playback, shared playback state, and the service/session architecture needed by all future surfaces.

Status: in progress — player, media session service, background playback, now-playing surfaces and offline-safe progress are implemented; the playback queue model is still outstanding.

Details: `milestones/03-playback-core.md`

### Milestone 4: Offline Downloads

Add durable download orchestration, local media management, and offline playback support.

Details: `milestones/04-offline-downloads.md`

### Milestone 5: Android Auto

Expose the shared playback and browsing capabilities through Android Auto.

Details: `milestones/05-android-auto.md`

### Milestone 6: Wear OS

Add a Wear-friendly experience built on the same playback and sync core.

Details: `milestones/06-wear-os.md`

### Milestone 7: Quality and Release Readiness

Harden testing, performance, analytics/logging strategy, migration strategy, and production readiness using the same architecture and coroutine standards established earlier.

Details: `milestones/07-quality-and-release.md`

## Recommended Order

1. Foundation hardening
2. Catalog expansion
3. Playback core
4. Offline downloads
5. Android Auto
6. Wear OS
7. Quality and release hardening

## Why This Order

- Playback should come before Android Auto and Wear OS because both depend on a proper shared playback core.
- Downloads should come after playback architecture exists, otherwise local media support will be bolted on awkwardly.
- Catalog expansion should come before playback so book details and richer metadata have a place to live.
- Foundation hardening comes first because it is where pure-domain boundaries, dispatcher injection, startup state modeling, and navigation direction are corrected.
- Quality hardening should happen continuously, but there should also be an explicit stabilization milestone before broader release.

## Immediate Next Focus

1. Finish Milestone 3: introduce a playback queue/queue-source model plus queue UI on top of the cached tracks. (Progress sync with offline-safe saves, resume, chapter navigation, and speed control are already done.)
2. Reuse the `:playback` module for Android Auto and Wear OS — the surface-agnostic extraction is already in place.
3. Polish the main browsing surfaces: `Home` and `Library`, including search/filter affordances and production-ready section design.
4. Keep the chapter-capable detail screen as the playback entry and later download action surface.
