# Soundboard (Android)

A simple soundboard: large square pads that play audio files from your phone,
with a side menu to manage sounds and settings.

- **Pads**: tap to play; a fill sweeps across while it plays. Long-press to edit.
- **Re-press behaviour** (board default, overridable per sound):
  Play / stop · Play again (cut off and restart) · Layer · Play through
- **Per sound**: name, colour, volume, loop, order, delete.
- **Settings**: one sound at a time, fade-out length, master volume, pad size,
  play-on-touch (lowest latency), vibrate on tap, keep screen on.
- **Adding sounds**: "Add sounds" (system file picker, multi-select), or share
  audio files to Soundboard from a file manager. Files are copied into the
  app's private storage, so moving/deleting the originals doesn't break pads.
  A "Try demo sounds" button generates a few test sounds on the device.

Kotlin + Jetpack Compose (Material 3), MediaPlayer for playback, no permissions required.
Min Android 8.0 (API 26).

## Build

Needs JDK 17+ and the Android SDK (or just open the folder in Android Studio).

```
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew installDebug        # install on a connected device
```

The release build is signed with the debug key so it can be sideloaded as-is.
Set up your own signing config in `app/build.gradle.kts` before publishing to Google Play.
