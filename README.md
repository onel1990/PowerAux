# PowerAux

PowerAux 1.2 — offline Android music player written in pure Java — Liquid Glass (iOS 26 material) UI, MediaSession + notification controls, crossfeed, 432 Hz tuning and a 32-bit float HRA engine in the DSP path. No third-party libraries, no Gradle: the APK is built with the Android SDK command-line tools (aapt2, d8, apksigner).

| Library | Albums | Player | Settings |
|---|---|---|---|
| ![Library](screenshots/library.png) | ![Albums](screenshots/albums.png) | ![Player](screenshots/player.png) | ![Settings](screenshots/settings_dark.png) |

Light theme: [screenshots/settings_light.png](screenshots/settings_light.png)

## Features

- Library: Artists, Albums and Songs tabs backed by MediaStore, album art thumbnails, durations.
- Player: Spotify-style Now Playing — always-dark theme (blurred full-bleed album art under a dark scrim, white type, #1DB954 green accent), rounded cover slot with the album art (rounded-corner artwork, soft shadow; placeholder panel when a track has no art), title/artist + like, **motorcycle-dashboard controls**: `SeekGauge` (tick ruler with red needle, mechanical rolling odometer digits `M:SS` / `MM:SS` / `H:MM:SS` with carry drums, total in a dim box, tap/drag to seek), `GaugePlay` (speedometer dial with 270° lit progress ring, red needle, hub play/pause glyph) and `DialButton` prev/next (dial plate, rim, radial ticks, red index mark, icon glyph), shuffle / repeat, queue / audio effects / stop footer. Volume lives in the Audio effects sheet.
- DSP (pure Java, unit-testable on a desktop JVM — see `tools/DspTest.java`):
  - **Crossfeed** — BS2B-inspired: each ear gets a low-passed (700 Hz one-pole) copy of the opposite channel, so hard-panned content sits centred like speakers over headphones.
  - **432 Hz tuning** — streaming Catmull-Rom cubic resampler at 432/440 ratio (about −0.32 semitone, ~1.8 % slower; pitch and speed scale together).
  - **HRA sound engine** — decode → DSP → output all in 32-bit float: the decoder is asked for float PCM (`MediaFormat.KEY_PCM_ENCODING`), 24-bit packed / 32-bit int / float decoder buffers are all handled, and the AudioTrack runs in `ENCODING_PCM_FLOAT` at the source sample rate (44.1 kHz up to 192 kHz). Native 24-bit / 192 kHz playback on outputs that support it; the system resamples otherwise. Falls back to 16-bit PCM automatically on devices without float output; toggleable in Settings → Sound.
- Playback: background `AudioService` (foreground service, MediaSession state, notification controls, media-button handling, auto-advance to the next track, restart-at-end).
- Liquid Glass theming (translucent surfaces, specular rims, backdrop blur on Android 12+): System / Light / Dark, wallpaper-derived or seed colours, 7 built-in seeds (default: Spotify green).
- Zero dependencies — Android SDK + JDK only.

## Install

[`PowerAux.apk`](PowerAux.apk) is in the repo root. Sideload it (Android 8.0+, minSdk 26, targetSdk 36) and grant the audio permission on first launch.

## Build

Requirements: JDK 21, Android SDK platform 36 (`android.jar`), `aapt2`, `d8.jar`, `apksigner.jar`. `build.sh` reads them from environment variables:

```bash
export TC=$HOME/tc
export LD_LIBRARY_PATH=$TC/prefix/lib
export J=$TC/prefix/lib/jvm/java-21-openjdk/bin
export ANDROID_JAR=$TC/android-36/android.jar
export AAPT2=$TC/prefix/bin/aapt2
export D8JAR=$TC/prefix/share/java/d8.jar
export APKSIGNER_JAR=$TC/prefix/share/java/apksigner.jar
```

Then run:

```bash
bash build.sh
```

Output: `PowerAux.apk` (also copied to `/storage/emulated/0/Download/` on Android). A debug keystore is generated on first run at `$HOME/.poweraux-debug.keystore` (alias `poweraux`, store/key pass `android`).

## Test (DSP, desktop JVM)

```bash
mkdir -p /tmp/dsptest
javac -d /tmp/dsptest tools/DspTest.java app/src/main/java/com/tirex/poweraux/Dsp.java
java -cp /tmp/dsptest DspTest
```

## Project layout

```
app/src/main/AndroidManifest.xml
app/src/main/java/com/tirex/poweraux/
  MainActivity.java   library + player + settings UI (programmatic Liquid Glass)
  AudioService.java   queue, MediaSession, foreground notification
  AudioEngine.java    MediaExtractor/MediaCodec -> DSP -> AudioTrack worker thread (16-bit or 32-bit float HRA output)
  Dsp.java            Crossfeed + 432 Hz Resampler (pure Java, no Android imports)
  ArtLoader.java      embedded album art via MediaMetadataRetriever
  Library.java        MediaStore song + album queries
  Theme.java          Liquid Glass colour scheme from seed / wallpaper (glass tokens in Theme.Scheme)
  Prefs.java          SharedPreferences wrapper
  Ui.java             widgets (rounded image view, chips, M3 switch, seek bar, ...)
  Dash.java           dashboard widgets: SeekGauge (odometer), GaugePlay, DialButton
  Icon.java           vector icon drawer (canvas paths)
app/src/main/res/     strings, colours, styles, notification and launcher icons
tools/ApkPack.java    repacks APK with resources.arsc STORED + 4-byte aligned
tools/DspTest.java    desktop JVM tests for the DSP classes
build.sh              aapt2 -> javac -> d8 -> pack -> apksigner
```
