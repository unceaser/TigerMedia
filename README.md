<div align="center">

<img src="icons/icon.png" width="128" alt="TPlayer logo">

# TPlayer

**A fast, good-looking player for your music, videos and streams.**<br>
Windows · Android · Android TV

A modern audio and video player for Windows and Android, written in Rust and Kotlin. Developed by Y. Pylypchuk.

[![Windows 10/11](https://img.shields.io/badge/Windows-10%20%7C%2011-2BBF5B?logo=windows&logoColor=white)](../../releases/latest)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-2BBF5B?logo=android&logoColor=white)](../../releases/latest)
[![Android TV](https://img.shields.io/badge/Android%20TV-supported-2BBF5B?logo=androidtv&logoColor=white)](../../releases/latest)
[![Powered by mpv](https://img.shields.io/badge/engine-mpv-555?logo=mpv&logoColor=white)](https://mpv.io)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-555)](LICENSE)

[**⬇ Download**](../../releases/latest) · [Features](#features) · [Screenshots](#screenshots) · [FAQ](#faq) · [Українською](README.uk.md)

<img src="docs/screenshots/windows-player.jpg" alt="TPlayer playing a film with subtitles on Windows" width="900">

</div>

---

TPlayer plays practically any audio or video file and streams straight from YouTube, Twitch and
over a thousand other sites, with no ads, no account and no tracking. It is built on
[mpv](https://mpv.io) and [yt-dlp](https://github.com/yt-dlp/yt-dlp), two of the best open-source
media projects, wrapped in a clean dark interface with a green tiger at heart. 🐯

## Features

### 🎬 Plays everything
- **Video:** MP4, MKV, AVI, MOV, WebM, WMV, FLV, TS, M2TS, 3GP and more, up to 4K / HDR.
- **Audio:** MP3, FLAC, WAV, AAC, M4A, OGG, Opus, WMA, ALAC and more, with cover art and tags.
- **Subtitles** (SRT, ASS, embedded tracks) drawn in the Montserrat font; switch audio and subtitle tracks on the fly.
- Hardware decoding, so even heavy files play smoothly and save battery.

### 🌐 Streams by link
- Paste or share a link from **YouTube, Twitch, TikTok, Vimeo** and [1000+ sites](https://github.com/yt-dlp/yt-dlp/blob/master/supportedsites.md), or a direct HTTP / HLS address.
- Live streams and their recordings, with quality picked to suit your screen.
- Optional sign-in / browser cookies for age-restricted videos and YouTube Premium quality.
- **YouTube comments and live chat** (YouTube and Twitch) in a sleek frosted-glass panel on Android, read-only and one tap to hide.

### 🪟 On Windows
- Compact window that fits the video or the album cover; borderless, with native Windows buttons.
- Opening a file loads **the whole folder** into the playlist, split into *Video* and *Audio*.
- Drag and drop, keyboard shortcuts, click-to-pause (optional).
- One instance only: double-clicking another file sends it to the open window.
- Small per-user installer, no administrator rights needed; TPlayer appears in **Open with** and **Default apps**.

### 📱 On Android and Android TV
- Swipe for volume and brightness, double-tap to skip (step of your choice), **hold for 2× speed**.
- **Background playback**, lock-screen controls with artwork, and **picture-in-picture**.
- Screen lock button, loop, clock and battery overlay, quick player settings.
- "Open with" and "Share to TPlayer" from any app; Back returns you to where you came from.
- Full remote-control navigation on Android TV.

### 🌍 Five languages
English (default), Українська, Deutsch, Español and Italiano, switchable in Settings.

## Screenshots

<div align="center">

| Windows: home | Windows: player |
| :---: | :---: |
| <img src="docs/screenshots/windows-home.png" width="420" alt="Home screen on Windows"> | <img src="docs/screenshots/windows-player.jpg" width="420" alt="Player on Windows"> |

| Android: player with comments |
| :---: |
| <img src="docs/screenshots/android-player.jpg" width="860" alt="Player with the frosted-glass comments panel on Android"> |

| Android: home | Android: settings | Android: comments in portrait |
| :---: | :---: | :---: |
| <img src="docs/screenshots/android-home.jpg" width="250" alt="Home screen on Android"> | <img src="docs/screenshots/android-settings.jpg" width="250" alt="Settings on Android"> | <img src="docs/screenshots/android-comments.jpg" width="250" alt="Comments panel in portrait on Android"> |

<sub>Footage: <i>Tears of Steel</i> and <i>Big Buck Bunny</i> © Blender Foundation, <a href="https://creativecommons.org/licenses/by/3.0/">CC BY 3.0</a>.</sub>

</div>

## Download

Get the latest version from the [**Releases**](../../releases/latest) page.

| Platform | File | Notes |
| --- | --- | --- |
| **Windows 10 / 11** (64-bit) | `TPlayer-Setup.exe` | Recommended. Installs for the current user only. |
| | `TPlayer.zip` | Portable: unzip anywhere and run `TPlayer.exe`. |
| **Android phones and TV boxes** | `TPlayer-arm64-v8a.apk` | Almost every device from the last ~7 years. |
| **Older 32-bit Android** | `TPlayer-armeabi-v7a.apk` | Use this if the one above will not install. |
| **Not sure?** | `TPlayer-universal.apk` | Works everywhere, just a bigger download. |

### Installing

<details>
<summary><b>Windows</b></summary>

1. Download and run `TPlayer-Setup.exe`.
2. If Windows SmartScreen shows *"Windows protected your PC"*, click **More info → Run anyway**.
   This appears because the app is not code-signed (a certificate costs money), not because anything is wrong with it.
3. To make TPlayer the default player: **Settings → Apps → Default apps → TPlayer**,
   or right-click a video → **Open with → TPlayer → Always**.

Uninstall it any time from **Settings → Apps → Installed apps**.
</details>

<details>
<summary><b>Android phone or tablet</b></summary>

1. Download the APK on the phone and open it.
2. Allow your browser or file manager to **install unknown apps** when asked.
3. Tap **Install**. Google Play Protect may warn about an unknown developer: tap **Install anyway**.
</details>

<details>
<summary><b>Android TV</b></summary>

- Install a downloader app on the TV (e.g. *Downloader* by AFTVnews), open the APK link from the Releases page and install it, **or**
- copy the APK to a USB stick and open it with the TV's file manager, **or**
- from a computer: `adb install TPlayer-arm64-v8a.apk`.

TPlayer then appears in the TV's app row.
</details>

## How to use

- **Open a file:** *Open File…*, drag it onto the window (Windows), or pick it from the **Library** (Android).
- **Open a link:** *Open URL…* and paste it, or in the YouTube / Twitch / browser app tap **Share → TPlayer**.
- **Comments and chat (Android):** enable them in **Settings → Player**, then tap the 💬 button while a YouTube video or a stream is playing.
- **18+ videos / Premium:** Android: **Settings → YouTube account**. Windows: **Settings → Browser cookies**, then choose the browser where you are signed in to YouTube.

### Keyboard shortcuts (Windows)

| Key | Action |
| --- | --- |
| <kbd>Space</kbd> / <kbd>K</kbd> | Play / pause |
| <kbd>←</kbd> <kbd>→</kbd> (with <kbd>Shift</kbd>) | Seek 5 s (30 s) |
| <kbd>↑</kbd> <kbd>↓</kbd> / mouse wheel | Volume |
| <kbd>M</kbd> | Mute |
| <kbd>F</kbd> / <kbd>Enter</kbd> / double-click | Full screen |
| <kbd>P</kbd> | Playlist |
| <kbd>N</kbd> / <kbd>B</kbd> | Next / previous |
| <kbd>[</kbd> / <kbd>]</kbd> / <kbd>Backspace</kbd> | Slower / faster / normal speed |
| <kbd>Ctrl</kbd>+<kbd>O</kbd> | Open file |
| <kbd>Ctrl</kbd>+<kbd>U</kbd> | Open URL |

## FAQ

<details>
<summary><b>A YouTube link stopped working. What now?</b></summary>

Sites change often, and yt-dlp keeps up with them. The Android app updates its yt-dlp
automatically once a day; on Windows, install the newest TPlayer release. If a video is age-restricted
or members-only, sign in as described above.
</details>

<details>
<summary><b>Does TPlayer collect any data?</b></summary>

No. There are no analytics, ads or accounts. The app only talks to the sites you open links from.
Your YouTube sign-in (if you use it) stays on your device.
</details>

<details>
<summary><b>Can I write comments or chat messages?</b></summary>

No. The comments and chat panel is read-only by design: it is for watching, not posting.
</details>

<details>
<summary><b>The comments panel is not frosted on my phone.</b></summary>

Real background blur needs Android 12 or newer and is switched off by the system in battery-saver
mode. TPlayer then uses a solid dark panel instead.
</details>

---

## For developers

<details>
<summary><b>Building from source</b></summary>

**Windows** (Rust with the MSVC toolchain; WebView2 is preinstalled on Windows 10/11):

```powershell
.\build.ps1          # release build -> dist\TPlayer, dist\TPlayer.zip, dist\TPlayer-Setup.exe
cargo run            # debug run
```

`build.ps1` downloads mpv and the Montserrat font into `vendor\` when missing (`scripts\fetch-deps.ps1`)
and copies `yt-dlp.exe` next to mpv if it is on `PATH`.

**Android** (Kotlin + Jetpack Compose):

```powershell
.\android\build.ps1          # release APKs -> dist\android
.\android\build.ps1 -Debug   # debug APKs
```

The first run downloads a portable toolchain (JDK 17, Android SDK, Gradle) via
`android\scripts\setup-tools.ps1`. The APKs are signed with the debug key; use your own key for a store release.
</details>

<details>
<summary><b>Project layout</b></summary>

| Path | What it is |
| --- | --- |
| `src/main.rs`, `src/player.rs` | Windows app (Tauri 2): window, commands, mpv embedded via JSON IPC |
| `ui/` | Windows interface: `index.html`, `styles.css`, `app.js`, `i18n.js` (translations) |
| `installer/` | The small Windows installer |
| `android/app/src/main/java/com/tplayer/app/` | Android app: `Player.kt` (mpv), `Streams.kt` (yt-dlp), `Social.kt` (comments and chat), `ui/` (screens) |
| `android/scripts/` | Toolchain setup, icons, translations |

On Windows the video is drawn by mpv in a native child window under a transparent WebView that renders the controls.

**Adding a language:** Windows: a new block in `ui/i18n.js` plus an `<option>` in `ui/index.html`;
Android: a new `values-xx/strings.xml`.
</details>

## License

TPlayer is free software, released under the [GNU General Public License v3.0](LICENSE) or later.
You may use, study, share and modify it; versions you distribute must stay open under the same license.

## Credits

TPlayer stands on the shoulders of great open-source projects:
[mpv](https://mpv.io) and [FFmpeg](https://ffmpeg.org) (playback),
[yt-dlp](https://github.com/yt-dlp/yt-dlp) (streaming),
[Tauri](https://tauri.app) (Windows app),
[libmpv for Android](https://github.com/jarnedemeulemeester/libmpv-android) and
[youtubedl-android](https://github.com/yausername/youtubedl-android) (Android),
[Montserrat](https://fonts.google.com/specimen/Montserrat) (subtitle font, SIL OFL).

<div align="center">
<br>
Developed by <b>Y. Pylypchuk</b> 🐯
</div>
