# AniStream

A native Android anime catalogue built with Kotlin, Jetpack Compose, Material 3
and AndroidX Media3. Episode lists come from **Anivexa**; catalogue metadata and
artwork come from **AniList**, the catalogue Anivexa is built on. Playback is
resolved by a separate, authorized `PlaybackProvider` layer and is never derived
from metadata.

- **Package:** `com.anistream.app`
- **App name:** AniStream
- **Minimum Android:** API 24
- **Compile / target SDK:** 34
- **Build system:** Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24
- **CI:** `.github/workflows/android-build.yml`
- **Migration record:** [`docs/ANIVEXA_MIGRATION.md`](docs/ANIVEXA_MIGRATION.md)

## What is implemented

### Catalogue (real data, no demo titles)

AniStream has one anime integration — [Anivexa API][anivexa] — for episode lists.
Anivexa exposes no search, browse, detail or artwork route and declares AniList
its catalogue and identity layer, so the app queries AniList directly for
metadata and keys everything by AniList id. This is documented in
[`docs/API.md`](docs/API.md) and in the UI; it is not a hidden second provider.

[anivexa]: https://github.com/walterwhite-69/Anivexa-API

- Home: featured banner, airing now, completed and highly rated, continue
  watching.
- Explore: **Popular**, **Airing now**, **Completed**, **Upcoming** and the
  **weekly schedule**, plus genre filters and paging (25 titles per page).
- Search: live search over the AniList catalogue, 400 ms debounce, recent-search
  history, loading, empty and error states.
- Anime details: wide artwork, poster, English/romaji/native titles, synopsis,
  genres, format, status, episode count, duration, studio, score, release year,
  trailer link and the official streaming providers AniList lists.
- Episodes: real episode titles, air dates, thumbnails and sub/dub flags, with
  Anivexa's provider recorded so the list's origin is visible.
- Weekly schedule grouped by weekday from AniList airing times.
- In-memory TTL cache per query plus an on-disk HTTP cache.
- AniList failures surface as readable retry messages, including `429`.

### Library and resume

- Room database for watchlist and watch history.
- Per-episode playback position and duration, completion at 90%.
- Continue-watching row appears only for episodes with real playback progress.
- History and watchlist remain available offline.
- DataStore settings: Midnight / Dark / AMOLED theme, autoplay, preferred
  quality, search history, Anivexa server address.

### Playback

Playback is independent of the catalogue and built around an extension point:

- `PlaybackProvider` resolves one episode into a `PlaybackResolution`, and
  `PlaybackProviderRegistry` tries the registered providers in order.
- Media3 plays direct HLS (`.m3u8`), DASH (`.mpd`) and progressive (`.mp4`,
  `.m4v`, `.mkv`, `.webm`, `.mov`) sources, with quality switching, audio and
  subtitle tracks, play/pause, seek, previous/next, fullscreen, resume, progress
  saving and autoplay.

**Bundled provider: authorized media sources.** Anivexa's providers are scrapers
of third-party streaming sites, and its extractors decrypt AES-wrapped manifests
and unwrap XOR-obfuscated segments — none of that is authorized or permitted, so
none of it is wired in (see [`docs/PLAYBACK.md`](docs/PLAYBACK.md)). Instead the
player's "no playable source" screen accepts a direct HLS/MP4 address you are
allowed to play for that episode — your own file server, a licensed copy, or
public-domain footage. It is stored on the device for that episode only and
handed to Media3.

With nothing saved, every episode resolves to an explicit `UNAVAILABLE` result.
The player then explains that nothing can be played, lists the title's official
providers, and opens them outside the app. AniStream never scrapes a page,
extracts an `m3u8`, decrypts a manifest, or bypasses DRM, authentication,
anti-bot protection or geo-restrictions, and it never shows a fake player.

### UI

Dark anime-themed Material 3 design with three palettes (Midnight, Dark, AMOLED),
poster cards, a wide featured header, responsive grids, skeleton loading,
empty/error states and Coil image caching.

Screens: Home, Explore, Search, Anime Details, Episode List, Player, Library
(Watchlist + History), Profile, Settings.

## Configuration

Anivexa is self-hosted and publishes no public instance: `git clone`, `npm ci`,
`node server.js` (port 4000 by default). The app defaults to
`http://10.0.2.2:4000/`, the emulator's alias for the host machine. On a real
device set **Settings → Anivexa server** to your LAN or HTTPS address; for a plain
HTTP LAN address add that host to
`app/src/main/res/xml/network_security_config.xml` (only loopback hosts are
permitted by default). Without a reachable server, titles still load and the
episode list is empty — nothing is invented.

AniList needs no key.

## Verified API and limits

Details, sample payloads and observed quirks are in [`docs/API.md`](docs/API.md);
the verification run is in [`docs/ANIVEXA_MIGRATION.md`](docs/ANIVEXA_MIGRATION.md).

- Anivexa was cloned, built and run locally on 29 Nov 2026. `/map/:id` and
  `/episodes/:providers/:id?map=false` answered with real data; for AniList 16498
  `pahenime` returned 25 sub + 25 dub episodes and `animeheaven` 25 sub episodes
  in ~3 s. 11 of 13 providers returned 403s, "not confident" matches or errors
  from a datacenter IP.
- Anivexa errors are delivered inside HTTP 200, per provider (`{"error": …}`).
- Anivexa has **no licence file** (GitHub reports no licence), so none of its code
  was copied; only its documented route contract was used.
- Anivexa has **no catalogue route**; AniList supplies search, browse, artwork
  and episode metadata. AniList has no key requirement and a ~90 req/min limit.
- Anivexa episode numbers are floats and provider-specific; the app publishes one
  provider's list per title and never merges numbering.

## Project structure

```
app/src/main/java/com/anistream/app/
  AniStreamApplication.kt, MainActivity.kt
  core/common/                 error mapping, episode slug + number parsing
  data/remote/                 data-source contract, Anivexa + AniList data source
  data/remote/anilist/         AniList GraphQL client, DTOs, queries, mappers
  data/remote/anivexa/         Anivexa routes, base-URL config, episode parser
  data/local/                  Room database, entities, DAOs, migration
  data/repository/             catalogue, library, settings, media-source impls
  domain/model/                domain models
  domain/repository/           repository contracts
  player/engine/               Media3 ExoPlayer engine
  player/provider/             PlaybackProvider, catalog and registry
  player/provider/usermedia/   authorized media source provider
  player/source/               source classification and quality ordering
  player/state/                playback and track state
  ui/navigation/               Compose Navigation + bottom bar
  ui/screen/                   home, explore, search, details, episodes,
                               player, library, profile, settings
  ui/component/                poster cards, rows, states, skeletons
  ui/theme/                    Material 3 palettes and typography
  di/AppContainer.kt           manual dependency injection
app/src/test/                  JVM unit tests, captured API fixtures, Robolectric
app/src/androidTest/           instrumented Media3 playback test + sample clip
docs/API.md                    verified data reference and limitations
docs/PLAYBACK.md               playback design and provider review
docs/ANIVEXA_MIGRATION.md      migration record, evidence and acceptance status
```

Architecture is clean MVVM: UI → ViewModels → domain repositories → remote and
Room data sources, with playback isolated behind `PlaybackProvider`.

## Build only through GitHub Actions

The project is intentionally **not built locally**; the workflow compiles and
packages it on an Ubuntu runner.

1. Push to `main`, `develop` or a `freebuff/**` branch, or run **Android Build →
   Run workflow** manually (needed for other branches).
2. The workflow uses the runner's preinstalled Android SDK, installs platform
   34 if needed, runs `./gradlew testDebugUnitTest`, then
   `./gradlew assembleDebug`.
3. Download **AniStream-debug-apk** from the run's *Artifacts* section.

The instrumented playback test runs with `./gradlew connectedDebugAndroidTest` on
a device or emulator; it is not part of the APK workflow.

> Release signing is not configured. The workflow produces a debug APK. Add
> signing secrets and a release step only when credentials exist; never commit
> keystores or passwords.

## Tests

Run remotely by the workflow:

- Anivexa episode parsing against a **real captured response**: sub/dub merge,
  domain mapping, provider `error` objects, empty and malformed bodies,
  wrong-AniList-id rejection, fractional numbering, provider preference order.
- AniList DTO → domain mapping and the weekly schedule grouping against a
  captured GraphQL payload.
- Anivexa data source over MockWebServer: search totals, TTL cache, detail
  merging AniList + Anivexa, Anivexa failure still returning the title, an
  unconfigured server making no request, AniList `503`, invalid slugs, browse
  variables.
- Authorized media provider: native HLS/MP4 plans, missing source, provider-page
  refusal.
- Playback source resolution: direct media detection, MIME types, provider-page
  classification, headers, quality ordering and unavailable sources.
- Playback provider registry: discovery order, throwing providers, unplayable
  resolutions, a provider's own explanation, quality preference never adding
  sources, and the official-link fallback.
- Player states: native preparation, provider-labelled direct playback,
  provider fallback, one automatic re-resolve after a native error, and
  metadata-only episodes.
- Library repository (progress, completion, resume preservation, watchlist).
- Room DAOs under Robolectric (history, resume, completion, watchlist, media
  sources) and the v1 → v2 migration SQL.
- ViewModel state for Home, Search, Details and Player.

Instrumented (`./gradlew connectedDebugAndroidTest`, or the manual
`Android Playback Test` workflow): `Media3SamplePlaybackTest` plays a bundled,
freely licensed sample MP4 (attribution in
`app/src/androidTest/assets/ATTRIBUTION.md`) through the production Media3 engine
and asserts a ready state, a real duration, advancing playback and pause. It
passed on an API 30 x86_64 emulator (run `46315308860`), which also caught a real
engine bug: an HTTP-only data source refused `file://` sources.

```bash
./gradlew testDebugUnitTest        # run by CI
./gradlew assembleDebug            # run by CI
./gradlew connectedDebugAndroidTest  # needs a device/emulator
```

## Data source and authorization

AniStream does not host, re-encode or proxy video. Episode lists come from the
user's own Anivexa deployment; catalogue metadata and artwork come from AniList.
No Anivexa streaming provider is enabled because none can be shown to be
authorized to distribute the content, and Anivexa's extraction path (AES manifest
decryption, XOR segment unwrapping, anti-bot nonce rotation, header spoofing) is
out of bounds for this app. Video only plays from a direct address the user saved
themselves. Official provider links open in the user's browser or the provider's
app under that provider's own terms.

Anivexa is an unofficial community project with no licence, and it is not
affiliated with, endorsed by, or authorized by AniList, any studio, or the sites
it scrapes.

## Credits

Anivexa API ([`walterwhite-69/Anivexa-API`](https://github.com/walterwhite-69/Anivexa-API),
no licence declared) provides episode lists. AniList (`graphql.anilist.co`)
provides catalogue metadata and artwork. Metadata and artwork belong to their
respective rights holders. The bundled test clip is Big Buck Bunny © Blender
Foundation, CC BY 3.0.
