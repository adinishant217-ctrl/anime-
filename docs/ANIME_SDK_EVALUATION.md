# Anime SDK (`hexxt-git/anime-sdk`) — feasibility report

**Verdict: not viable as an authorized playback source. No integration was implemented.**

The SDK can technically return playable anime video (one provider out of six still
does), but no provider in it has verifiable authorization to distribute the
content it streams, and several of its extractors work by decrypting or
re-signing third-party players. Under the project's rules that disqualifies it as
a playback backend, so phases 4 and 5 of the brief were not started and the
current Anivexa + AniList implementation is untouched.

| | |
| --- | --- |
| Evaluated revision | `72d734f` (`anime-sdk` v1.1.0, 2026-06-17) |
| Evaluated on | 2026-11-30, Node 24.22.1 |
| Method | source reading, `npm install`, `npm run build`, direct provider probes, `startServer` over HTTP, segment/subtitle verification |
| Branch with this report | `experiment/anime-sdk-evaluation` (documentation only) |

## 1. What the SDK actually is

- **A scraper, by its own description.** `package.json` says
  `"description": "Universal Media Scraper SDK"`; the README's provider table has
  a "What it scrapes" column and states "Every provider has a live E2E test that
  scrapes, picks an episode/chapter, resolves the stream/pages".
- **Runtime is Node.js.** 7,681 lines of TypeScript under `src/`, entry points
  `dist/index.js`/`.cjs`, a `node:http` server in `src/server/index.ts`, a
  `child_process`-based `curl` fallback transport, `ffmpeg` needed for the E2E
  suite. It cannot be embedded in Android; it can only be used as a separate
  backend reachable over HTTP.
- **Licence is declared but not shipped.** `package.json` and the README say MIT,
  but there is **no `LICENSE` file** in the repository. Reusing its code is
  therefore on weaker ground than the metadata suggests; this evaluation only
  relied on reading it.
- **Only dependency:** `linkedom` (DOM parsing). No exotic native needs.
- **Server HTTP API** (`startServer`): `/health`, `/search`, `/content`, `/stream`,
  `/tracks`, `/meta/*`, `/download/*`, `/proxy`, `/openapi.json`. Query params are
  `q` / `mediaId` / `unitId` / `language` / `provider`, and IDs are URNs of the
  form `animeparadise:<mediaId>:<unitId>`.

### Documented but not working as documented

- `tests/dom.test.ts` → *"auto-registers linkedom so BrowserDomParser works in
  Node without manual setup"* **fails** on Node 24 (`expected undefined to be
  'hello'`). The rest of that file passes (`1 failed | 1 passed`).
- `tests/download.test.ts` passes on its own (23/23); the earlier combined run
  failed only because `ffmpeg` is absent from this workspace.

So even the SDK's own claims need to be checked by running them, as the brief
required.

## 2. Providers: what each one is, and whether it is authorized

| Provider | Upstream site | Authorization status |
| --- | --- | --- |
| `animeparadise` | `animeparadise.moe` / `stream.animeparadise.moe` | Unlicensed streaming aggregator; signed per-episode token; no rights documentation |
| `allmanga` | `allmanga.to` | Unlicensed aggregator (AllAnime GraphQL, AES-CTR payload) |
| `gogoanime` | `anineko.to` | Unlicensed aggregator; embed scraping |
| `goyabu` | `goyabu.io` | Unlicensed pt-BR aggregator; recovers `googlevideo.com` URLs via Google's `batchexecute` |
| `anikoto` | `anikototv.to` + `anikotoapi.site`, `megaplay.buzz` | Unlicensed aggregator |
| `megaplay` | `megaplay.buzz` | Unlicensed aggregator |
| `mangadex` | `api.mangadex.org` | **Authorized** (official API) — but manga, not anime playback |
| `weebcentral`, `mangapill` | `weebcentral.com`, `mangapill.com` | Unlicensed manga scanlation sites |

Not one anime provider carries any statement, licence or agreement showing it may
distribute the titles it serves, and the SDK's own README confirms none of them
is a rights holder:

> anime-sdk does not host, store, or distribute any media content. It resolves
> publicly accessible URLs served by third-party sites.

The SDK additionally records that `animepahe`, `animefire` and `kickassanime`
were removed because Cloudflare/DDoS-Guard returned 403 — i.e. the upstreams
actively block the SDK.

## 3. Methods that are out of bounds for this project

These are not incidental; they are how the SDK gets a playable URL:

- `VidstreamingExtractor`: scrapes AES-CBC key/IV out of the embed page, decrypts
  `data-value`, re-encrypts the content id, calls `encrypt-ajax.php`, decrypts the
  response, then harvests `source`/`source_bk` URLs.
- `AllmangaProvider`: AES-CTR decryption of the `tobeparsed` GraphQL payload.
- `GoyabuProvider`: drives Google's `batchexecute` endpoint to recover a
  `googlevideo.com` URL from a Blogger player token.
- `Mp4UploadExtractor` / `GenericHlsExtractor`: regex-scrape direct video URLs out
  of third-party player pages; both hard-code a browser `Referer` and
  `User-Agent`.
- Server `/proxy`: rewrites every stream and subtitle URL through the SDK server
  so it can attach headers a browser cannot set (`?h=<base64 headers>`), and
  rewrites `#EXT-X-KEY`/chunk URIs in M3U8 manifests (`HlsUtils.rewriteManifest`).

That is exactly the "encrypted-manifest decryption", "anti-bot / header spoofing"
and "third-party stream extraction" the brief prohibits, so none of it may be
copied or reproduced in AniStream — even to make one provider work.

## 4. Live results (probes run from this workspace)

Each provider: search `"Frieren"` → first result → list units → resolve stream
for the first unit.

| Provider | Search | Episodes | Stream |
| --- | --- | --- | --- |
| `animeparadise` | 2 results | 10 units, `sub` | **HLS returned** (see below) |
| `allmanga` | 5 results | 6 units, `sub` | `AllManga returned no source URLs` |
| `anikoto` | 3 results | 28 units, `sub`+`dub` | `No video sources found in megaplay response` |
| `megaplay` | 6 results | 28 units, `sub`+`dub` | `No video sources found in megaplay response` |
| `gogoanime` | — | — | `search failed with status 522` (19.7 s) |
| `goyabu` | — | — | `search failed with status 403` |

SDK-local HTTP server (`startServer`, port 3030) behaves as documented:
`/health` → `{"ok":true,...}`, `/search?q=…&provider=animeparadise` → AniList
poster URLs, `/content?mediaId=…` → titled episode units, `/stream?unitId=…` →
`{"type":"video","streams":[…]}` with the URL rewritten to
`http://127.0.0.1:3030/proxy?url=…&h=…`. So an Android client *can* talk to it —
the blocker is not transport.

The one stream that resolved:

- Master playlist: HTTP 200, `application/x-mpegURL`, 1080p / 720p / 360p
  (`avc1` + `mp4a`), signed `?url=` tokens, host-relative variant paths.
- Variant playlist: VOD, no `#EXT-X-KEY`, no `SAMPLE-AES` (no DRM involved).
- Segments: three fetched and concatenated, 641,832 bytes, valid MPEG-TS
  (`0x47` sync, PID `0x0100`), served with a deliberately wrong
  `Content-Type: image/jpeg`; path is `/ts?url=…`, with no `.ts` extension.
- Subtitles: `WEBVTT`, 16,227 bytes, real English dialogue for the episode.

So the SDK's best case is technically playable HLS with working subtitles. It is
still an unlicensed stream whose delivery depends on signed per-episode tokens and
a mislabelled content type, and playing it would violate the brief's authorization
rule. No attempt was made to play it in Media3, because that is not an authorized
source.

## 5. Compatibility with AniStream

| Concern | Current app | Anime SDK |
| --- | --- | --- |
| AniList identity | Direct GraphQL, AniList ids are the app's keys | Indirect: AniList/MAL/Kitsu `meta/` layer plus URNs (`animeparadise:…`) — ids would need re-mapping on every call |
| Search / details / posters | Direct AniList, cached, offline-friendly repository | Via a Node hop, no benefit |
| Episode catalogue | Anivexa `/episodes`, one provider published per title to keep numbering consistent | Per-provider lists; numbering differs per provider; no season guard |
| Sub/dub | Audio track per episode, merged | `availableLanguages` per unit — cleaner model, but on unauthorized sources |
| Subtitles | Not implemented | VTT/format list — would be genuinely useful, on the same unauthorized sources |
| Stream shape | User-supplied direct HLS/MP4/DASH only | `{sourceUrl,isHLS,quality,headers,subtitles}` + `/proxy` rewriting |
| Deployment | None (on-device, AniList + optional self-hosted Anivexa) | Requires a Node 20+ server; cannot run in the APK; `ffmpeg` for E2E |
| Reliability | AniList is stable; Anivexa self-hosted | 1 of 6 anime providers resolved a stream; 3 removed upstream by 403s |

Replacing AniList with the SDK's `meta/` layer would add a Node service in front of
the same public GraphQL API the app already calls, and every ID would need
translation. Replacing Anivexa's episode list with the SDK's providers would make
episode numbering depend on unlicensed scrapers. Neither is worth doing, and the
playback half fails authorization outright.

## 6. Why no Phase 4/5 code was written

The brief makes playback authorization a precondition: *"Only enable providers
that are authorized to distribute the content"* and *"If a provider's
authorization cannot be established, leave that provider disabled."* Establishing
authorization for `animeparadise`, `allmanga`, `anikoto`, `megaplay`, `gogoanime`
or `goyabu` is not possible from any source I can inspect — they are streaming
aggregators, not licensees. So:

- no `AnimeSdkRepository` / `AnimeSdkService` / … layer was added,
- no provider was enabled,
- Anivexa, the AniList layer, the Room schema and the Media3 player are unchanged,
- `main` and `develop` are untouched, and this branch adds documentation only.

Adding a disabled skeleton would be dead code that also implies a capability the
app does not have; that is why the report is the deliverable for this phase.

## 7. Acceptance criteria

| # | Criterion | Status |
| --- | --- | --- |
| 1 | Anime search works | **No** with the SDK as a playback backend (its searches work, but only lead to unauthorized sources). AniStream's own AniList search is unchanged and works. |
| 2 | Details and posters work | Same as 1 — SDK returns AniList posters; no integration added. |
| 3 | Episode catalogue works | Technically yes for 4/6 providers, but not adopted (numbering + authorization). |
| 4 | Sub/dub selection | Modelled by the SDK (`availableLanguages`), not adopted for the same reason. |
| 5 | Authorized video sources | **No.** None of the six anime providers is verifiably authorized. |
| 6 | Actual playback in Media3 | **Not attempted for SDK sources** — would require playing an unlicensed stream. Media3 itself is proven: `Media3SamplePlaybackTest` (run `46315308860`) plays a licensed sample clip. |
| 7 | Subtitles | SDK returns real VTT from the same unlicensed host; not adopted. |
| 8 | History and resume | Unchanged (existing Room data + player resume untouched). |
| 9 | Existing functionality intact | Yes — documentation-only branch. |
| 10 | No unauthorized provider or circumvention added | Yes — nothing from the extractors, `/proxy` or decryption code was copied or reimplemented. |

## 8. What would change the verdict

1. A provider that can show written rights to the catalogue, or the user's own
   licensed/self-owned media. Playback then goes through the existing
   `AuthorizedMediaSourceProvider` (direct HLS/MP4/DASH), which already works and
   needs no SDK.
2. A licensed API with documented rights and plain, non-tokenized HLS/DASH URLs
   (no decryption, no spoofed headers). That could be integrated as a normal
   repository in a few hours, with HLS/DASH/MP4 + subtitle tracks wired into the
   existing Media3 player.
3. If only the SDK's *metadata* is wanted, its `meta/` layer is just public AniList
   / Jikan / Kitsu behind a Node process; calling those APIs directly, as the app
   already does, is simpler and has no extra failure point.

## 9. Reproducing this evaluation

```bash
git clone https://github.com/hexxt-git/anime-sdk /tmp/anime-sdk
cd /tmp/anime-sdk && npm install && npm run build
# probe every anime provider: search → units → resolveStream
node probe.mjs            # prints per-provider search/units/stream results
node srv.mjs &            # startServer on :3030 with animeparadise+allmanga+anikoto+megaplay
curl -s 'http://127.0.0.1:3030/search?q=Frieren&provider=animeparadise'
curl -s 'http://127.0.0.1:3030/content?provider=animeparadise&mediaId=animeparadise:6700659058be9f1ea1bbfe50'
curl -s 'http://127.0.0.1:3030/stream?provider=animeparadise&unitId=<unit>&language=sub'
npx vitest run tests/dom.test.ts tests/download.test.ts
```

The probe scripts lived in an untracked scratch directory and are not committed;
the commands above reproduce them.
