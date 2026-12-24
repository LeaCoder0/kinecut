# KineCut

A small video editor for Android, written in Kotlin with Jetpack Compose and
[Media3](https://developer.android.com/media/media3). It works offline and has
no ads or accounts.

## Features

- Import photos and videos, then split, trim, duplicate and reorder clips
- Timeline with a fixed centre playhead, pinch to zoom, and undo / redo
- Layers: text, stickers, handwriting, effects, and picture-in-picture photos
  and videos, which you move, resize and rotate on the preview
- Audio: music, sound effects, files from the device, and voice-over recording
- A built-in asset library. Everything in it comes from the app itself: stickers
  are system emoji or drawn shapes, fonts are the system fonts, filters are GLSL
  shaders, and the music and sound effects are synthesised in code. Nothing is
  downloaded.
- Export to H.264 / AAC MP4 in `Movies/KineCut`

## Build

You need JDK 17 and the Android SDK (API 36). Android 8.0 (API 26) or newer is
required to run the app.

```sh
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The `release` build type is signed with the debug key. Set your own signing
config in `app/build.gradle.kts` before distributing a build.

## Layout

| Path (under `app/src/main/java/.../kinecut`) | What |
|---|---|
| `model/` | Project data and the edit operations (unit-tested) |
| `media/` | Builds the Media3 composition used by both preview and export |
| `assets/` | Asset catalogue, drawn stickers, audio synthesiser |
| `ui/` | Compose screens |

## Limits

- Projects are kept in memory only. Closing the app loses the current edit.
- No transitions, speed changes, chroma key or keyframes.
- In the preview, picture-in-picture video always shows above text and stickers
  and ignores effect layers. The exported file has the correct order.
- Voice-over recording and the release (minified) build have had little testing
  on real devices.

## Licence

MIT, see [LICENSE](LICENSE).
