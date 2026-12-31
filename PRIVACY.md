# Privacy policy

Last updated: December 30, 2026

This is the privacy policy of Abstrak, an open-source audiobook player for Android by Shubh Patel. Abstrak plays the
audiobooks on an Audiobookshelf server that you choose and sign in to.

**In short:** Abstrak has no ads, analytics or tracking, and it doesn't sell or share your data. The developer gets none
of it: Abstrak has no accounts or servers of its own. What the app keeps stays on your phone, and what it sends goes to
the server you sign in to.

## What the app keeps on your phone

- **Your sign-in:** the server's address, your username and the access tokens the server gives the app. Your password is
  sent to the server when you sign in, and is never kept.
- **Your library:** your books' details and covers, the books you download, and your progress, bookmarks and listening
  time.
- **Your settings,** including any request headers you add and the client certificate you pick.
- **A diagnostics log** of recent app events, errors and crashes, with the app's version and your phone's model and
  Android version. The app leaves the server's address, usernames and passwords out of it.

This is in the app's private storage, which other apps can't read. While a book plays, its title, author and cover also
show in the notification, on the lock screen and on connected devices, such as headphones and cars.

If Android backs up your phone, the backup can hold the app's settings. It never holds your sign-in, the connection
settings, your library, your downloads or the diagnostics log.

## What the app sends to your server

- Your username and password when you sign in, and an access token with each request after that.
- Your progress and bookmarks.
- Your listening sessions, for the server's listening stats: which book, when and for how long, with a random ID that
  changes when you log out, the app's version, and your phone's maker, model and Android version.
- The request headers you add, and a user agent that names your Android version.

The app connects over HTTPS unless you choose HTTP. Over HTTP, or with certificate checks turned off in the connection
settings, others on the network could read what is sent.

Whoever runs the server decides what it keeps and for how long.

## What goes elsewhere

- **Fonts:** the app gets its two fonts from Google Play services on your phone, which may download them from Google.
- **Google Play:** if you install Abstrak from Google Play, Google may collect crash reports and usage statistics under
  its own privacy policy and your settings, and show the developer summaries of them.
- **Bug reports:** you can save or share the diagnostics log, and open a GitHub issue with the app's version, your Android
  version and your phone's model filled in. Nothing is sent until you send it, and GitHub issues are public.

## What the app asks for

- **Notifications,** for the playback controls and the progress of downloads.
- **Local network access,** on Android 17 and later, only to reach a server on your own network.

## Deleting your data

Logging out deletes your sign-in, library, downloads, progress, bookmarks and listening time from the phone. The server's
address and the app's settings stay until you clear the app's data or uninstall it, which deletes everything the app
keeps. The oldest entries in the diagnostics log are overwritten as new ones come in.

Your account and what it holds are on your server. To have them deleted, ask whoever runs it.

## Changes and questions

Changes to this policy are made on this page, and its history is public. For questions, write to the developer's email
address on Abstrak's Google Play page, or [open an issue](https://github.com/evoionosp/abstrak-android/issues).
