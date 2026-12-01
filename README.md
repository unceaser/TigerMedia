# TPlayer

A modern audio and video player for Windows and Android, written in Rust and Kotlin. Developed by Y. Pylypchuk.

- **Engine:** [mpv](https://mpv.io) (FFmpeg inside) — plays practically every audio/video format:
  MP4, MKV, AVI, MOV, WebM, WMV, FLV, TS, MP3, FLAC, WAV, AAC, M4A, OGG, Opus, WMA and more.
- **Streaming by link:** YouTube, Twitch and 1000+ other sites through [yt-dlp](https://github.com/yt-dlp/yt-dlp),
  plus direct HTTP/HLS/RTMP addresses.
- **Shell:** [Tauri 2](https://tauri.app) — Rust back end, UI rendered by the system WebView2.
- **Languages:** English (default), Ukrainian, German, Spanish, Italian — switchable in Settings.

## Build

Requirements: Rust (MSVC toolchain) and the WebView2 runtime (preinstalled on Windows 10/11).

```powershell
.\build.ps1          # release build + portable folder in dist\TPlayer
cargo run            # debug run
```

`build.ps1` also produces `dist\TPlayer.zip` and the installer `dist\TPlayer-Setup.exe`
(source in `installer/`). The installer is per-user (no administrator rights), creates Start menu and
desktop shortcuts, registers TPlayer in "Open with" / Default apps for media files and adds an entry to
Installed apps; uninstalling runs `TPlayer.exe --uninstall`.

`build.ps1` downloads mpv into `vendor\mpv` and the Montserrat subtitle font into `vendor\fonts` if they are missing (`scripts\fetch-deps.ps1`).
For streaming, `yt-dlp.exe` must be on `PATH` or inside the app's `mpv` folder (`build.ps1` copies it there
when it is installed).

## Android and Android TV

The `android/` folder holds the mobile version (Kotlin + Jetpack Compose): one app for phones, tablets and
Android TV, with the same engine (mpv through `dev.jdtech.mpv:libmpv`) and yt-dlp for links
(`youtubedl-android`). Android 8.0 or newer.

```powershell
.\android\build.ps1          # release APKs -> dist\android
.\android\build.ps1 -Debug   # debug APKs
```

The first run downloads a portable toolchain (JDK 17, Android SDK, Gradle) into `D:\Projects\AndroidTools`
(`android\scripts\setup-tools.ps1`). `TPlayer-arm64-v8a.apk` suits modern phones and TV boxes,
`TPlayer-armeabi-v7a.apk` older 32-bit devices, `TPlayer-universal.apk` runs everywhere. The APKs are signed
with the debug key: fine for installing directly, a release key is needed for Google Play.

| Path | Purpose |
| --- | --- |
| `android/app/src/main/java/com/tplayer/app/Player.kt` | mpv engine, playlist, tracks |
| `.../Streams.kt` | Link extraction with yt-dlp |
| `.../MediaLibrary.kt` | Folders and files from the system media store |
| `.../ui/` | Screens: home, library, settings, player; theme and TV focus handling |
| `android/scripts/make-assets.ps1` | Launcher icon, TV banner and fonts generated from `ui/logo.svg` |

## Layout

| Path | Purpose |
| --- | --- |
| `src/main.rs` | Tauri app, commands, file dialogs |
| `src/player.rs` | Spawns mpv embedded in the window, JSON IPC over a named pipe |
| `ui/` | Interface: `index.html`, `styles.css`, `app.js`, `i18n.js` (translations) |
| `vendor/mpv` | mpv runtime (copied next to the executable at build time) |

The video is rendered by mpv in a native child window underneath a transparent WebView that draws the controls.

## Shortcuts

| Key | Action |
| --- | --- |
| Space / K | Play / pause |
| ← / → (Shift) | Seek 5 s (30 s) |
| ↑ / ↓, mouse wheel | Volume |
| M | Mute |
| F / Enter / double-click | Full screen |
| P | Playlist |
| N / B | Next / previous |
| [ / ] / Backspace | Slower / faster / normal speed |
| Ctrl+O | Open file |
| Ctrl+U | Open URL |
| Ctrl+, | Settings |

## Adding a language

Add a new block to `ui/i18n.js` and an `<option>` to the language select in `ui/index.html`.
