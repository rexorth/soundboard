# Soundboard

A simple soundboard: large square pads that play your own sound files.

- `web/` — the web app. Works in any modern browser and can be added to an
  iPhone Home Screen from Safari (Share → Add to Home Screen). Published to
  GitHub Pages by `.github/workflows/pages.yml`.
- `android/` — the native Android app (Kotlin, Jetpack Compose).

Sounds are stored on the device (browser storage for the web app, app storage
on Android). Nothing is uploaded.
