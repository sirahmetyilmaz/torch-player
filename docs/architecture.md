# Torch Player — Technical notes

[← README](../README.md)

An Android app that imports and plays the user's own remote M3U/M3U8 or Xtream Codes
sources locally. The app provides no streams, subscriptions or content.

## Architecture

- Single Activity, Jetpack Compose and Navigation Compose
- A Media3/ExoPlayer-based player controller, independent of the UI layer
- Room tables for sources, channels, staged imports and per-user state
- Room `PagingSource` + Paging 3 for large channel lists
- Coil for logos; rows request images only as they become visible
- M3U parsing over OkHttp without buffering the whole response body in memory
- An isolated Xtream API client, tolerant normalisation of provider JSON and bounded
  parallel catalogue loading
- English and Turkish string resources, with an in-app language picker

## Xtream Codes data layer

Source profiles support both `M3U` and `XTREAM` types. The Xtream server address is
normalised while keeping the protocol (HTTP/HTTPS), port and base path the user chose.
The username and password are encrypted with an AES-GCM key protected by the Android
Keystore, and app backups are disabled. API and stream URLs contain credentials, so they
are never logged, written into error messages or put into Navigation routes. Live, movie
and episode URLs are built only when playback needs them.

The `player_api.php` client covers account authentication, live/VOD/series categories and
lists, movie details and series info. Missing or null fields and string-vs-number
differences are normalised at the DTO/parser boundary; one broken catalogue entry doesn't
stop the rest from importing. Categories keep the provider's response order via
`sort_order`.

The Room schema adds tables for the Xtream account, categories, live streams, movies,
movie details, series, seasons, episodes, a detail cache and per-item user state. Movie
and series lists page over lightweight catalogue rows. Movie details and series
season/episode data are fetched when the user opens a detail screen and cached locally
with `fetched_at`. Favorites are kept apart from catalogue rows, so they survive refreshes.

When a source is added or edited, authentication and the whole catalogue are fetched
successfully from the network first. Only then are the profile/credential update and the
activation of the new generation done in a single Room transaction. A network or parse
error never leaves an empty profile; the existing profile, credentials and working
library stay untouched.

## Home and catalogue experience

On phones the main navigation has Home, Live TV, Movies and Series. The active source can
be switched from the top bar, which also gives access to source management and refresh.
Tab contents are kept with saveable state, so going from a catalogue to a detail screen
and back doesn't needlessly reset the Paging/Lazy list position.

Home runs on profile-aware Room queries. Each section loads at most 14 items; large
catalogues are never loaded into memory and trimmed in the UI layer. Sections include
Continue Watching, My List, favorite channels, recently watched channels and the latest
movies and series.

Live TV is a compact paged list; the movie and series catalogues use an adaptive
`LazyVerticalGrid`. Search, category and favorite filters are applied in the Room/Paging
queries and the provider's category order is preserved. Posters, covers and channel logos
are loaded through Coil with requests sized to the card. Loading, empty and refresh-error
states keep the local library usable.

The Xtream source form validates empty fields before any network request. The password is
hidden by default and has an accessible show/hide toggle; this UI behaviour doesn't change
how credentials are stored, encrypted or redacted.

## M3U import and safe refreshes

The parser works line by line and reads `EXTINF`, `tvg-id`, `tvg-name`, `group-title`,
`tvg-logo`, the channel number and the common catch-up attributes. Channels are written to
the `channel_staging` table in batches of 2,000 rows (a size chosen by measurement). Once
the download and parse have fully finished, a short Room transaction switches the staged
generation to the active library and deletes the old generation. On a network, HTTP or
parse error the staging data is cleared and the working library is left untouched.

Activation and old-generation cleanup run through Room DAO queries on the same
transaction connection. That way the `channels` invalidation reaches open PagingSources and
the app doesn't need a restart after a refresh.

Favorites live in a separate `channel_user_states` table, keyed by source and a stable
provider key. The key prefers `tvg-id`, then normalised provider metadata, and as a last
resort the URL structure without credentials or query. The key is a SHA-256 digest;
usernames, passwords and tokens never appear in keys or logs. As long as the provider keeps
the same `tvg-id`, favorites survive a refresh even if the URL or channel name changes.

The order in which provider categories first appear in the M3U is written to `group_order`
on every refresh; category queries don't sort alphabetically. The content type is decided
from explicit M3U metadata or exact `/live/`, `/movie/`, `/series/` URL path segments as
`LIVE`, `MOVIE`, `SERIES` or `UNKNOWN`. Entries that can't be classified are shown under
Live TV as a safe fallback, so nothing gets lost.

In debug builds a refresh logs the time spent on connecting, streaming read/parse,
identity matching, staging inserts, activation and old-generation cleanup, using only
channel counts and durations. URLs, paths, queries and credentials are never logged. The
UI doesn't fake a percentage; it shows the connecting, reading, channels-processed,
library-update and done stages.

Player controls are visible on open and hide after about three seconds without
interaction. Tapping the video toggles them, and interacting with a control restarts the
timer. In full screen, Back first leaves full screen; seeking isn't offered where a live
stream doesn't support it. The controls respect the display cutout, status/navigation bars
and gesture insets; on narrow widths the title moves below the buttons to avoid overflow.

## Network security

IPTV sources may use `http://` on domains, IPs and ports that can't be known in advance,
so the app-wide `base-config` in `res/xml/network_security_config.xml` allows cleartext
HTTP and the manifest links to that file explicitly. There is also the
`usesCleartextTraffic` fallback for API 23.

Cleartext traffic isn't encrypted; others on the network can read or modify it. Allowing
it is a deliberate choice for IPTV compatibility. On the HTTPS side the Android system CA
store and standard certificate validation are kept; there is no custom CA, relaxed
certificate checking or hostname bypass.

The player uses `DefaultHttpDataSource`, the `TorchPlayer/1.0 Media3` User-Agent, Media3's
default LoadControl and a same-protocol redirect policy. Experimental transport, VLC header
and buffer A/B profiles have been removed from the production source tree.

## Privacy

Full source/stream URLs are stored only as far as needed, in the app's private Room
database with backups disabled. Channel URLs are never passed through Navigation routes.
Usernames, passwords, tokens, queries and full URLs are never logged or shown on error
screens. Media3 failure causes are shown to the user as safe, localised categories.

## Local verification

Requires JDK 17 and Android SDK 37.

```powershell
.\gradlew.bat testDebugUnitTest lint assembleDebug assembleRelease
```

The unit tests cover the streaming M3U parser, content type/count regressions, Xtream auth
and tolerant JSON mapping, category order, season/episode normalisation, safe stream URL
building, credential redaction, atomic sync, favorite persistence, source isolation,
Room/Paging queries and the Room migrations. Synthetic benchmark numbers are only a
regression baseline, not a performance guarantee on real devices.
