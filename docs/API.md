# Metadata API reference

AniStream reads catalogue metadata from **Jikan**, the open MyAnimeList API. This
document records what was verified, what the app depends on, and what the API
does not provide.

## Why the base URL is configurable

| Host | Status |
| --- | --- |
| `https://api.jikan.moe/v4` | **Discontinued.** Announced 14 Jun 2026, brownout 1 Sep 2026, shut down 1 Oct 2026 (`jikan-me/jikan-rest#613`). During verification on 29 Nov 2026 the host did not accept a TCP connection. |
| `https://api.tenrai.org/v1` | **Used by default.** Maintained Jikan v4-compatible deployment. Free, no auth, no API key for the public tier. Live-verified 29 Nov 2026. |
| Self-hosted Jikan REST | Works with the same client: change `JikanAnimeRemoteDataSource.DEFAULT_BASE_URL` (or pass a different base URL to `AppContainer`). |

`jikan-me/jikan` v5.0.0 is a PHP **library**, not a hosted API. Anyone who wants
the official implementation must run Jikan REST (Docker) themselves.

## Endpoints used

All paths are relative to `https://api.tenrai.org/v1/`. Every one below returned
HTTP 200 with real data during verification.

| Use | Request |
| --- | --- |
| Airing now (Home, Explore, featured) | `GET seasons/now?page={n}&limit=25&sfw=true` |
| Popular (Explore) | `GET top/anime?page={n}&limit=25&sfw=true` |
| Upcoming (Explore) | `GET seasons/upcoming?page={n}&limit=25&sfw=true` |
| Completed, best rated | `GET anime?status=complete&order_by=score&sort=desc&page={n}&limit=25&sfw=true` |
| Genre browse | `GET anime?genres={malId}&order_by=popularity&sort=asc&page={n}&limit=25` |
| Search | `GET anime?q={query}&order_by=members&sort=desc&page=1&limit=24` |
| Genre list | `GET genres/anime` |
| Weekly schedule | `GET schedules?page={n}&limit=25&sfw=true` |
| Detail | `GET anime/{malId}/full` |
| Episodes | `GET anime/{malId}/episodes?page={n}` (100 per page) |

Observed scale during verification: completed ≈ 29,893 titles, popular
(`top/anime`) ≈ 30,822, genres 78, currently airing 119 (5 schedule pages).

### Pagination

- List endpoints return `pagination.has_next_page`, `current_page` and
  `pagination.items.total`. The app maps these to `PagedAnime.hasNext`.
- Lists are paged at 25 entries (`limit`), search at 24.
- Episodes are read up to 5 pages (500 episodes). Beyond that the details screen
  says it is showing the first 500.
- The schedule is merged over at most 8 pages and grouped by `broadcast.day`.

### Response shape

```json
{
  "pagination": { "last_visible_page": 1, "has_next_page": false, "current_page": 1 },
  "data": {
    "mal_id": 1,
    "title": "Cowboy Bebop",
    "title_english": "Cowboy Bebop",
    "type": "TV",
    "episodes": 26,
    "status": "Finished Airing",
    "score": 8.75,
    "aired": { "from": "1998-04-03T00:00:00+00:00", "string": "Apr 3, 1998 to Apr 24, 1999" },
    "broadcast": { "day": "Saturdays", "time": "18:00" },
    "images": { "jpg": { "large_image_url": "https://cdn.myanimelist.net/images/anime/4/19644l.jpg" } },
    "streaming": [{ "name": "Crunchyroll", "url": "https://www.crunchyroll.com/..." }]
  }
}
```

### Episode shape

`GET anime/1/episodes` returns 26 episodes for Cowboy Bebop:

```json
{
  "mal_id": 1,
  "title": "Asteroid Blues",
  "aired": "1998-10-24T00:00:00+00:00",
  "filler": false,
  "recap": false,
  "url": "https://myanimelist.net/anime/1/Cowboy_Bebop/episode/1",
  "images": { "jpg": { "image_url": "https://cdn.myanimelist.net/images/anime/..." } }
}
```

There is **no episode-number field** in the schema. This deployment sets
`mal_id` to the episode number (confirmed 1…26 with matching `/episode/N` URLs);
the client falls back to the entry's position in the chronological list when it
does not. Episode identity in the app is `{malId}-ep-{number}`.

Note that `aired` values are not always in broadcast order (the provider mirrors
MyAnimeList's data, where some dates are inconsistent), which is why the app
orders by episode number instead of date.

## Artwork

Real URLs verified with `curl` on 29 Nov 2026:

| URL | Result |
| --- | --- |
| `https://cdn.myanimelist.net/images/anime/4/19644l.jpg` | `200`, `image/jpeg`, 35,865 bytes |
| `https://cdn.myanimelist.net/images/anime/1015/138006.webp` | `200`, `image/webp` |

Image preference order: `jpg.large_image_url` → `webp.large_image_url` →
`jpg.image_url` → `webp.image_url`.

There is no banner field. The details header uses
`trailer.images.maximum_image_url` (a 16:9 trailer frame) and falls back to the
poster. This is labelled as artwork, not a banner.

## Rate limits and caching

- Public tier: **4 requests/second** and **120 requests/minute per IP**.
- The client spaces requests by 280 ms and retries a `429` once, honoring
  `Retry-After` (clamped to 0.5–5 s).
- `403` means an anti-abuse block for roughly 24 hours on that IP.
- Higher limits are available with an `X-Server-Key` header. **Do not ship that
  key in a mobile app**; it is a server credential.
- TTL cache: lists and search 5 min, detail and schedule 30 min, genres 24 h.
  Max 256 entries, in-memory per process, plus a 25 MB OkHttp disk cache for
  conditional revalidation.

## What this API does not provide

- **No video URLs, no embed players, no DRM, no subtitles.** `streaming` entries
  are JustWatch redirect links to providers' own pages.
- No episode numbering, per-episode duration or per-episode scores that can be
  trusted across titles.
- No user accounts, watch progress or recommendations.

Because of that, AniStream treats Jikan as metadata only. Playback goes through
`PlaybackProvider`. The bundled provider is Jellyfin (a documented API for the
user's own library, configured in Settings); with no library configured, or no
matching file, the player reports that honestly and offers the official provider
links instead of a fake stream. See [PLAYBACK.md](PLAYBACK.md).
