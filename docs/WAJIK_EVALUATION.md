# wajik-anime-api — integration evaluation

Evaluation of [wajik45/wajik-anime-api](https://github.com/wajik45/wajik-anime-api)
as a possible source for AniStream's discovery, metadata, episode catalogue or
playback. Branch: `experiment/wajik-api-evaluation`, based on
`feat/real-episode-playback`. Nothing is merged, no provider is registered, and
Tenrai metadata and Jellyfin playback are untouched.

## Verdict

**Do not integrate.** The project is MIT-licensed and does build and run, but it
is a scraper front-end for three unlicensed Indonesian streaming sites. Its only
video interface returns scraped mirror/iframe URLs and download links from those
sites, so it can never feed `PlaybackProvider`. Its metadata is also not
joinable to AniStream's catalogue (no MAL/AniList id anywhere in the responses),
and from a hosted network most of its catalogue endpoints return 403. The one
endpoint family that worked end to end adds nothing AniStream does not already
have from Jikan/Tenrai.

## 1. Repository audit

| Item | Finding |
| --- | --- |
| README | Indonesian. Describes itself as "REST API streaming dan download Anime subtitle Indonesia dari berbagai sumber" and states plainly: "API ini unofficial jadi ga ada kaitan dengan sumber yang tersedia" (this API is unofficial and unaffiliated with the sources). Sources listed: otakudesu, kuramanime, oploverz. Warns that source domains change often and are hardcoded in `src/configs/*.config.ts`. |
| LICENSE | MIT, "Copyright (c) 2024 wajik45". No per-file headers, no NOTICE, no additional terms. |
| Repo state | Active, not archived: last push 2026-07-21, 105 stars, 107 forks, 9 open issues, default branch `main`, homepage `https://wajik-anime-api.vercel.app`. |
| package.json | ESM, `main: dist/index.js`, Node `20 || >=22`. Runtime deps: `express` 4, `cors`, `lru-cache` 11, `node-html-parser` 7, `sanitize-html`, `valibot`. Dev: `typescript` 5.9 (strict + `noUncheckedIndexedAccess`, `exactOptionalPropertyTypes`), `tsx`, `tsc-alias`, `rimraf`. Scripts: `dev`, `build`, `start`. |
| Source folders | `configs/` (one base URL per source), `routes/`, `controllers/`, `scrapers/` (fetch + parse HTML), `parsers/` (+ `parsers/extra`, `parsers/main`), `interfaces/` (response types), `schemas/` (valibot query validation), `helpers/`, `middlewares/`. |
| Mounted sources | `express` mounts `/otakudesu`, `/kuramanime`, `/oploverz`, `/samehadaku`. `/samehadaku` is a stub: one route returning `{"message":"Status: OFF"}`, an empty parser `{}` and an empty interface file. It is mounted but not in the README's source list. |
| Routes | otakudesu 14 (home, schedule, anime list, genres, ongoing, completed, search, genre filter, batch, anime detail, episode detail, `GET|POST /server/:id`); kuramanime 8 (home, anime, schedule, properties, property filter, anime detail, batch, episode detail); oploverz 7 (home, schedule, anime directory, anime detail, episode detail, search). All GET except the one otakudesu POST. |
| Data model | Per-source TypeScript interfaces only. No shared/domain model, no versioning, no OpenAPI/JSON-schema document. Every route answers `{statusCode, statusMessage, message, data, pagination}`; the shape of `data` is different for each source. |
| Episode model | otakudesu: `animeId`, `episodeId`, `title` (reduced to the episode number), plus a detail payload with `server.qualityList[]` and `download.qualityList[]`. oploverz: `{episode, title, date, href}`. kuramanime: numeric `animeId` + slug + episode id. |
| Video-provider interface | There is no provider abstraction. Video is a per-source scrape: otakudesu `/server/:serverId` decodes a base64 `data-content` blob, POSTs it to `wp-admin/admin-ajax.php` and regex-extracts the `<iframe src>` (`generateSrcFromIframeTag`); kuramanime reads `#player source[src]` directly; oploverz reads `#embed_holder iframe src`. |
| Error handling | `errorinCuy()` throws a plain object with an HTTP status; one Express error middleware maps 4xx through (empty message) and everything else to a generic Indonesian 500. valibot failures become 400 with the validation message. No request logging, no error log file (the file logger is commented out), no upstream timeout, no retry, no circuit breaker. Upstream 403 for one page is passed straight through as a 403 from the API. |
| Caching | Process-local `lru-cache`, max 100 entries, per-route TTL 10 minutes (default 12 h unused), keyed on the full URL; only `statusCode < 399` is stored. `Cache-Control: public, max-age=60` on every response. Measured: 505 ms cold, 0.8 ms warm for the same query. |
| Deployment | `npm run build` (`tsc` + `tsc-alias`), `node dist/index.js`, port **hardcoded** 3001 in `app.config.ts` (no `PORT` env). `Dockerfile` (node:20-alpine, multi-stage), `docker-compose.yaml`, `vercel.json` (`@vercel/node`, all routes to `dist/index.js`). Compiled `dist/` is committed to the repo. No tests, no test runner dependency, no CI workflow, no linter config beyond `.prettierrc`. |

## 2. API functionality — what was actually tested

Run locally: `npm ci` (166 packages), `npm run build` (exit 0), `node dist/index.js`
on Node 24, server listening on 3001. Every request below was made against that
local instance; no retries, no stream endpoints.

### Endpoints tested

| Endpoint | Result | Note |
| --- | --- | --- |
| `GET /` | **200** | route index |
| `GET /otakudesu/` | **200** | route index |
| `GET /otakudesu/home` | **403** | upstream cloudflare block |
| `GET /otakudesu/ongoing` | **403** | upstream cloudflare block |
| `GET /otakudesu/completed` | **403** | upstream cloudflare block |
| `GET /otakudesu/anime` | **403** | upstream cloudflare block |
| `GET /otakudesu/search?q=naruto` | **200** | 10 results, works |
| `GET /otakudesu/search?q=` | **400** | valibot: `Invalid length: Expected >=1 but received 0` |
| `GET /otakudesu/anime/borot-sub-indo` | **403** | detail page blocked, so no episode list |
| `GET /kuramanime/` | **200** | route index |
| `GET /kuramanime/home` | **403** | domain redirects, target blocks |
| `GET /kuramanime/anime?page=1` | **403** | same |
| `GET /kuramanime/schedule` | **403** | same |
| `GET /oploverz/` | **200** | route index |
| `GET /oploverz/home` | **200** | popular + latest cards |
| `GET /oploverz/schedule` | **200** | per-day schedule |
| `GET /oploverz/anime` | **200** | full A–Z directory |
| `GET /oploverz/search?q=naruto` | **200** | 4 results |
| `GET /oploverz/search?q=jujutsu` | **200** | 3 results |
| `GET /oploverz/search?q=one+piece` | **200** | 4 results |
| `GET /oploverz/search?q=zzzznotanime` | **404** | clean empty result |
| `GET /oploverz/anime/jujutsu-kaisen-s2` | **200** | full detail + 23 episodes |
| `GET /oploverz/anime/does-not-exist` | **404** | clean |
| `GET /samehadaku/` | **200** | `{"message":"Status: OFF"}` only |

Deliberately **not called**: `/otakudesu/episode/:id`, `/otakudesu/server/:id`,
`/kuramanime/episode/...`, `/oploverz/episode/:id`. Those return third-party
stream URLs and download links; the brief excludes resolving them. Their
behaviour is described from source code only.

### Upstream reachability (same UA the API sends, `redirect: manual`)

| Upstream URL | Result |
| --- | --- |
| `https://otakudesu.blog/?s=naruto&post_type=anime` | 200, 12.7 KB |
| `https://otakudesu.blog/anime/borot-sub-indo/` | 403, 4.5 KB challenge page |
| `https://otakudesu.blog/anime-list/` | 403 |
| `https://otakudesu.blog/ongoing-anime/` | 403 |
| `https://kuramanime.ing/anime?page=1` | 302 → `https://v20.kuramanime.ing/anime?page=1` |
| `https://v20.kuramanime.ing/anime?page=1` | 403 |
| `https://oploverz.am/anime/jujutsu-kaisen-s2/` | 200, 71.8 KB |
| `https://v1.samehadaku.how/` | 403 |

The 403s are not specific to this machine. Open issues on the repo match them:
#22 "Otakudesu home forbidden" (2026-10-11), #5 "Anime Detail Forbidden",
#7 "Anime detail and anime episode erorr", #6/#9 "samehadaku error 403". Only
otakudesu's search page and the whole of oploverz are reliably reachable.

### Response shapes (sensitive values removed)

`GET /oploverz/anime/jujutsu-kaisen-s2` (200) — trimmed:

```json
{
  "statusCode": 200, "statusMessage": "OK", "message": "",
  "data": { "details": {
    "title": "Jujutsu Kaisen S2",
    "poster": "https://i1.wp.com/oploverz.am/wp-content/uploads/2023/06/1.jpg",
    "status": "Completed", "studio": "MAPPA", "duration": "24 min. per ep.",
    "season": "Summer 2023", "type": "TV", "rating": "8.67",
    "releasedOn": "June 21, 2023", "updatedOn": "December 30, 2023",
    "synopsis": ["…"],
    "genres": ["Action", "Fantasy", "School", "Shounen"],
    "episodeList": [
      { "episode": "23", "title": "Jujutsu Kaisen S2 Episode 23 Subtitle Indonesia – TAMAT",
        "date": "December 30, 2023",
        "href": "https://oploverz.am/jujutsu-kaisen-s2-episode-23-subtitle-indonesia-tamat/" }
    ]
  } }
}
```

`GET /otakudesu/search?q=naruto` (200) — trimmed:

```json
{ "data": { "animeList": [
  { "title": "Boruto: Naruto Next Generations Subtitle Indonesia",
    "animeId": "borot-sub-indo",
    "poster": "https://otakudesu.blog/wp-content/uploads/2020/05/Boruto-Sub-Indo.jpg",
    "score": "Rating : 6.15", "status": "Status : Drop",
    "otakudesuUrl": "https://otakudesu.blog/anime/borot-sub-indo/" }
] } }
```

Playback payload (from source, **not** requested): otakudesu episode detail returns
`defaultStreamingUrl` (the iframe URL), `server.qualityList[].serverList[].serverId`
(opaque base64 blobs) and `download.qualityList[].urlList[]`; `/server/:id` returns
`{ "url": "<resolved mirror URL>" }`. kuramanime episode detail returns
`server.qualityList[]` filled from `#player source[src]` — direct video file URLs.
oploverz episode detail returns `streamingUrl` (iframe) and per-quality download
links.

## 3. What works

- Build and local run: yes. Node 24, `npm ci` + `npm run build` + `node dist/index.js`, no native deps.
- Documented endpoints that respond correctly: oploverz home, schedule, A–Z directory, search, anime detail with a complete episode list; otakudesu search; route indexes; samehadaku stub (by design).
- Search and catalogue responses: oploverz only. otakudesu search works but nothing downstream of it does.
- Anime details and episode listings: oploverz yes (23 episodes, numbers, titles, dates, episode page URLs). otakudesu and kuramanime details return 403.
- Error handling: correct status codes (400 validation, 404 not found, 403 passthrough) but empty `message` for 4xx and no upstream timeout.
- Caching: works as designed (10 min per route, LRU 100), measured 505 ms → 0.8 ms.
- Public reference deployment (`https://wajik-anime-api.vercel.app`): `/` 200 and `/oploverz/search?q=naruto` 200, matching the local behaviour.

## 4. What does not work

- 2 of 4 sources are unusable from a hosted network: otakudesu detail/list pages (403, long-standing open issues), kuramanime (stale base URL `kuramanime.ing` that 302s while `getHTML` uses `redirect: "manual"`; the redirect target `v20.kuramanime.ing` returns 403; the scraper also fetches a per-site anti-bot token file `/assets/Ks6sqSgloPTlHMl.txt`).
- samehadaku: deliberately disabled (`Status: OFF`, empty parser).
- No shared identifier: not one field in any interface is a MAL id, AniList id, TMDB id or IMDb id. Every id is a site slug (`1piece-sub-indo`, `jujutsu-kaisen-s2`) or a kuramanime numeric id.
- Titles are release titles, not catalogue titles: `"One Piece Subtitle Indonesia"`, `"Jujutsu Kaisen S2"`, `"Boruto: Naruto Next Generations Subtitle Indonesia"`, `"One Piece Live Action S2"`. Matching these to MAL entries needs fuzzy title normalisation.
- No pagination on oploverz search or detail; oploverz search returns only a handful of loosely related hits (searching "one piece" did not return the series itself).
- No tests, no CI, no OpenAPI/contract document, no rate limiting, no auth, no source-level caching or backoff, no upstream timeout.
- Deployment friction: port hardcoded to 3001, compiled `dist/` committed, no env-based configuration at all (base URLs are source edits).

## 5. Licence and attribution

- Code: **MIT**, © 2024 wajik45. Compatible with AniStream (which currently ships no LICENSE file). Copying or adapting any code requires keeping the copyright and permission notice; there is no copyleft obligation. Not a blocker.
- Data: MIT covers the scraper code only, **not** the content it returns. Posters are hotlinked from the source sites' WordPress uploads (`i0.wp.com/oploverz.am/...`, `otakudesu.blog/wp-content/...`), and synopses, titles and episode art belong to those sites. Consuming the hosted API does not transfer any rights to that content, and it would make AniStream display artwork served by unlicensed streaming sites.
- Sources: otakudesu, kuramanime and oploverz are unlicensed Indonesian streaming/download aggregators. The project itself says it is unaffiliated with them; they do not offer a public API and their terms do not permit automated extraction. The documented purpose is "streaming dan download", i.e. the value on offer is pirated video and download links.
- Attribution: if any code were reused, MIT notice in the repo (e.g. a `THIRD_PARTY_NOTICES.md`). Not required for merely calling a hosted endpoint, but the data-provenance problem above remains.

## 6. AniStream compatibility

AniStream's catalogue is Jikan/Tenrai with MAL ids: `AnimeSummary.slug` and
`AnimeDetail.slug` are `mal_id.toString()`, and `Episode.slug` is
`EpisodeSlug.encode(malId, number)`. wajik supplies none of that.

| AniStream model | wajik equivalent | Mapping |
| --- | --- | --- |
| `AnimeSummary` (slug, title, coverUrl, bannerUrl, episodeLabel, totalEpisodes, rating, day, date, status, studio, synopsis, genres) | oploverz `ISearchCard` / `ILatestCard` | Partial. `slug` has no MAL id (must be invented or fuzzy-matched), title needs "Subtitle Indonesia"/"S2" normalisation, `rating` is a bare `"8.67"`, `coverUrl` is a hotlinked piracy-site poster, `bannerUrl`/`day`/`date` often absent. |
| `AnimeDetail` (japaneseTitle, bannerUrl, trailerUrl, officialLinks, score, producers, type, status, totalEpisodes, duration, releaseDate, studio, synopsis, genres, episodes, hasBatch) | oploverz `IAnimeDetails` | Partial: title, poster, status, studio, duration, season, type, rating→score, releasedOn→releaseDate, synopsis (string[]→String), genres (names only). Missing: japaneseTitle, bannerUrl, trailerUrl, **officialLinks**, producers, totalEpisodes (episodeList length only), hasBatch. |
| `Episode` (slug, title, number, date, url, displayTitle, thumbnailUrl) | oploverz `IEpisodeItem` `{episode, title, date, href}` | Good for number/title/date. `url` would be the oploverz episode page (a piracy page, not a video); `thumbnailUrl` absent; `slug` must be derived. |
| `PlaybackProvider` | `GET|POST /server/:serverId` returning `{url}` | **Incompatible by policy.** The only thing it produces is a scraped mirror stream URL for an unlicensed site, which `PlaybackProvider` must never return. |
| `PlaybackSourceCatalog` | episode detail `server.qualityList[]` | Same problem: the "sources" are scraped direct-file/iframe URLs from the source site, not authorized sources. |
| `PlaybackProviderRegistry` | none | No provider abstraction exists; nothing to register. |
| Jellyfin provider | n/a | Untouched and unaffected; wajik has no self-hosted/library concept. |

Smallest possible integration boundary, if it were ever pursued: a
`WajikAnimeRemoteDataSource`-style **metadata-only** adapter (oploverz only),
used as an optional supplementary episode-calendar lookup behind fuzzy title
matching, with `officialLinks` empty and no playback wiring. It would not touch
`PlaybackProvider`, `PlaybackProviderRegistry`, the player, `JellyfinPlaybackProvider`
or the Jikan/Tenrai path, and it would have to be off by default because of link
rot and 403s. Estimated ~400 lines + tests for something that duplicates data
AniStream already has.

## 7. Prototype decision (Phase 4)

No experimental client was added. The conditional in the brief is "if useful and
legally compatible":

- Legally compatible: the MIT code is. The **service** is not a source AniStream can
  present: it is a scraper over unlicensed streaming sites, its images are theirs,
  and its only playback interface exists to extract their video.
- Useful: no. Metadata is already provided by Tenrai/Jikan with MAL ids, Japanese
  titles, banners, trailers and `officialLinks`. wajik's catalogue has no join key,
  is partly 403, and its unique fields are Indonesian release titles and episode
  page links — both only matter if AniStream were going to play those releases,
  which it must not.

Adding a client would therefore be dead code that the app could never wire to
playback, and it would contradict the rule already written in
[docs/PLAYBACK.md](PLAYBACK.md): a public website is not permission to use its
video streams.

## 8. Recommendation

**Not worthwhile for this project.** wajik-anime-api is a competent, MIT-licensed
scraper aggregator, but:

1. Its only video path is unauthorized (scraped iframes, mirrors, direct file
   URLs, base64 admin-ajax tokens, a per-site anti-bot secret file) and cannot be
   used by `PlaybackProvider`.
2. Its metadata cannot be joined to AniStream's MAL-keyed catalogue and adds
   nothing over Tenrai/Jikan.
3. Two of its three live sources fail with 403 from a hosted network, with open
   upstream issues confirming this is not a local network artifact.
4. AniStream would inherit hotlinked artwork and release titles from piracy sites,
   plus per-source link rot that the maintainer handles by editing config files.

What would change the verdict: a documented, authorized source of Indonesian
episode availability carrying MAL/AniList ids and official streaming deep links
(Crunchyroll/Bstation/etc.), or a self-hosted, license-clean instance in front of
a source AniStream is allowed to use. Neither exists here.

## 9. Files changed

Only this document. No Kotlin, Gradle, manifest, DI, player, provider or test file
was modified on this branch — `PlaybackProvider`, `PlaybackProviderRegistry`,
`JellyfinPlaybackProvider`, the Jikan/Tenrai client and the UI are untouched.
