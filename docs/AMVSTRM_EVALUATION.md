# AMVSTRM API evaluation (isolated experiment)

Branch: `experiment/amvstrm-evaluation`, based on `feat/real-episode-playback`
(the branch that carries Tenrai/Jikan metadata and Jellyfin playback).

Evaluated: **29 November 2026**, repository `amvstrm/api` at commit
`3706a64` ("Update README.md"), GitHub API state `archived: true`,
`license: GPL-3.0`, last push `2025-07-08`.

**Verdict up front: stop. The public API no longer exists, the project is
archived, the domain has been resold to an unrelated gambling site, and the only
video path in the source is unauthorized GogoAnime extraction. Nothing was
connected to AniStream, and no code was copied.**

## 1. What the repository is

`amvstrm/api` is a Bun + Elysia.js server, "the bun version of amvstrm/API",
explicitly described in its own README as:

> This is the final development of the API, and we will also be sunsetting the
> domain and the entire project.

The sibling site repository `amvstrm/amvstrm` is also archived and says the
project was shut down. No replacement deployment is announced.

Source layout (`src/`): `index.ts`, `middlewares.ts`, `modules/{v1,v2}.ts`,
`routes/{index,v1,v2}.ts`, `types/{v1,v2}.d.ts`, and `utils/` with
`aniquery`, `base64`, `customProvider`, `env`, `gogoauth`, `gogostream`,
`processCustomData`, `zoro`.

Upstreams, read from the source and `.env.example`:

| Data | Upstream |
| --- | --- |
| Info, search, trending, popular, season, recommendations | AniList GraphQL (`graphql.anilist.co`, overridable via `ANILIST_PROXY`) |
| Anime → provider id mapping | `raw.githubusercontent.com/bal-mackup/mal-backup` JSON files |
| Episode lists (`/api/v2/episodes/:id`) | Consumet `META.Anilist#fetchEpisodesListById` → GogoAnime |
| v1 search/info/episodes/popular/season/recent/download | GogoAnime (`anitaku.bz` / `anitaku.pe`, `ajax.gogocdn.net`) |
| Skip times (`/api/v2/stream/skiptimes/:id/:ep`) | `api.aniskip.com/v2` |
| Stream (`/api/v1|v2/stream/:id/:ep`) | GogoAnime embed + `encrypt-ajax.php` |

Rate limit in `middlewares.ts`: `RATE_LIMIT` requests per `RATE_LIMIT_DURATION`,
default **80 requests / 60 000 ms**, plus a required user agent on the hosted
service (as documented in the project's older READMEs).

## 2. Endpoints evaluated

| Method | Route | Purpose |
| --- | --- | --- |
| GET | `/` , `/health` | liveness |
| GET | `/api/v1/search?q=&p=` | GogoAnime search |
| GET | `/api/v1/info/:id` | GogoAnime detail |
| GET | `/api/v1/episode/:id` | GogoAnime episode list |
| GET | `/api/v1/stream/:id/:ep` | GogoAnime stream |
| GET | `/api/v1/recent/:type`, `/download/:id` | GogoAnime recent/downloads |
| GET | `/api/v2/search?q=` | AniList search |
| POST | `/api/v2/search` | AniList advanced search |
| GET | `/api/v2/info/:id` | AniList detail + provider ids |
| GET | `/api/v2/episodes/:id` | episode list |
| GET | `/api/v2/stream/:id/:ep` | stream |
| GET | `/api/v2/stream/skiptimes/:id/:ep` | AniSkip |
| GET | `/api/v2/trending`, `/popular`, `/season/:season/:year`, `/recommendations/:id` | AniList lists |

## 3. Live checks (actual results)

Seven HTTPS requests in total, no retries, `--max-redirs 0` on the API routes so
no request was ever followed into the new owner's site beyond one hop used to
identify it. All from this workspace on 29 Nov 2026.

| Request | HTTP | Result |
| --- | --- | --- |
| `GET https://api.amvstr.me/health` | **301** | `Location: https://hi881a.com/health`, 0.05 s |
| `GET https://amvstr.me/health` | **301** | `Location: https://api.amvstr.me/health`, 0.05 s |
| `GET https://api.amvstr.me/api/v2/search?q=naruto` | **301** | `Location: https://hi881a.com/api/v2/search?q=naruto`, 0.12 s |
| `GET https://api.amvstr.me/api/v2/info/21` | **301** | `Location: https://hi881a.com/api/v2/info/21`, 0.05 s |
| `GET https://api.amvstr.me/api/v2/episodes/21` | **301** | `Location: https://hi881a.com/api/v2/episodes/21`, 0.05 s |
| `GET https://hi881a.com/health` (one hop, to identify the owner) | **301** | `Location: https://m.iogbet7.com/health`, 0.04 s — unrelated gambling site |
| `GET https://docs.amvstr.me/docs/api/usage` | no response | DNS `Could not resolve host` (NXDOMAIN) |

Body of every response: a Cloudflare `301 Moved Permanently` HTML page, not JSON.
`server: cloudflare`, no API headers, no CORS headers, no `application/json`
anywhere. The documented documentation host no longer resolves at all.

No endpoint answered `200`. There is no alternate API hostname in the repository,
and the previous `api.amvstr.ml` / `s2-api` hosts were retired years earlier.

## 4. Response structures (from the repository, not live)

Because no live JSON can be obtained, the shapes below are transcribed from
`src/types/v2.d.ts`, `src/types/v1.d.ts` and the route handlers, so they describe
what the server *would* return.

`GET /api/v2/info/:id` — AniList-derived, provider ids attached:

```json
{
  "code": 200,
  "message": "success",
  "id": 21,
  "idMal": 21,
  "id_provider": { "idGogo": "...", "idGogoDub": "...", "idZoro": "...", "idPahe": "..." },
  "title": "...",
  "description": "...",
  "coverImage": "...",
  "bannerImage": "...",
  "genres": ["Action"],
  "status": "...", "format": "...", "episodes": 0, "year": 1999,
  "season": "...", "duration": 0, "startIn": "...", "endIn": "...",
  "nextair": null,
  "score": { "averageScore": 0, "decimalScore": 0.0 },
  "popularity": 0, "siteUrl": "...", "trailer": null,
  "studios": { "nodes": [] }, "relation": []
}
```

`GET /api/v2/search?q=` and the list routes:

```json
{ "code": 200, "message": "success", "page": { "hasNextPage": true, "total": 0 },
  "results": [ { "id": "...", "malId": 0, "title": { "romaji": "...", "english": "...", "native": "..." },
                 "episodes": 0, "coverImage": { "large": "...", "medium": "..." }, "genres": [] } ] }
```

`GET /api/v2/episodes/:id`:

```json
{ "code": 200, "message": "success", "results": [ { "id": "episode-id", "number": 1, "title": "..." } ] }
```

`GET /api/v2/stream/:id/:ep` — the provider-specific part:

```json
{ "info": { "title": "...", "id": "...", "episode": "1" },
  "stream": { "multi": { "main": "https://.../master.m3u8", "backup": { "url": "https://..." } },
              "tracks": { "file": "...", "kind": "thumbnails" } },
  "iframe": [ { "name": "server", "iframe": "https://..." } ],
  "plyr": { "main": "https://plyr.link/p/player.html#<base64>", "backup": "..." },
  "nspl": { "main": "https://nspl.../player?p=<base64>", "backup": "..." } }
```

`GET /api/v2/stream/skiptimes/:id/:ep`:

```json
{ "code": 200, "found": true,
  "results": { "op": { "interval": { "startTime": 0, "endTime": 0 }, "skipType": "op", "skipId": "..." },
               "ed": { "interval": { "startTime": 0, "endTime": 0 }, "skipType": "ed", "skipId": "..." } } }
```

All sample values are omitted/neutral; no tokens, cookies or personal data are
reproduced here.

## 5. Does metadata work?

**Not through this API.** Every metadata route returns 301 to a third-party site.
The data model itself is AniList's, and AniList's own GraphQL API is a legitimate
public API — but going through AMVSTRM adds nothing over calling AniList directly,
and AniStream already gets the same class of data (MAL ids, titles, images,
genres, broadcast day, studios, streaming links) from the maintained Tenrai Jikan
deployment described in `docs/API.md`. There is no metadata capability here that
would justify a second, dead dependency.

## 6. Does episode information work?

**No live endpoint.** In the source, `/api/v2/episodes/:id` is implemented with
Consumet's `META.Anilist#fetchEpisodesListById`, which resolves the AniList id to
a GogoAnime slug via the MAL backup mapping and then **scrapes GogoAnime** for the
episode list. `/api/v1/episode/:id` scrapes GogoAnime directly. Neither is an
authorized episode source, and neither answers today.

## 7. Is an authorized video source available?

**No.** This is the decisive finding.

- `/api/v1/stream` and `/api/v2/stream` fetch an `anitaku.pe` episode page, locate
  the embed iframe, and call GogoAnime's `encrypt-ajax.php` with AES parameters
  built from hard-coded keys in `src/utils/gogostream.ts`, then decrypt the
  response to obtain the `.m3u8` / `.mp4` URLs. That is circumvention of an
  anti-scraping mechanism on a site that distributes anime without licenses.
- `src/utils/zoro.ts` contains the same pattern for `aniwatch.to` / `megacloud.tv`
  (including a third-party key endpoint); it is present but not routed.
- `/download/:id` scrapes GogoAnime download links.
- `src/utils/gogoauth.ts` pulls a GogoAnime cookie from a third-party GitHub
  repository — an opaque dependency and a supply-chain risk.

Using any of this would violate the experiment's own rules (no unauthorized
scraping, no paywall/anti-bot circumvention, no restricted-stream extraction) and
AniStream's stated policy that it never scrapes a page, extracts an `m3u8`, or
bypasses DRM or access controls. It is therefore not a candidate playback
provider — even if the service were still online.

## 8. Compatibility with AniStream's models

AniStream (this branch) is MAL/Jikan-rooted:

- `domain/model/Models.kt`: `AnimeSummary(slug, title, coverUrl, episodeLabel,
  totalEpisodes, rating, day, date, status, studio, synopsis, genres)`,
  `AnimeDetail(slug, title, japaneseTitle, coverUrl, score, producers, type,
  status, totalEpisodes, duration, releaseDate, studio, synopsis, genres,
  episodes, hasBatch)`, `Episode(slug, title, number, date, url, displayTitle)`,
  `EpisodeDetail(slug, title, url, releaseTime, previous/nextEpisodeSlug,
  defaultStreamUrl, qualities)`.
- `data/remote/jikan/JikanDtos.kt`: Jikan v4 schema (`mal_id`, `title`,
  `images.jpg/webp`, `aired`, `broadcast`, `score`, `genres`, `streaming`, …).
- Playback: `player/provider/PlaybackProvider.kt` (`PlaybackProvider`,
  `PlaybackSourceCatalog`, `CatalogPlaybackProvider`) with the Jellyfin provider
  as the only bundled implementation.

Mapping analysis if the API were alive:

| AMVSTRM | AniStream | Fit |
| --- | --- | --- |
| `idMal` | `JikanAnime.mal_id` | clean join key |
| `title`, `coverImage`, `bannerImage`, `genres`, `status`, `format`, `episodes`, `year`, `season` | `AnimeSummary` / `AnimeDetail` | fields map, new `AmvstrmAnimeDto` + mapper needed |
| `score.averageScore` (0–100) | `score` (display string) | formatting change |
| `episodes[]` (Gogo ids, scraped) | `Episode(mal_id-derived slug, number)` | slug scheme differs; AniStream encodes its own episode slugs |
| `id_provider.{idGogo,idGogoDub,idZoro,idPahe}` | no equivalent, and none may be used | unusable |
| `/stream` payload | `PlaybackResolution` | would require a provider scraping Gogo — rejected |
| `/stream/skiptimes` | no field | optional future feature only if an authorized source existed |

Integration surface, had it been viable, would have been one `PlaybackProvider`
implementation plus one line in `AppContainer` — but that provider would have to
be an *authorized* catalogue. There is none here.

## 9. GPL-3.0 considerations

- `amvstrm/api` is GPL-3.0. Any code copied into AniStream, or any library-level
  linking (a vendored Kotlin/Java port, a Gradle dependency), would make the
  combined application a derivative work that must be distributed under GPL-3.0
  with complete corresponding source and no additional restrictions.
- **AniStream has no LICENSE file at the repository root**, i.e. all rights
  reserved by default. That is incompatible with shipping GPL-3.0 code. Adopting
  it would require the whole app to be relicensed GPL-3.0 — a product decision,
  not an experiment.
- Merely calling a remote HTTP API is not distribution of GPL code, but it would
  still depend on someone running that (archived, non-production) GPL server, and
  on its unauthorized upstreams.
- The stream extractor in this repo derives from Consumet code; its presence does
  not change the authorization analysis above.

No code was copied or adapted. The evaluation only read the repository (public,
shallow clone kept outside version control in `artifacts/amvstrm-api`, untracked).

## 10. Is this experiment worth continuing?

**No.**

1. The public API is gone: every route 301s to an unrelated gambling domain, the
   docs host does not resolve, both repositories are archived, and the README
   announces the sunset.
2. There is no authorized video source: the only playback path is GogoAnime
   scraping with token decryption.
3. Episode data is scraped from the same unauthorized site.
4. Metadata is AniList data that AniStream already obtains through its maintained
   Tenrai/Jikan deployment; a second source would add a failure mode, not value.
5. GPL-3.0 would force relicensing the app, for a dependency that returns nothing.

Recommended path instead: nothing to integrate. If a second metadata source is
ever wanted, use AniList's GraphQL API or a self-hosted Jikan instance directly;
for playback, keep the authorized `PlaybackProvider` registry and Jellyfin.

## 11. What this experiment added

Documentation only — this file. No API client, no DTOs, no tests, no DI wiring,
no navigation, no changes to Jikan/Tenrai metadata, the playback registry, the
Jellyfin provider or any existing screen. Because no runtime code changed, the
GitHub Actions run below is a build-health check of the branch, not a test of new
functionality.
