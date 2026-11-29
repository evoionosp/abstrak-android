# Abstrak Agent Docs

This directory is the shared engineering context for the Abstrak Android app.

Current implementation snapshot:

- Foundation hardening is largely complete.
- Catalog expansion is in progress.
- Book Details is its own page (`AppRoute.BookDetails`), opened from the catalog, Search, Downloads and Now Playing; detail and chapters load from the server and are cached in Room.
- Real audio playback is implemented with Media3 (ExoPlayer + MediaSession) in the `:playback` module, including background playback, a media notification, progress sync/resume (offline progress queues and syncs in the background once online, most recently updated winning), chapter navigation, and speed control. Downloaded tracks play from the device.
- Logout runs a single ordered flow (`LogoutUserUseCase`): stops playback, sends queued bookmarks, clears the session, wipes catalog/cover caches and downloads; the remembered server URL and app settings survive, except offline mode, which turns off. A session the server ends is not a logout: the account's data stays and the app asks to sign in again. Local data belongs to the account that wrote it: signing in as another account clears it first, and doesn't sign in if it can't. Each sign-in has its own id, and work begun for one (late server answers, queued sends, an Undo) doesn't act for the next.
- Continue Listening shows per-book time left at 1x, hydrated from the server progress API, and follows playback live (every progress save records it locally first, offline too).
- The library syncs when the app starts or comes back, the network returns, or the library changes, if its last sync is a day old (a 24-hour eligibility rule on those triggers, not a scheduled job); pull to refresh syncs any time. A status chip on the Library tab shows how fresh it is and opens an offline mode switch that makes the app act as if there were no network.
- Bookmarks: add, jump to, rename and delete from Now Playing's Bookmarks sheet (and listed on Book Details); saved on the device first (offline too) and synced with the server.
- Book Details takes its colors from the cover when the Book cover theme setting is on, and can mark a book finished or reset its progress. Its chapters and bookmarks open in the same sheets Now Playing uses (chapter downloads in both).
- The app icon is switchable in Settings > Appearance (Forest or Island, light or dark). Every icon is generated at build time from one vector of the A, and the launcher switches to the chosen one when the app goes to the background.
- Still not implemented: queue UI, filtering, Android Auto, and Wear OS.

Files in this directory:

- `about_project.md`: Technical and product-level introduction to the project.
- `state.md`: Current implementation status and architectural assessment.
- `road_map.md`: Recommended development roadmap from current state to a production-ready app.
- `architecture_target.md`: Target architecture and modularization direction for phone, Android Auto, Wear OS, and offline support.
- `best_practices.md`: Engineering practices and architectural guardrails for future work.
- `milestones/`: Major roadmap milestones, each with implementation notes and exit criteria.

How to use this folder:

- Read `about_project.md` first if you are new to the project.
- Read `state.md` before making major architectural changes.
- Use `road_map.md` and the `milestones/` files to plan upcoming work.
- Treat `best_practices.md` as the default standard unless there is an explicit product or technical reason to do otherwise.
