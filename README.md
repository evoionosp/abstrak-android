# Abstrak

[![Android CI](https://github.com/evoionosp/abstrak-android/actions/workflows/android-ci.yml/badge.svg)](https://github.com/evoionosp/abstrak-android/actions/workflows/android-ci.yml)

Abstrak is an open-source audiobook player for Android that works with
[Audiobookshelf](https://www.audiobookshelf.org/), the self-hosted audiobook and podcast server. Sign
in to your own server, browse your audiobook libraries, and listen, streaming or offline, with your
progress and bookmarks kept in sync. Abstrak plays audiobooks only for now; podcasts and e-books are
on the roadmap.

It is written in Kotlin with Jetpack Compose and Material 3 Expressive, and runs on Android 8.0
(API 26) and later.

> [!NOTE]
> Abstrak is in active development and isn't on Google Play or F-Droid yet. Each new version is
> published on the [Releases](https://github.com/evoionosp/abstrak-android/releases) page.

## Screenshots

<table>
  <tr>
    <td align="center" valign="top" width="25%">
      <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1_library.png" width="200" alt="Library as a grid of book covers in a light theme" /><br />
      <b>Library</b><br />
      <sub>Your library as a grid or a list</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2_book_details.png" width="200" alt="Book Details in the colors of the book's cover" /><br />
      <b>Book Details</b><br />
      <sub>Themed from the cover, with credits, chapters and bookmarks</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3_now_playing.png" width="200" alt="Now Playing in a dark theme" /><br />
      <b>Now Playing</b><br />
      <sub>Chapters, speed, sleep timer and bookmarks</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4_bookmarks.png" width="200" alt="Bookmarks sheet with the Add bookmark button" /><br />
      <b>Bookmarks</b><br />
      <sub>Added in one tap and synced with your server</sub>
    </td>
  </tr>
  <tr>
    <td align="center" valign="top" width="25%">
      <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5_your_stats.png" width="200" alt="Your Stats with charts of the last 7 days and the last 12 months" /><br />
      <b>Your Stats</b><br />
      <sub>How much you listened this week and this year</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6_downloads.png" width="200" alt="Downloaded books with their sizes" /><br />
      <b>Downloads</b><br />
      <sub>Listen offline and keep storage in check</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7_offline_mode.png" width="200" alt="Account sheet with the last sync and the offline mode switch" /><br />
      <b>Offline mode</b><br />
      <sub>Sync status, and a switch to use the app offline</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8_appearance.png" width="200" alt="Appearance settings with color palettes and contrast levels" /><br />
      <b>Appearance</b><br />
      <sub>Themes, color palettes and contrast</sub>
    </td>
  </tr>
</table>

## Features

- Sign in to your Audiobookshelf server and switch between its libraries.
- Pick up where you left off, and search all your libraries.
- Browse a library as a grid or a list, sorted by title, author or date, or grouped by series, with finished books hidden if you like.
- See a book's description, credits, series, chapters and bookmarks, in its cover's colors.
- Mark a book finished or reset its progress.
- Listen in the background, with notification, lock-screen, headset and Bluetooth controls.
- Your last book stays ready after the app closes, to resume from the app, a headset or the system's media controls.
- Jump between chapters, play at 0.5x to 4x, set a sleep timer and pick your skip lengths.
- The notification, headphones and car skip by your skip lengths too, or by chapter if you prefer.
- Your progress syncs with your server, even when you listen offline. Where you are in every book, whether you finished it, and each library's Continue Listening show at once, offline too. Play starts at once, and catches up with where you listened on another device.
- See how much you listen: this week on Home, and your last 7 days, your whole year and your all-time totals in Your Stats. What you hear in Abstrak counts on your server too, offline listening included.
- Add bookmarks in one tap from Now Playing or the notification; they sync too.
- Download whole books or single chapters, and switch to offline mode when you need it.
- Make it yours with color palettes, contrast levels, a pure-black dark theme and app icons.
- Works behind a reverse proxy, with custom headers and client certificates.
- Reaches a server on your home network; on Android 17 it asks for local network access to do so.
- Report a bug from Settings, with a diagnostics file you can read, save and choose to share.

## Roadmap

Abstrak is working toward its first release on Google Play and F-Droid. The major pieces still to come:

- Author and narrator pages.
- Podcasts from your Audiobookshelf server.
- E-book reading, for the e-books that show grayed out today.
- Android Auto and Android Automotive OS.
- Layouts for tablets and foldables.
- A playback queue, to choose what plays next.
- Wear OS, with your current book on your watch.
- Translations on Weblate, after the first store release.

## Build and run

You need [Android Studio](https://developer.android.com/studio) (or the Android SDK with platform 37)
and JDK 21, plus an Audiobookshelf server you can sign in to.

The app has two build flavors: `play` for Google Play and `foss` for F-Droid and other open-source
channels. They are the same app today; Play-only parts, such as Android Auto, will go in `play` only.

```bash
git clone https://github.com/evoionosp/abstrak-android.git
cd abstrak-android
./gradlew installFossDebug   # builds the foss debug app and installs it on a connected device or emulator
```

In Android Studio, open the project, let Gradle sync, choose a build variant such as `fossDebug` in the
Build Variants window, and run the `app` configuration. Debug builds install next to a release build,
as `org.evoionosp.abstrak.debug`.

Versions follow `X.Y.Z`, and a build's version name adds its flavor and build type, as in
`0.1.0-foss-release`.

Checks and tests, as CI runs them:

```bash
./gradlew ktlintCheck :app:lintPlayDebug :app:lintFossDebug :app:verifyFossDependencies
./gradlew testDebugUnitTest :app:testPlayDebugUnitTest :app:testFossDebugUnitTest koverVerify
```

`./gradlew assembleRelease` builds release APKs of both flavors, and `./gradlew bundlePlayRelease` the
bundle for Google Play. They are signed with the debug key unless a `keystore.properties` file (with
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`) sits at the repository root.

## Signing certificate

APKs from the [Releases](https://github.com/evoionosp/abstrak-android/releases) page are signed with
this certificate (SHA-256 fingerprint):

```
org.evoionosp.abstrak
B3:AA:EB:3B:8B:1F:57:62:0C:24:79:09:4A:72:7C:D2:B8:CF:34:C9:50:2C:EB:A5:6F:E1:29:2F:6F:1E:A1:E3
```

Verify an APK with [apksigner](https://developer.android.com/tools/apksigner):

```bash
apksigner verify --print-certs abstrak.apk
```

## Privacy

Abstrak has no ads, analytics or tracking. What it keeps stays on your phone, and what it sends goes to the server
you sign in to. The [privacy policy](PRIVACY.md) has the details.

## Contributing

Contributions are welcome. Start with [CONTRIBUTING.md](CONTRIBUTING.md) for the workflow, and
[ARCHITECTURE.md](ARCHITECTURE.md) for how the app fits together. If you use AI coding tools, they must
follow [AGENTS.md](AGENTS.md).

## License

Abstrak is licensed under the [MIT License](LICENSE). It is developed with the help of AI coding assistants.

Abstrak is an independent project. It isn't affiliated with or endorsed by the Audiobookshelf project.
