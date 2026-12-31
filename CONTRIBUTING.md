# Contributing to Abstrak

Thanks for helping with Abstrak. This guide covers how to propose a change, how to get it merged, and
what reviewers look for. The engineering rules every change follows are in [AGENTS.md](AGENTS.md); they
apply to people as much as to AI tools. [ARCHITECTURE.md](ARCHITECTURE.md) explains how the app fits
together and where new code goes.

## Ways to help

- **Report a bug.** Search the [issues](https://github.com/evoionosp/abstrak-android/issues) first,
  then open one with the bug report form. In the app, Settings > Report a bug opens the form with your
  app version, Android version and device filled in, and saves or shares a diagnostics file you can attach.
  Never post tokens, passwords or your server's address.
- **Suggest a feature.** Open an issue that describes the problem you want solved, not only the
  solution.
- **Fix or build something.** Read on.

## Before you start: issue first

- **Features and larger changes need an agreed issue.** Open an issue (or comment on an existing one),
  describe what you want to change and how, and wait until the maintainer agrees before you write the
  code. A feature pull request without that agreement may not be accepted, however good the code.
- **Small fixes can go straight to a pull request:** typos, a clear bug with an obvious fix, a missing
  content description.
- Issues labeled `good first issue` or `help wanted` are open for contributors. Comment on one before
  you start, so two people don't work on the same thing, and don't take an issue someone else is
  assigned to.

## Workflow

Abstrak has two long-lived branches:

- **`dev`** is where development happens. All pull requests target `dev`.
- **`master`** is the release branch. To release, the maintainer bumps the version on `dev` and
  merges `dev` into `master`; the new version is built and published from `master` as `vX.Y.Z`.

Steps:

1. Fork the repository and clone your fork.
2. Create a branch from the latest `dev`, named `<type>/<short-description>`, for example
   `fix/bookmark-undo` or `ui/adaptive-grid`. Types: `feat`, `fix`, `ui`, `test`, `refactor`, `docs`,
   `ci`, `chore`.
3. Make your change, with tests (see below).
4. Run the checks locally (see below) and push to your fork.
5. Open a pull request against `dev` and fill in the description.
6. Answer review comments by pushing more commits to the same branch. Don't force-push once a review
   has started, unless the reviewer asks you to rebase.

## Commit messages

Follow the style of the existing history:

- One line in the present tense that says what changes in the app's behavior, for example "Book
  Details keeps its own change over an older server read" or "A deleted download never flashes back in
  the Downloads list".
- Changes without app behavior take an area prefix: "Docs: …", "CI: …".
- Keep the subject under about 72 characters. Use the body to explain why, when the diff doesn't show
  it.
- One concern per commit, and every commit builds.

Pull request titles follow the same style, because the title becomes the commit message when the pull
request is squashed into `dev`.

## Pull request checklist

- [ ] The pull request targets `dev` and does one thing.
- [ ] It links the issue it closes ("Closes #123"); features have an agreed issue.
- [ ] Behavior changes come with tests, and bug fixes with a test that fails without the fix.
- [ ] `./gradlew ktlintCheck :app:lintPlayDebug :app:lintFossDebug :app:verifyFossDependencies` passes.
- [ ] `./gradlew testDebugUnitTest :app:testPlayDebugUnitTest :app:testFossDebugUnitTest koverVerify`
      passes; coverage floors are never lowered.
- [ ] UI changes include before and after screenshots or a short video, in light and dark themes, and
      were checked with large fonts and TalkBack where they matter.
- [ ] User-visible text is in string resources (plurals for counts), and icons have content
      descriptions.
- [ ] README.md, ARCHITECTURE.md and AGENTS.md still describe the code; update them in the same pull
      request if not.
- [ ] No secrets, tokens or personal server details anywhere in the change.
- [ ] If AI tools helped, the description says which ones and how, and those commits carry an
      `Assisted-by:` trailer.

The description says what changes for users, why, and how you tested it. Keep it short and written for
people; there is no need to restate the diff file by file.

## Code style

- Kotlin only, formatted by ktlint with the rules in `.editorconfig` (`./gradlew ktlintFormat` fixes
  most issues).
- Android Lint must pass without new warnings in the code you touched.
- Follow the architecture and the rules in [AGENTS.md](AGENTS.md): module boundaries, state and
  events, coroutines and dispatchers, offline-first sync, and the session and progress invariants.
  Reviewers check these.
- New dependencies go in `gradle/libs.versions.toml` and need a reason in the pull request.
- Proprietary or closed-source libraries (Google Play services, Firebase and the like) go in the `play`
  flavor only, the way AGENTS.md's "Build flavors" section describes: `foss` is the F-Droid build and
  must build and run without them. `./gradlew :app:verifyFossDependencies`, which CI runs, fails when
  one reaches `foss`. F-Droid's recipe, `.fdroid.yml`, strips `play`-only libraries before it builds;
  check that it still strips the one you add.

## Tests and CI

Every pull request runs GitHub Actions (Android CI): ktlint and Android Lint, unit tests with per-module
coverage floors (Kover), and a debug build, for both app flavors (`play` and `foss`), plus checks that
no proprietary library reaches the `foss` build and that the database schemas the build exports are
committed. The workflows need no secrets, so they run the same on pull requests from forks; only the
coverage comment is skipped there, and the numbers stay in the job summary. A first-time contributor's
workflow runs wait for the maintainer to approve them.

Run the same checks locally before you push:

```bash
./gradlew ktlintCheck :app:lintPlayDebug :app:lintFossDebug :app:verifyFossDependencies
./gradlew testDebugUnitTest :app:testPlayDebugUnitTest :app:testFossDebugUnitTest koverVerify
./gradlew assembleDebug
```

## Review and merge

- The maintainer reviews every pull request. All CI checks must pass and review conversations must be
  resolved before merging.
- Pull requests into `dev` are squash-merged, so each one lands as a single commit titled after the
  pull request.
- `master` only receives merges from `dev` (and, rarely, an urgent fix), made by the maintainer, with a
  merge commit.

### Inactive pull requests

- A pull request waiting on its author (changes requested, failing checks, or an unanswered question)
  gets a reminder after 30 days without activity, and is closed 14 days later if nothing changes.
  Closing isn't a verdict on the work: comment or push again and it can be reopened.
- A pull request waiting on the maintainer is never closed for inactivity.
- A superseded or duplicate pull request is closed with a link to the one that replaces it.

## AI-assisted contributions

You may use AI coding tools, under these rules:

- The tools must follow [AGENTS.md](AGENTS.md). Most read it on their own, and Claude Code loads it
  through `CLAUDE.md`.
- You are the author: you must understand, test and be able to explain every line you submit, and
  answer review questions yourself.
- Issues and pull request descriptions must be accurate and concise, whoever drafted them.
- Disclose it. Say in the pull request description which AI tools helped and how, and add an
  `Assisted-by: <tool>:<model>` trailer to each commit with AI-written content. Help with spelling or
  grammar doesn't need disclosing.

## Licensing of contributions

Abstrak is licensed under the [MIT License](LICENSE). By opening a pull request you agree that your
contribution is licensed under it too. There is no CLA or DCO to sign.

## Translations

Abstrak is English-only for now. Translations will open on [Hosted Weblate](https://hosted.weblate.org/)
after the first store release, and translators will work there rather than in pull requests.

In a pull request, add or change strings only in the English resources
(`src/main/res/values/strings.xml` in the module that uses them), and never add or edit translated
strings files.

## First-time contributors

- Start with an issue labeled `good first issue`, and say in it that you're taking it.
- Set up the project as the [README](README.md#build-and-run) describes. You need JDK 21 and the
  Android SDK for API 37; Android Studio provides both.
- Small, focused pull requests get reviewed fastest. When unsure, ask in the issue before you write
  code.
