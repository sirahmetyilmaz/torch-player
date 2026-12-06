<div align="center">

<img src="docs/banner.png" width="640" alt="Torch Player" />

**A modern IPTV player for Android phones and Android TV**

Add your own M3U / Xtream Codes sources and watch live TV, movies and series in one app,
with a programme guide, catch-up and multiple viewer profiles.

[![Release](https://img.shields.io/github/v/release/sirahmetyilmaz/torch-player?label=download&color=7c6cf2)](https://github.com/sirahmetyilmaz/torch-player/releases/latest)
![Platform](https://img.shields.io/badge/platform-Android%206.0%2B%20%7C%20Android%20TV-3ddc84)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff)
![License](https://img.shields.io/badge/license-MIT-blue)

<img src="docs/screenshots/phone-home.png" width="230" alt="Home" />
<img src="docs/screenshots/phone-live.png" width="230" alt="Live TV" />
<img src="docs/screenshots/phone-movies.png" width="230" alt="Movies" />

</div>

> **Note:** Torch Player is only a player. It ships no channels, streams, subscriptions or
> content of any kind. Users add sources they have the right to watch.

🇬🇧 English · 🇹🇷 [Türkçe](README.tr.md)

## Features

- **Sources:** M3U/M3U8 links and Xtream Codes accounts, with quick switching between sources
- **Live TV:** categories, search, favorites, now / next programme with a progress bar
- **TV guide (EPG):** XMLTV (gzip included) grid, ordered by channel number
- **Catch-up:** Xtream archive and M3U `catchup` templates (shift, append, flussonic, xc…)
- **Timeshift:** pause and rewind live TV, backed by a local FFmpeg remux
- **Movies and series:** poster grids, season / episode details, resume where you left off
- **Multiple viewers:** a "Who's watching?" screen, per-viewer favorites, a PIN-protected kids profile
- **Content safety:** 18+ category filter and a PIN parental lock
- **Reminders:** a notification before a programme starts
- **Sleep timer:** after a set time or when the programme ends
- **Auto refresh:** channel lists and the guide update in the background
- **Player:** Chromecast, picture-in-picture, playback speed, audio / subtitle track selection
- **Android TV:** leanback launcher and full D-pad focus and navigation
- **Languages:** English and Turkish UI, switchable in Settings

## Screenshots

| Home | Live TV | TV guide |
|:-:|:-:|:-:|
| <img src="docs/screenshots/phone-home.png" width="240" /> | <img src="docs/screenshots/phone-live.png" width="240" /> | <img src="docs/screenshots/phone-guide.png" width="240" /> |
| **Movies** | **Series** | **Who's watching?** |
| <img src="docs/screenshots/phone-movies.png" width="240" /> | <img src="docs/screenshots/phone-series.png" width="240" /> | <img src="docs/screenshots/phone-profiles.png" width="240" /> |
| **Settings** | **Add source** | |
| <img src="docs/screenshots/phone-settings.png" width="240" /> | <img src="docs/screenshots/phone-add-profile.png" width="240" /> | |

**Player**

<img src="docs/screenshots/phone-player.png" width="720" alt="Player" />

<sub>The channels and EPG in the screenshots are entirely fictional. Movie posters and videos are
Creative Commons open movies from the Blender Foundation (details below).</sub>

## Install

1. Download the latest `TorchPlayer-vX.Y.Z.apk` from the
   [Releases](https://github.com/sirahmetyilmaz/torch-player/releases/latest) page.
2. On your phone or Android TV, allow installing from unknown sources and open the APK.
3. On first launch, enter your M3U link or Xtream Codes details.

Requires Android 6.0 (API 23) or newer. `arm64-v8a` and `armeabi-v7a` devices are supported.

## Architecture

```
app/src/main/java/com/recthor/torchplayer/
├── core/        DI container, settings, viewer profiles, reminders, auto refresh
├── data/        Room database, M3U parser, Xtream API client, XMLTV parser, repositories
├── feature/     Compose screens: home, live, movies, series, epg, player, settings, source
├── playback/    Media3 player controller, catch-up URLs, timeshift, sleep timer
└── ui/          Theme, shared components, TV focus behaviour
```

- **UI:** single Activity, Jetpack Compose, Material 3, Navigation Compose
- **Data:** Room + Paging 3; large lists are paged instead of held in memory
- **Network:** OkHttp; M3U and XMLTV are parsed as a line-by-line stream
- **Playback:** Media3 ExoPlayer (HLS, DASH, RTSP, MPEG-TS) and Media3 Cast
- **Native:** a minimal FFmpeg build for remuxing only (LGPL, no decoders or encoders)
- **Security:** Xtream credentials are encrypted with Android Keystore AES-GCM; URLs and
  credentials are never logged

Refreshes are atomic: a new list is first written to staging tables and only activated in a
single transaction once it has fully arrived, so a network error never breaks the existing
library. See [docs/architecture.md](docs/architecture.md) for more (in Turkish).

## Build

Requires JDK 17+ and Android SDK 37.

```powershell
.\gradlew.bat assembleDebug        # debug APK
.\gradlew.bat testDebugUnitTest    # unit tests
```

For a signed release, add a `keystore.properties` file (ignored by git) at the repo root:

```properties
storeFile=C:/path/to/torch-player-release.jks
storePassword=...
keyAlias=torch
keyPassword=...
```

```powershell
.\gradlew.bat assembleRelease
```

Without that file, the release build is produced unsigned.

## License

The app code is licensed under [MIT](LICENSE). The bundled FFmpeg libraries are licensed under
LGPL v2.1; their notices are in [app/src/main/assets/third_party](app/src/main/assets/third_party).
Native build notes: [docs/native-timeshift-poc.md](docs/native-timeshift-poc.md).

### Open content used in the screenshots

- *Big Buck Bunny* © 2008 Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), peach.blender.org
- *Elephants Dream* © 2006 Blender Foundation / Netherlands Media Art Institute, [CC BY](https://creativecommons.org/licenses/by/4.0/), orange.blender.org
- *Sintel* © 2010 Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), durian.blender.org
- *Tears of Steel* © 2012 Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), mango.blender.org
- *Spring* © 2019 Blender Animation Studio, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), blender.org
- *Caminandes: Llama Drama* © 2013 Pablo Vazquez / Blender Foundation, [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/), caminandes.com

Poster images were taken from Wikimedia Commons and resized. Channel logos and the other
posters are fictional images made for this project.
