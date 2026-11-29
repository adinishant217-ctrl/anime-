# Data API reference

AniStream has one external anime integration, **Anivexa**, plus the AniList
catalogue Anivexa is built on. See [ANIVEXA_MIGRATION.md](ANIVEXA_MIGRATION.md)
for why both are used and what Anivexa does not provide.

| Layer | Host | Used for |
| --- | --- | --- |
| Catalogue | `https://graphql.anilist.co/` (public GraphQL) | search, browse, artwork, descriptions, genres, schedule, title metadata |
| Episodes | your Anivexa deployment, e.g. `http://10.0.2.2:4000/` | per-title episode lists with sub/dub flags |

Anivexa is self-hosted (`npm start`, port 4000 by default) and publishes no public
instance, so its address is a setting (`Settings → Anivexa server`). AniList needs
no key.

---

## AniList (catalogue)

All calls are `POST /` with `{ "query": …, "variables": … }`. Documents live in
`app/src/main/java/com/anistream/app/data/remote/anilist/AnilistQueries.kt`.

| Use | Document | Variables |
| --- | --- | --- |
| Search | `Browse` | `search`, `sort: [SEARCH_MATCH]`, pagination |
| Airing now | `Browse` | `status: RELEASING`, `sort: [POPULARITY_DESC]` |
| Popular | `Browse` | `sort: [POPULARITY_DESC]` |
| Upcoming | `Browse` | `status: NOT_YET_RELEASED` |
| Completed, best rated | `Browse` | `status: FINISHED`, `sort: [SCORE_DESC]` |
| Genre browse | `Browse` | `genres: [<AniList genre name>]` |
| Genre list | `Genres` | `GenreCollection` |
| Weekly schedule | `Airing` | `airingAt_greater`, `airingAt_lesser`, `sort: TIME` |
| Detail | `Media` | `id` (AniList id) |

Paging is 25 entries (search 24); `Page.pageInfo.hasNextPage` drives "load more".
The schedule is one page of 50 airing entries for the coming seven days, grouped
into weekdays in the device time zone.

Media fields read: `id`, `idMal`, `title{romaji,english,native}`, `description`,
`status`, `format`, `episodes`, `duration`, `seasonYear`, `averageScore`,
`startDate`, `coverImage{extraLarge,large}`, `bannerImage`, `trailer{id,site}`,
`genres`, `studios(isMain:true)`, `externalLinks{site,url,type}`.

Mapping rules:

- Title = English when present, else romaji, else native.
- `slug` is the AniList id as a string.
- "Where to watch" shows only `externalLinks` with `type: STREAMING`; nothing is
  extracted from them.
- `duration` → `"24 min"`, `averageScore` (0–100) → `"8.40"`.
- Status/format enums are humanized (`NOT_YET_RELEASED` → "Not yet released").
- Descriptions lose HTML tags and the trailing `(Source: …)` credit.
- AniList has no producer or banner field for every title; `bannerImage` falls
  back to the trailer thumbnail, then the poster.

Rate limits: AniList allows ~90 requests/minute per IP. The app caches lists and
search for 5 minutes, detail and schedule for 30 minutes, genres for 24 hours,
plus a 25 MB OkHttp disk cache. A `429` surfaces as a readable retry message.

---

## Anivexa (episodes)

Routes implemented upstream (`index.js`); AniStream calls only the second one.

```
GET /map/:anilistId
GET /episodes/:provider[/:provider...]/:anilistId?map=false
GET /watch/:provider/:anilistId/sub|dub/:provider-:episode   ← never called
GET /stream/reanime/:anilistId/sub|dub/:episode              ← never called
```

The client requests the filtered form with a provider allowlist:
`/episodes/pahenime/animeheaven/16498?map=false`. `map=false` skips Anivexa's
own id-mapping work because AniStream already keys everything by AniList id.

Response: one key per provider, plus `page`, `type` (and `mappings` when enabled).

```json
{
  "page": 1,
  "type": "filtered",
  "pahenime": {
    "meta": { "id": "…", "title": "Attack on Titan", "malId": 16498, "source": "pahenime" },
    "episodes": {
      "sub": [{ "id": "watch/pahenime/16498/sub/pahenime-1", "number": 1,
                "title": "…", "duration": 1560, "image": "https://…" }],
      "dub": [],
      "raw": []
    }
  },
  "anihq": { "error": "AniHQ HTTP 403: https://anihq.cc/" }
}
```

- Errors arrive **inside HTTP 200**, per provider. A provider key with `error`
  means "no episodes from that provider", not a broken API.
- `number` is a float upstream. AniStream floors it and drops collisions.
- `id` always contains `/<anilistId>/`; a payload naming another id is discarded.
- Only the first provider with episodes is published, so numbering is never mixed.

No `/watch` or `/stream` call is made. Those routes return stream URLs that
Anivexa extracts from third-party sites — including AES-wrapped manifests and
XOR-obfuscated segments — which this app does not use.
