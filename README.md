# Soundboard

A simple soundboard: big square pads that play sound files from your own device.
Two versions of the same app live here:

| Folder | What it is | How to install |
| --- | --- | --- |
| [`web/`](web/) | Web app for iPhone (and any browser) | Open the GitHub Pages link in Safari, tap **Share → Add to Home Screen** |
| [`android/`](android/) | Native Android app (Kotlin + Jetpack Compose) | Download [`android/Soundboard.apk`](android/Soundboard.apk) on your phone and open it |

## Features (both versions)

- Large square pads; a fill sweeps across a pad while it plays.
- **Stop all** bar along the bottom of the screen.
- **Edit mode** (pencil, top right): tap a pad to open its settings; **hold and drag** to move it.
  The "Add sounds" tile only appears in edit mode.
- What pressing a playing pad does, as a board default or per sound:
  **Play / stop**, **Play again** (cut off and restart), **Layer**, **Play through**.
- Per sound: name, colour, volume, loop, and **trim** (set start and end on a waveform;
  the original file is never changed).
- Settings: one sound at a time, fade-out length, master volume, pad size, play on touch, keep screen on.
- "Try demo sounds" generates a few test sounds on the device.

Android only: a **home-screen widget** with tappable pads, and sharing audio files to the app
from a file manager. Web only: a hardware keyboard can trigger pads.

## Web app on iPhone

The `web/` folder is published to GitHub Pages by `.github/workflows/pages.yml` on every push to `main`
(enable it once in **Settings → Pages → Source: GitHub Actions**).
Sounds are stored on the phone (IndexedDB) and the app works offline once added to the Home Screen.

## Android

See [`android/README.md`](android/README.md) for building from source.
