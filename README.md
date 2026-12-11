<p align="center">
  <img src="docs/header.jpg" alt="Litegram — 45 KB Native Lightweight Android Client for Instagram" width="100%" />
</p>

<h1 align="center">Litegram</h1>

<p align="center">
  <strong>Ultra-lightweight (~45 KB), battery-saving native Android client for Instagram.</strong><br />
  Zero third-party dependencies &bull; Hardware-accelerated video &bull; 90/120Hz smooth scrolling &bull; Original-quality video downloads &bull; Tracker-free
</p>

<p align="center">
  <img src="https://img.shields.io/badge/APK%20Size-~45%20KB-E1306C?style=flat-square" alt="APK Size ~45 KB" />
  <img src="https://img.shields.io/badge/Android-6.0%2B%20(API%2023--34)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 6.0+" />
  <img src="https://img.shields.io/badge/Dependencies-Zero-000000?style=flat-square" alt="Zero Dependencies" />
  <img src="https://img.shields.io/badge/Build-Gradle--Free%20PowerShell-5391FE?style=flat-square" alt="Gradle-Free Build" />
</p>

---

## Why Litegram?

Official social media apps ship with hundreds of megabytes of background telemetry, ad SDKs, and heavy runtime frameworks that drain battery and RAM. **Litegram** strips everything down to the pure Android SDK — delivering a fast, dark-mode native Instagram experience in a **~45 KB signed APK** with zero background WebViews and zero external libraries.

## Features

| Feature | Details |
| :--- | :--- |
| **~45 KB Native APK** | Pure Java + Android SDK only. No AndroidX, no Material bloat, no Gradle overhead — compiled & R8-shrunk directly via `aapt2`, `javac`, `R8`, `zipalign`, and `apksigner`. |
| **Hardware-Accelerated Video Player** | Uses Android's native `TextureView` + `MediaPlayer` (`MediaCodec` GPU decoding) on direct progressive `.mp4` streams for dramatically lower battery and CPU usage compared to browser/WebView playback. |
| **Seamless Reels with Preloading** | 1:1 finger-tracking vertical drag with lockstep edge-to-edge slide animations (zero black gaps), standby `MediaPlayer` pre-buffering for instant next-reel playback, tap to pause/play, double-tap to like, and sound toggle. |
| **Immersive Fullscreen Mode** | One-tap edge-to-edge fullscreen toggle on Reels and Home — hides the Android status bar, system navigation bar, and bottom tab bar. Press Back or tap exit anytime. |
| **Original-Quality Video Downloads** | Automatically selects the highest-resolution stream (`width × height`) and saves directly to `Downloads/Litegram_<user>_<id>.mp4` via Android's native `DownloadManager` on Reels, Home videos, and Explore. |
| **Home Feed, Stories & Explore** | Native Stories tray, auto-playing Home feed with view recycling, 3-column Explore grid with fullscreen native viewer, and native Like/Unlike support. |
| **Watched-Video Tracking** | Uses real cursor pagination (`max_id` + `session_paging_token`) and persists watched video IDs locally so you don't see the same videos repeatedly across scrolls or restarts. |
| **90Hz / 120Hz High Refresh Rate** | Requests the highest native-resolution display mode (`preferredDisplayModeId`) for smooth scrolling on high-refresh-rate Android screens. |
| **Privacy & Minimal RAM** | Blocks analytics/telemetry endpoints (`/logging_client_events`, `/falco`, `/ajax/bz`), disables geolocation, and only opens an on-demand WebView for Login or DMs (destroyed immediately on exit). |

## Screenshots

<p align="center">
  <img src="docs/screenshot-reels.png" alt="Litegram Fullscreen Native Reels Player on Android" width="300" />
</p>

<p align="center">
  <em>Immersive edge-to-edge native Reels player with hardware GPU decoding, original-quality download button, sound toggle, and fullscreen control.</em>
</p>

## Architecture

```
app/src/main/java/com/litegram/app/
├── MainActivity.java      # Native Home, Stories, Reels, Explore UI, 90/120Hz, Fullscreen & Downloads
├── NativeVideoView.java   # Hardware TextureView + MediaPlayer with standby next-video preloading
├── IgApi.java             # Lightweight HttpURLConnection client, cookie auth, pagination & watched filter
├── ImageLoader.java       # RGB_565 downsampled memory LruCache + disk cache + background preloader
├── MediaItem.java         # Feed/Reel media data model
└── WebActivity.java       # On-demand WebView for Login, security checkpoints, and DMs (destroyed on close)
```

## Build from Source (Gradle-Free)

Litegram compiles directly with the Android SDK build tools and JDK 17 — no Gradle daemon or Android Studio required.

### Prerequisites
- **JDK 17** (`javac`, `jar`, `java`, `keytool` in `PATH`)
- **Android SDK** (`platforms/android-34/android.jar` and `build-tools/34.0.0`: `aapt2`, `d8.jar`/R8, `zipalign`, `apksigner`)
- Set `ANDROID_HOME` (defaults to `C:\android` on Windows)

### Build & Install

```powershell
# Build debug-signed APK (~45 KB) -> bin\Litegram.apk
powershell -ExecutionPolicy Bypass -File .\build.ps1

# Install on a connected Android device
adb install -r .\bin\Litegram.apk
```

### Release Signing

Never hardcode keystore credentials. Pass your signing configuration via environment variables before running `build.ps1`:

```powershell
$env:LITEGRAM_KEYSTORE = "C:\path\to\release.keystore"
$env:LITEGRAM_KEYSTORE_PASS = "your-keystore-password"
$env:LITEGRAM_KEY_ALIAS = "your-key-alias"

powershell -ExecutionPolicy Bypass -File .\build.ps1
# Output: bin\Litegram-release.apk
```

## Disclaimer

Litegram is an independent, unofficial lightweight client built for personal use and performance experimentation. It is not affiliated with, endorsed by, or connected to Instagram or Meta Platforms, Inc.
