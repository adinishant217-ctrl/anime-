# AniStream

A native Android anime catalogue built with Kotlin, Jetpack Compose, Material 3
and AndroidX Media3. Catalogue, artwork and episode metadata come from a live
Jikan v4-compatible API; playback is resolved by a separate, authorized
`PlaybackProvider` layer and is never derived from metadata.

- **Package:** `com.anistream.app`
- **App name:** AniStream
- **Minimum Android:** API 24
- **Compile / target SDK:** 34
- **Build system:** Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24
- **CI:** `.github/workflows/android-build.yml`

## What is implemented

### Catalogue (real data, no demo titles)

Metadata comes from **Jikan**, the open MyAnimeList API. The public
`api.jikan.moe` host was discontinued on 1 October 2026, so the app talks to a
maintained Jikan v4-compatible deployment (`https://api.tenrai.org/v1/`) and the
base URL is a single constant, so a self-hosted Jikan instance works unchanged.

- Home: featured banner, airing now, completed and highly rated, continue
  watching.
- Explore: **Popular**, **Airing now**, **Completed**, **Upcoming** and the
  **weekly schedule**, plus genre filters and paging (25 titles per page).
- Search: live search over the whole MyAnimeList catalogue (tens of thousands of
  titles, old and new), 400 ms debounce, recent-search history, loading, empty
  and error states.
- Anime details: wide header artwork, poster, English/Japanese titles, synopsis,
  genres, type, status, episode count, duration, studio, producers, score,
  release date, trailer link and the official streaming providers listed by
  Jikan.
- Episodes: real episode titles, air dates, thumbnails where Jikan publishes
  them, numbering and resume progress. Titles with more than 500 episodes show
  the first 500 entries and say so.
- Weekly schedule grouped Monday → Sunday from the provider's broadcast days.
- In-memory TTL cache per query plus an on-disk HTTP cache, so repeat navigation
  does not re-hit the rate-limited API.
- Requests are throttled to the provider's published limits; a `429` is retried
  once after its `Retry-After` hint instead of failing immediately.

### Library and resume

- Room database for watchlist and watch history (unchanged schema).
- Per-episode playback position and duration, completion at 90%.
- Continue-watching row appears only for episodes with real playback progress.
- History and watchlist remain available offline.
- DataStore settings: Midnight / Dark / AMOLED theme, autoplay, preferred
  quality, search history.

### Playback

Playback is deliberately independent of the metadata API and is built around an
extension point:

- `PlaybackProvider` resolves one episode into a `PlaybackResolution`, and
  `PlaybackProviderRegistry` tries the registered providers in order.
- `PlaybackSourceCatalog` / `CatalogPlaybackProvider` let an authorized provider
  supply sources while reusing the shared classification, header and
  quality-ordering logic in `PlaybackResolver`.
- Media3 plays direct HLS (`.m3u8`), DASH (`.mpd`) and progressive (`.mp4`,
  `.m4v`, `.mkv`, `.webm`, `.mov`) sources, with quality switching, audio and
  subtitle tracks, play/pause, seek, previous/next, fullscreen, resume, progress
  saving and autoplay.
- An expired temporary source is re-resolved once before the error UI is shown.

**Bundled provider: Jellyfin.** Jikan publishes metadata only and no free anime
streaming service documents a third-party playback API (see
[docs/PLAYBACK.md](docs/PLAYBACK.md) for the provider review). The one authorized
direct-playback path AniStream ships is the user's own Jellyfin library: add the
server address and an API key in **Settings → Playback provider**, and episodes
that exist in that library play in the native Media3 player, direct-play or HLS.

With no Jellyfin server configured, every episode resolves to an explicit
`UNAVAILABLE` result. The player then explains that nothing can be played, lists
the title's official providers, and opens them outside the app. AniStream never
scrapes a page, extracts an `m3u8`, or bypasses DRM, authentication, anti-bot
protection or geo-restrictions, and it never shows a fake player.

Adding another provider is one class plus one line in `AppContainer`; no screen,
ViewModel or metadata code changes.

### UI

Dark anime-themed Material 3 design with three palettes (Midnight, Dark, AMOLED),
poster cards, a wide featured header, responsive grids, skeleton loading,
empty/error states and Coil image caching.

Screens: Home, Explore, Search, Anime Details, Episode List, Player, Library
(Watchlist + History), Profile, Settings.

## Verified API and limits

Details, sample payloads and observed quirks are in [`docs/API.md`](docs/API.md).

- **Public Jikan is gone.** `api.jikan.moe` no longer answers (connection
  timeout during verification on 29 Nov 2026). The shutdown was announced for
  1 October 2026 and tracked in `jikan-me/jikan-rest#613`.
- **Selected endpoint:** `https://api.tenrai.org/v1/`, a free, no-auth
  Jikan-v4-schema deployment. Live-verified on 29 Nov 2026: search, detail,
  full detail, episodes, streaming links, top, seasons, schedule, genres, paging.
  Real posters from `cdn.myanimelist.net` return `200 image/jpeg`/`image/webp`.
- It is a beta community deployment, not an official service: no uptime SLA and
  a public limit of 4 requests/second and 120 requests/minute per IP. The client
  stays below both. It also offers higher limits through an `X-Server-Key`, which
  must never ship inside a mobile app.
- Jikan publishes **no episode number field**; the deployment sets `mal_id` to
  the episode number, with list position as a fallback. Episode identity is
  `{malId}-ep-{number}` inside the app.
- Jikan publishes **no video**. Streaming entries are JustWatch redirect links
  to providers' own pages, used only as navigation targets.
- Jikan has no banner field; the wide header uses the trailer's maximum image,
  falling back to the poster.

## Project structure

```
app/src/main/java/com/anistream/app/
  AniStreamApplication.kt, MainActivity.kt
  core/common/                 error mapping, episode slug + number parsing
  data/remote/                 data-source contract
  data/remote/jikan/           Jikan DTOs, API, mappers, cached data source
  data/local/                  Room database, entities, DAOs
  data/repository/             catalogue, library, settings implementations
  domain/model/                domain models
  domain/repository/           repository contracts
  player/engine/               Media3 ExoPlayer engine + request headers
  player/provider/             PlaybackProvider, catalog and registry
  player/source/               source classification and quality ordering
  player/state/                playback and track state
  ui/navigation/               Compose Navigation + bottom bar
  ui/screen/                   home, explore, search, details, episodes,
                               player, library, profile, settings
  ui/component/                poster cards, rows, states, skeletons
  ui/theme/                    Material 3 palettes and typography
  di/AppContainer.kt           manual dependency injection
app/src/test/                  JVM unit tests, real API fixtures, Robolectric
docs/API.md                    verified metadata reference and limitations
```

Architecture is clean MVVM: UI → ViewModels → domain repositories → remote and
Room data sources, with playback isolated behind `PlaybackProvider`.

## Build only through GitHub Actions

The project is intentionally **not built locally**; the workflow compiles and
packages it on an Ubuntu runner.

1. Push to `main`, `develop` or a `freebuff/**` branch, or run **Android Build →
   Run workflow** manually.
2. The workflow uses the runner's preinstalled Android SDK, installs platform
   34 if needed, runs `./gradlew testDebugUnitTest`, then
   `./gradlew assembleDebug`.
3. Download **AniStream-debug-apk** from the run's *Artifacts* section.

The workflow uploads test reports when a step fails and writes a summary with the
commit and artifact name.

> Release signing is not configured. The workflow produces a debug APK. Add
> signing secrets and a release step only when credentials exist; never commit
> keystores or passwords.

## Tests

Run remotely by the workflow:

- Jikan DTO → domain mapping and episode slug encoding against **real captured
  responses** in `app/src/test/resources/fixtures/`.
- Jikan data source: catalogue paging, genre browse, search total, detail with
  every episode page, episode lookup, TTL cache expiry, 429 retry, repeated 429
  failure and invalid slugs.
- Playback source resolution: direct media detection, MIME types, provider-page
  classification, headers, quality ordering and unavailable sources.
- Jellyfin provider: title/episode matching, direct-play vs HLS URL construction,
  unconfigured and invalid servers, missing titles/episodes, network and auth
  failures, movie entries, and the provider headers sent to Media3.
- Playback provider registry: provider discovery order, throwing providers,
  unplayable resolutions, a configured provider's own explanation, quality
  preference never adding sources, and the official-link fallback.
- Player states: native preparation, provider-labelled direct playback, provider
  fallback, one automatic re-resolve after a native playback error, and
  metadata-only episodes.
- Library repository (progress, completion, resume preservation, watchlist).
- Room DAOs under Robolectric (history, resume, completion, watchlist).
- ViewModel state for Home, Search, Details and Player.

```bash
./gradlew testDebugUnitTest        # run by CI, not required locally
./gradlew assembleDebug            # run by CI, not required locally
```

## Data source and authorization

AniStream does not host, re-encode or proxy video. It reads public metadata from
Jikan (data © MyAnimeList contributors) and plays video only from sources that an
authorized playback provider publishes. The bundled Jellyfin provider streams
files from a server the user owns or may access, using Jellyfin's documented
API. Official provider links open in the user's browser or the provider's app
under that provider's own terms.

Playback has not been verified on a physical Android device or emulator in this
environment: there is no Android runtime here and no Jellyfin library with
licensed anime to test against. The provider's resolution logic is covered by
unit tests against a fake Jellyfin client, and the player itself is the existing
Media3 implementation. Treat end-to-end playback as unverified until it is run
on a device with a configured library.

## Credits

Jikan is an open-source, unofficial MyAnimeList API
([`jikan-me/jikan-rest`](https://github.com/jikan-me/jikan-rest), MIT). Metadata
and artwork belong to MyAnimeList and their respective rights holders.
