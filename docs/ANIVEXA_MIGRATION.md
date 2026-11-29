# Anivexa-only migration

Branch: `experiment/anivexa-only-migration` (created from `feat/real-episode-playback`).
`main` and `develop` are untouched; no pull request is open.

AniStream now has **one** external anime integration: [Anivexa API][anivexa] for
episode lists, with AniList — the catalogue and identity layer Anivexa is built
on — supplying search, browse, artwork and descriptions. Tenrai (the Jikan
v4-compatible metadata host) and Jellyfin have been removed.

[anivexa]: https://github.com/walterwhite-69/Anivexa-API

---

## 1. What Anivexa actually is

| Property | Finding |
| --- | --- |
| Repository | `walterwhite-69/Anivexa-API`, `package.json` name `all-api`, version 2.3.0 |
| Licence | **None.** No `LICENSE` file; GitHub reports `"license": null`. Default copyright applies, so Anivexa's code may not be copied into AniStream. Nothing was copied: the client in `data/remote/anivexa/` was written from the route contract only. |
| Stack | Node ESM, fetch-only, no build step; `server.js` (localhost dev) and a Vercel edge handler |
| Catalogue | **AniList GraphQL** (`core/anilist.js`), plus `arm.haglund.dev` for cross-site ids and `api.ani.zip` for episode metadata |
| Providers | 13 scrapers: anihq, reanime, anikoto, animegg, animenosub, anizone, aniwaves, pahenime, kaa, animedunya, animeonsen, anipm, animeheaven |
| Upstream relations | The README asks contributors to submit only self-hosting providers, but every bundled provider scrapes a third-party site, and its extractors decrypt AES-wrapped manifests and XOR-obfuscated segments |
| Activity | 135 stars, 182 forks, last push 2026-11-28, 1 open issue |

Anivexa is **not** official, licensed or endorsed by any studio, AniList or the
sites it scrapes. Nothing in the app describes it as such.

## 2. Routes and response schemas (read from source, then exercised)

Anivexa's complete surface, from `index.js`:

```
GET /map/:anilistId
GET /episodes/:anilistId
GET /episodes/:provider[/:provider...]/:anilistId?map=false
GET /watch/:provider/:anilistId/sub|dub/:provider-:episode
GET /stream/reanime/:anilistId/sub|dub/:episode
```

### Verification run

Method: `npm ci` and `node server.js` (port 4000) in a throwaway clone, then HTTP
requests against AniList ids only. **No `/watch` or `/stream` request was made**:
those return stream URLs extracted from the providers, which is exactly what this
migration is not allowed to use.

| Request | Result |
| --- | --- |
| `GET /` | `200` HTML landing page |
| `GET /map/16498` | `200` — `malId 16498`, `anidbId 9541`, `themoviedbId 1429`, `thetvdbId 267440`, `imdbId tt2560140`, synonyms, franchise edges |
| `GET /episodes/pahenime/animeheaven/16498?map=false` | `200`, 52,711 bytes, 2.9 s — `pahenime` sub 25 / dub 25, `animeheaven` sub 25 / dub 0 |
| `GET /episodes/animeheaven/16498?map=false` | `200` — 25 subtitled episodes, numbering `local`, `episodeOffset 0` |
| `GET /episodes/pahenime/16498?map=false` | `200` — 25 sub + 25 dub episodes |
| `GET /episodes/anihq/16498?map=false` | `200` with `{"error":"AniHQ could not confidently match AniList 16498: AniHQ HTTP 403"}` |
| `GET /episodes/anizone/16498?map=false` | `200` with `{"error":"AniZone match not confident for AniList 16498"}` |
| `GET /episodes/pahenime/animeheaven/99999999?map=false` | `200` with a per-provider `error` (`No data found for AniList ID 99999999`) |

Errors are delivered **inside a 200 response**, per provider, so the client
treats a provider key with `error` as "no episodes from that provider" rather
than a transport failure.

### Episode payload (real, trimmed)

```json
{
  "page": 1,
  "type": "filtered",
  "pahenime": {
    "meta": { "id": "db8e798f-…", "title": "Attack on Titan", "malId": 16498, "source": "pahenime" },
    "episodes": {
      "sub": [{
        "id": "watch/pahenime/16498/sub/pahenime-1",
        "audio": "sub", "number": 1, "sourceNumber": 1,
        "title": "To You, 2000 Years in the Future: The Fall of Zhiganshina (1)",
        "duration": 1560, "filler": false, "uncensored": false,
        "description": "After one hundred years of peace…",
        "image": "https://artworks.thetvdb.com/banners/episodes/267440/45160…"
      }],
      "dub": [],
      "raw": []
    }
  }
}
```

Fields the app reads: `number`, `sourceNumber`, `title`, `image`, `airDate`,
`duration`, `filler`, `audio`, `id`. `number` is a float upstream (specials can be
`1.5`); AniStream floors it and never publishes two episodes with the same number.

## 3. What Anivexa cannot do — and why AniList is still in the app

Anivexa exposes **no search, browse, detail, artwork or genre route**. Its own
notice says it "intentionally uses AniList as its catalog and identity layer",
and every route is keyed by AniList id.

AniStream therefore queries AniList's public GraphQL endpoint directly for
search, season/status/genre browsing, artwork, descriptions and the weekly
schedule, and uses Anivexa for episode lists. This is documented in code
(`data/remote/anilist/AnilistApi.kt`), in the UI (Settings → About, details
footer, profile) and here. It is **not** a hidden second metadata service: it is
the same catalogue Anivexa itself calls, needed because Anivexa does not proxy
it, and AniStream must use AniList ids anyway for episode lookup to work.

If a future Anivexa release adds a catalogue route, `AnivexaAnimeRemoteDataSource`
is the only file that has to change.

What is genuinely missing from the API:

| Capability | Status |
| --- | --- |
| Episode lists per title | Provided (per provider, per audio track) |
| Search / browse / posters / synopsis / genres | **Not provided** — supplied by AniList |
| Sub/dub flags per episode | Provided |
| Playback authorization for any provider | **Not established** — see §5 |

## 4. Identity and matching rules

- Catalogue identity is the **AniList id** (`slug`), e.g. `16498`.
- Episode identity is `EpisodeSlug` = `"<anilistId>-ep-<number>"`.
- Anivexa resolves a provider's series against the AniList id it was given and
  reports `meta.matchScore`, `numbering` and `episodeOffset`.
- Extra guard in `AnivexaEpisodeParser`: every episode id is
  `watch/<provider>/<anilistId>/…`. If any id names a **different** AniList id,
  the whole payload is discarded instead of merged, so a wrong season or sequel
  can never appear under the requested title.
- Only **one** provider's list is published per title (first in preference order
  with episodes: `pahenime`, then `animeheaven`, then a wider fallback list). Two
  providers' numbering is never merged, because split cour titles are counted
  differently and merging would invent episodes.
- An unmatched title yields no episodes, an empty list and no error banner; the
  details screen says the catalogue has no episodes for it.

## 5. Playback decision

**No Anivexa provider is enabled, and no Anivexa `/watch` or `/stream` route is
called.**

Reasons, in order:

1. **Authorization cannot be established.** Every provider is a scraper of a
   third-party streaming site. No licence, agreement or public statement from any
   of those sites permits redistribution to a third-party app, and the Anivexa
   README itself asks contributors not to add scrapers of third-party sites.
2. **The extraction techniques are on the prohibited list.** `extractors/`
   contains AES-128-CBC and AES-GCM payload decryption (Nova, MegaPlay, FlixCloud),
   WASM-derived playlist keys, XOR-obfuscated inline sources (VOE), and
   image-wrapped `.png`/`.webp` HLS segments with an XOR key. Anivexa's own README
   documents decrypting FlixCloud master playlists client-side.
3. **Anti-bot behaviour.** Providers rotate nonces from the upstream home page
   (`getSearchNonce` in `anihq.js`), spoof desktop user agents and send
   `X-Requested-With`/`Referer` headers to defeat challenge pages.
4. **Reliability.** Even from a clean datacenter IP, 11 of 13 providers returned
   403s, "not confident" matches or errors for a mainstream title.

What is implemented instead (`player/provider/usermedia/`):

- `AuthorizedMediaSourceProvider` is the only registered `PlaybackProvider`.
- It serves a **direct HLS/MP4/DASH/WebM/MKV URL the user saved for that episode**
  — their own file server, a licensed copy, or public-domain footage.
- The player's "no playable source" screen has an **Authorized media source**
  field. `PlaybackResolver.classify` accepts only direct media; a provider page is
  refused with an explanation rather than loaded.
- Sources are stored per `(animeSlug, episodeNumber)` in Room, so nothing is
  guessed for other episodes and the app never shows a fake playable state.

Media3 keeps working exactly as before: native `PlayerView`, HLS/DASH modules,
subtitle/audio track selection, resume position, lifecycle release.

## 6. Code changes

| Area | Change |
| --- | --- |
| `data/remote/anilist/` | **New** — GraphQL client, DTOs, queries, mappers |
| `data/remote/anivexa/` | **New** — route client, base-URL config, episode parser |
| `data/remote/AnivexaAnimeRemoteDataSource.kt` | **New** — implements `AnimeRemoteDataSource` |
| `data/remote/jikan/` (Tenrai) | **Removed** (4 files + 2 test files + 7 fixtures) |
| `player/provider/jellyfin/` | **Removed** (4 files + 3 test files) |
| `player/provider/usermedia/` | **New** — authorized source provider |
| `data/local/` | **New** `episode_media_source` table, DAO, `MIGRATION_1_2`; destructive fallback removed |
| `AppSettings` / SettingsRepository | Jellyfin URL/key replaced by `anivexaBaseUrl` |
| UI | Settings → Anivexa address; player → authorized source field; copy updated in details/home/profile |
| `AndroidManifest` | `network_security_config` permits cleartext only for `10.0.2.2`, `localhost`, `127.0.0.1` (self-hosted Anivexa on the development port) |

Database migration (v1 → v2) only **adds** a table:

```sql
CREATE TABLE IF NOT EXISTS `episode_media_source` (
  `animeSlug` TEXT NOT NULL, `episodeNumber` INTEGER NOT NULL, `url` TEXT NOT NULL,
  `mimeType` TEXT, `label` TEXT NOT NULL, `addedAt` INTEGER NOT NULL,
  PRIMARY KEY(`animeSlug`, `episodeNumber`)
)
```

Watch history, watchlist and settings are untouched, and
`fallbackToDestructiveMigration()` is gone, so an existing install keeps its data.

## 7. Configuration

Anivexa is self-hosted; it publishes no public deployment. The default base URL in
the app is `http://10.0.2.2:4000/` (the emulator's alias for the machine running
`node server.js`). On a real device set **Settings → Anivexa server** to your own
LAN or HTTPS address. For an HTTP LAN address, add that host to
`app/src/main/res/xml/network_security_config.xml`.

With no reachable server, titles still load (AniList) and the episode list is
simply empty — no placeholder episodes are invented.

## 8. Tests

Unit tests (`./gradlew testDebugUnitTest`, JVM + Robolectric):

- `AnivexaEpisodeParserTest` — real captured payload, sub/dub merge, domain
  mapping, provider error objects, empty/malformed bodies, wrong-AniList-id
  rejection, fractional numbering, provider preference, dub-only lists.
- `AnilistMappersTest` — summary/detail mapping, HTML and source-credit cleanup,
  streaming-link filtering, missing fields, enum humanizing, schedule grouping.
- `AnivexaAnimeRemoteDataSourceTest` — MockWebServer: search mapping and totals,
  in-memory cache, detail merging AniList + Anivexa, Anivexa 503 still returning
  the title, unconfigured base URL making no request, AniList 503 failure,
  non-numeric slug rejection, browse variables.
- `AuthorizedMediaSourceProviderTest` — native HLS/MP4 plans, missing source,
  provider-page refusal.
- `EpisodeMediaSourceTest` — DAO round-trip and migration SQL against real SQLite.
- Existing history/watchlist/ViewModel/resolver tests kept and updated.

Instrumented (`./gradlew connectedDebugAndroidTest`):

- `Media3SamplePlaybackTest` plays a bundled, freely licensed sample MP4 through
  the production `Media3PlaybackEngine` and asserts `STATE_READY`, a real
  duration, advancing position and pause. Attribution in
  `app/src/androidTest/assets/ATTRIBUTION.md`.

Run it with `.github/workflows/android-playback-test.yml` (manual dispatch; API 30
x86_64 emulator). Two real defects were found and fixed by running it rather than
assuming:

1. The test originally released the player off the main looper — ExoPlayer is
   single-threaded, so every player call now goes through `runOnMainSync`.
2. `Media3PlaybackEngine` passed a `DefaultHttpDataSource.Factory` straight to
   `DefaultMediaSourceFactory`, which forces **every** URI scheme through the HTTP
   data source, so a local `file://` clip failed with `ERROR_CODE_IO_UNSPECIFIED`.
   It now wraps the HTTP factory in `DefaultDataSource.Factory`, so HTTP(S) keeps
   its timeouts while `file://`, `content://` and `asset://` sources resolve too.

## 9. Acceptance status

| # | Criterion | Status |
| --- | --- | --- |
| 1 | Library/search working | Implemented (AniList browse/search); unit-tested over HTTP |
| 2 | Details and posters working | Implemented; unit-tested against a captured AniList payload |
| 3 | Episode lists working | Implemented against Anivexa; verified against a local Anivexa for AniList 16498 |
| 4 | Watchlist and history working | Unchanged Room paths; DAO tests pass |
| 5 | Authorized playback source available | Implemented (user-supplied direct media only) |
| 6 | Actual playback verified in Media3 | **Yes** — `Media3SamplePlaybackTest` passed on an API 30 x86_64 emulator (run `46315308860`): ready state, real duration, advancing position, pause |
| 7 | Tenrai and Jellyfin removed | Done; no references remain in `app/src` |
| 8 | Unrelated features preserved | Theme, search history, progress/resume, autoplay, official links, profile/library untouched |

## 10. Build and test results

| Item | Value |
| --- | --- |
| Branch | `experiment/anivexa-only-migration` (from `feat/real-episode-playback`, `548d1e2`) |
| Commit | `d6d5486` |
| Unit tests | `./gradlew testDebugUnitTest` — **78 tests, 0 failures** |
| Build | `./gradlew assembleDebug` — `BUILD SUCCESSFUL` |
| Build workflow | `Android Build` run [`46316306761`](https://github.com/adinishant217-ctrl/anime-/actions/runs/46316306761) |
| APK artifact | `AniStream-debug-apk` (`app-debug.apk`, 21,611,206 bytes, sha256 `8a3fc7328633b8f56f796849b93231d792def145b3bb8d4d62c1b086b5cf54a1`) |
| Playback workflow | `Android Playback Test` run [`46315308860`](https://github.com/adinishant217-ctrl/anime-/actions/runs/46315308860) — emulator API 30 x86_64, `Media3SamplePlaybackTest` passed |

Earlier runs in the same branch (`46312233443`, `46315950303`) failed and are kept
as history: they exposed four real defects — a missing string helper, a wrong
test assertion, lowercase enum casing (`Tv`), a MIME-only media source being
rejected, and a `ftp://` address being coerced into `https://`. All are fixed.

## 11. Known limitations

- Anivexa has no catalogue route, so AniList remains a second HTTP dependency for
  metadata (documented above, not hidden).
- A device cannot reach `10.0.2.2`; the Anivexa address must be set per device.
- Upstream provider availability changes daily; `pahenime` and `animeheaven`
  answered during verification, the other eleven did not.
- Fractional episode numbers (`1.5` recaps) are floored to `1` and dropped when
  they collide with an existing number.
- No Anivexa provider is a legal playback source for this app, so an episode only
  plays when the user supplies a direct media URL.
