# Milestone 7: Quality and Release Readiness

## Goal

Prepare Abstrak for broader release with stronger reliability, testing, observability, and maintainability.

## Main Work

- Expand unit and integration test coverage.
- Add repository/cache/sync tests.
- Add playback and download reliability tests.
- Add ViewModel tests that assert `StateFlow` and `SharedFlow` behavior.
- Standardize coroutine testing with `runTest`, test dispatchers, and Flow testing tools.
- Define the Room migration strategy, starting from the schema that ships as version 1.
- Improve error reporting and structured logging.
- Review startup, sync, and recovery flows.
- Review performance and memory impact for large libraries.
- Tighten release build configuration.
- Declare foreground service types in Play Console (App content → Foreground service permissions): `dataSync` for downloads and `mediaPlayback` for playback, each with a justification and a short demo video.

## Important Notes

- Quality should improve continuously before this milestone.
- This milestone exists to force explicit stabilization work rather than always chasing the next feature.

## Started In Repo

- Unit tests across all modules (domain use cases, repository sync/cache behavior, ViewModel state, logout and account switching, progress ordering, the playback connection), run with `runTest`, test dispatchers, Turbine, and MockK/fakes. Progress tests run against a model of Audiobookshelf's progress record (`AudiobookshelfProgressServer` in domain's testFixtures), and the playback connection is also tested over a real MediaController and MediaSession under Robolectric (`PlaybackConnectionControllerTest`). CI runs `./gradlew testDebugUnitTest koverVerify`.
- Kover per-module floors in `settings.gradle.kts`, a few points under what each module measured (domain 95, data 82, playback 80, presentation 78, app 30; 82 overall). Raise them as tests grow; CI reports per-module numbers and largest gaps.
- `versionCode` is the commit count, so the workflows that build APKs (Android CI's assemble job, instrumentation, release) check out the whole history, and building an APK in a shallow clone warns that its count is wrong. A release built without the signing secrets is published as a debug-signed prerelease, since it can't update an earlier install. The release check counts prereleases when it looks for today's release or new commits, fails when it can't read the releases, and the release tags the commit it built.
- Backups leave out the session, connection settings, downloads and the database.
- CI gates: ktlint, Android Lint, unit tests + coverage verify, debug/release assemble; emulator tests are manual-dispatch only until a device suite exists.
- Pre-release schema policy: Room stays at version 1 with a destructive fallback and no migrations (`best_practices.md`); proper migrations from the released schema are still required before release (see Exit Criteria).

## Schema Migrations at Release

Decision (November 2026): migrations start with the final release to Play Store and F-Droid,
not before. Until then Room stays at version 1 and the database resets on a schema change; the
known cost is that progress and bookmark changes not yet sent are lost if a schema-changing
build is installed before they go out. A separate database for those queues was considered and
declined for now.

At release:

- Export the release build's schema as the version 1 baseline (`exportSchema = true`, the
  schema directory checked in).
- Remove `fallbackToDestructiveMigration` (or keep it for downgrades only), so a missing
  migration fails in tests instead of wiping users' data.
- Remove `ResettingOpenHelperFactory` (it already resets only on Room's own schema refusals,
  which after release must fail tests instead); it must never wipe the database over a
  migration problem.
- From then on, every schema change ships a migration and a `MigrationTestHelper` test from the
  released schema.
- Signing: publish with a stable release key (Play App Signing for Play); the release workflow
  publishes builds without signing secrets as debug-signed prereleases only.
- F-Droid reads `versionCode` and `versionName` from the build files to detect updates, and
  `versionCode` is computed from the commit count, so its metadata will need `UpdateCheckData`
  (or release tags with a literal `versionCode`).

## Exit Criteria

- Core user flows are covered by tests.
- Coroutine-driven state and event flows are tested in critical areas.
- Schema migration path is established, with the released schema as its baseline.
- Release behavior is reviewed for security, reliability, and performance.

## Risks

- Delaying stabilization work until the codebase has already grown too much.
