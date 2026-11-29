# Abstrak

A simple Android client for [Audiobookshelf](https://www.audiobookshelf.org/).

## Features

- Browse and search your audiobook libraries.
- Stream audiobooks with background playback and media controls.
- Sync playback progress with your server.
- Navigate chapters, adjust playback speed, and set a sleep timer.
- Download books and chapters and listen offline; progress made offline reaches your server once you're back online.
- Bookmark moments in a book, synced with your server.

## Getting started

You’ll need [Android Studio](https://developer.android.com/studio) with JDK 21 and the Android SDK for API 37, and an Audiobookshelf server. The app runs on Android 8.0 (API 26) and later.

```bash
git clone https://github.com/evoionosp/abstrak-android.git
```

Open the project in Android Studio, let Gradle sync, then run the `app` configuration on a device or emulator.

Run the unit tests with:

```bash
./gradlew testDebugUnitTest
```

## License

Abstrak is licensed under the [MIT License](LICENSE).
