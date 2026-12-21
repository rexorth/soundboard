# Soundboard for Android

Kotlin + Jetpack Compose (Material 3), MediaPlayer for playback, Jetpack Glance for the widget.
Min Android 8.0 (API 26).

- **Install**: copy `Soundboard.apk` to your phone and open it (allow installs from that source when asked).
- **Widget**: long-press your home screen → Widgets → Soundboard. Resize it to show more pads;
  tapping a pad plays it without opening the app. Sounds started from the widget play through a
  short-lived foreground service, which shows a "Playing" notification with Stop all.
- Files you add are copied into the app's private storage, so moving the originals doesn't break pads.

## Build

Needs JDK 17+ and the Android SDK (or open this folder in Android Studio).

```
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew installDebug        # install on a connected device
```

## Signing key

Android only installs an update over an existing install if both are signed with the same key.
The key isn't in this repository (it's public). To build APKs that update the installed app,
put these two files (kept privately) in this `android/` folder:

- `soundboard.keystore`
- `keystore.properties`

Both are git-ignored. Without them, release builds are signed with your machine's debug key,
and Android won't install them over the existing app without uninstalling it first,
which deletes its sounds. Set up a separate key of your own before publishing to Google Play.
