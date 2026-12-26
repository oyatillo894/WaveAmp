# WaveAmp — Android Source Code (Kotlin)

A free, ad-free music player with a Poweramp-style layout: top bar, tabbed library,
cover tiles, A–Z fast scroll, mini-player, full-screen Now Playing, equalizer, skins
and a live audio visualizer. **All code, name, icons and colors are original** — it
does not include Poweramp's code, branding or assets, and isn't affiliated with it.

## Build the APK in Android Studio

The source in this folder is a complete Android Studio project, but no APK is
included: the Android SDK is not available in the Freecode cloud workspace, so Gradle
hasn't compiled it there. Build it on your computer:

1. Get the `android-app` folder onto your PC (in Freecode Cloud, use **Download source**
   to export a ZIP, then unzip it).
2. **Android Studio → Open** → select the `android-app` folder.
3. Let Gradle sync. The project pins AGP 8.5.2 and Kotlin 2.0.20 (JDK 17). The Gradle
   wrapper JAR isn't bundled; if Studio asks, accept its offer to use a local Gradle
   distribution (8.7 or newer) or to create the wrapper.
4. Run ▶ on a phone (USB debugging) or emulator.
5. **Build → Build App Bundle(s)/APK(s) → Build APK(s)** → the file appears in
   `app/build/outputs/apk/debug/app-debug.apk`.

For a release build: **Build → Generate Signed Bundle / APK**, then create a keystore.

If Gradle reports an error, the message (file + line) is enough to fix it — send it over.

## Features

**Library**
- Tabs: Library (all tracks), Folders, Albums, Artists, Playlists, Liked, Queue
- List or grid (cover tiles) layout; A–Z rail with letter bubble for fast scrolling
- Search across title / artist / album / folder, sort menu (title, artist, album, recently added)
- Folders → subfolders → tracks; Albums and Artists open their track lists
- Offline music from `MediaStore`; if none is found, six built-in demo tracks are used
- Liked songs (heart) and playlists (create, add via row menu, delete) saved on device

**Playback**
- Gapless style queue with shuffle, repeat off / all / one, next / previous
- Mini-player at the bottom of every library view (cover, title, progress line, play/pause, next)
- Full-screen Now Playing: large cover, visualizer strip, seek bar, transport, Up Next list
- Volume slider (player volume) and speed control (0.5x–2.0x, real audio files)
- Sleep timer (15 / 30 / 45 / 60 min or end of track) with a live countdown chip
- Foreground media service with a media notification (previous / play-pause / next) and
  MediaSession for lockscreen, headset and Bluetooth buttons; pauses when headphones unplug

**Sound**
- Equalizer screen: master switch, presets (Flat, Bass, Treble, Vocal, Rock, Dance, Bass+),
  one vertical slider per device EQ band with real center frequencies, and bass boost
- Settings are saved and re-applied to every new audio session

**Visualizer**
- Four modes: **Bars**, **Wave**, **Rings**, **Blocks**
- Small live strip on Now Playing; tap the cover to open the full-screen visualizer
  (immersive, keeps the screen on, tap canvas to play/pause, mode chips, transport)
- Source chip is honest about what you're seeing: **LIVE SPECTRUM** for your audio files
  (Android `Visualizer` FFT of the playing session, with a waveform/DFT fallback),
  **DEMO SYNTH** for the built-in demo tracks (see Limitations)

**Look**
- Six skins: Midnight, Ocean, Forest, Ember, Mono, Paper
- Each skin has its own palette, accent and light/dark status-bar style

## Project layout

```
android-app/
├─ settings.gradle.kts, build.gradle.kts, gradle.properties
└─ app/
   ├─ build.gradle.kts                      (deps: core-ktx, appcompat, material, recyclerview, media, lifecycle-service)
   └─ src/main/
      ├─ AndroidManifest.xml                (activities, PlaybackService, MediaButtonReceiver, permissions)
      ├─ res/values/themes.xml, strings.xml
      ├─ res/drawable/ic_*.xml              (26 original vector icons)
      └─ java/com/waveamp/player/
         ├─ MainActivity.kt                 top bar, search, tabs, list/grid, A–Z rail, FAB, menus, mini-player
         ├─ NowPlayingActivity.kt           full-screen player
         ├─ EqActivity.kt                   equalizer + bass boost
         ├─ VisualizerActivity.kt           full-screen visualizer
         ├─ PlaybackService.kt              foreground service, notification, MediaSession
         ├─ PlayerEngine.kt                 playback, queue, effects, demo oscillator, spectrum feed
         ├─ Player.kt                       process-wide engine holder
         ├─ MusicScanner.kt                 MediaStore scan, folders/albums/artists, sort, demo tracks
         ├─ RowAdapter.kt                   RecyclerView rows: header, track, album/artist card, folder
         ├─ SpectrumView.kt                 custom visualizer view (4 modes)
         ├─ ArtworkView.kt, CoverLoader.kt  cover art, embedded artwork loader
         ├─ AlphabetRail.kt                 A–Z fast scroll rail + bubble
         ├─ VerticalSlider.kt               vertical EQ slider
         ├─ ProgressLineView.kt             thin progress line
         ├─ Store.kt                        SharedPreferences persistence
         ├─ Theme.kt                        skin palettes
         ├─ Ui.kt                           dp/style/tint/rounded helpers, EqPresets
         └─ Track.kt                        track + queue item models
```

The UI is built in Kotlin (no XML layouts), so each screen is one readable file.

## Permissions

| Permission | Why |
|---|---|
| `READ_MEDIA_AUDIO` (Android 13+) / `READ_EXTERNAL_STORAGE` (≤ 12) | find your music files |
| `POST_NOTIFICATIONS` (Android 13+) | media notification controls |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK` | keep playing with the screen off |

If you deny the music permission, the app still works with its demo tracks.

## Limitations (please read)

- **Demo tracks are simulated.** They are synthesized oscillator tones generated in
  code (no audio files are bundled) and their visualizer feed is a **Demo synth**, not
  a measurement of audio. Play a real file from your device to see the live spectrum.
- **Equalizer and bass boost** use Android's system audio effects on the playing
  session. They apply to your device audio files, not to the built-in demo tones, and
  some manufacturers limit or ignore these effects (mainly on speaker output).
- **Speed control** applies to real audio files; demo tones play at their natural speed.
- **Live visualizer** needs the platform `Visualizer` effect. Some devices restrict or
  disable it; the app then falls back to a waveform/DFT reading of the audio session,
  and if that is blocked too the bars stay flat for that file. The chip still says
  LIVE SPECTRUM because the source is your playing audio, not synthesized data.
- **Volume slider** sets the player's own gain (not the phone's system volume) so it
  doesn't fight the hardware volume keys.
- Cover art comes from embedded tags/thumbnails where the device exposes them on
  Android 10+; otherwise a generated initial tile is shown.

## Requirements

- Android Studio Hedgehog (2023.1) or newer, JDK 17
- `compileSdk` / `targetSdk` 34, `minSdk` 24 (Android 7.0+)
- Gradle 8.7+ with AGP 8.5.2, Kotlin 2.0.20
