# Playback providers

AniStream separates catalogue metadata (Jikan) from video playback. A playback
provider is the only thing that may turn an episode into a stream, and it may
only return sources it is allowed to use.

## Why episodes did not play before

`AppContainer` built `PlaybackProviderRegistry(emptyList())`. Jikan returns
metadata and a JustWatch redirect link; it has no video field. With no provider
registered, every episode resolved to `PlaybackKind.UNAVAILABLE`, so the player
showed its honest "no playable source" screen and the official provider links.
Nothing was broken in Media3 — there was simply no authorized source to hand it.

## Candidates reviewed (November 2026)

| Candidate | Documented API | Third-party playback allowed | Auth | Direct video | Embedding | Verdict |
| --- | --- | --- | --- | --- | --- | --- |
| **Jellyfin** | Yes — official OpenAPI (`api.jellyfin.org`), official SDKs | Yes — designed for third-party clients; user owns the server | API key created by the user | Yes — `/Videos/{id}/stream` (direct) and `/Videos/{id}/master.m3u8` (HLS) | N/A, native | **Integrated** |
| Crunchyroll | No public API; community clients reverse-engineer it | No — Terms forbid automated access, scraping, deep-linking and circumvention | Account, DRM | DRM-protected DASH; no public playback contract | No public embed contract; player pages block framing | Rejected |
| Consumet | Self-hosted scraper ("scrapes data from various websites"); public API discontinued | No — explicitly unaffiliated with the sites it scrapes | None | Extracted from third-party pages | n/a | Rejected |
| Netflix / HIDIVE / Tubi / Pluto TV / RetroCrush | None public | No | Account / region | DRM | Not offered | Not integrable |
| YouTube (official anime channels) | Yes — Data API + IFrame Player API | Embedding is allowed per video; downloading is not | API key | IFrame embed only | Yes, on the web | Not implemented: no reliable metadata link from a MAL id to a licensed full episode, and trailers are not episodes |
| MyAnimeList / AniList / Jikan / Kitsu | Yes | n/a | None | No video fields | n/a | Metadata only |
| Internet Archive | Yes | Item-dependent | None | Progressive files | Yes | Not implemented: per-item rights vary, so it cannot be presented as an authorized anime catalogue |
| Tatakai / TatakaiServer | Yes — documented `/api/server/v1` extension API and media proxy | No — its extensions scrape unlicensed hosts; its only clean catalogue (Aniyomi: Jellyfin, Google Drive) hosts user-owned media | Viewer token or public server | Via the extension's host, through the server proxy | n/a | Rejected for *One Piece*; see [TATAAKI.md](TATAAKI.md) |

The rule applied throughout: a public website is not permission to use its video
streams. Only Jellyfin satisfies both "documented API" and "playback explicitly
permitted".

Tatakai's playback plumbing (extension runtime, `/resolve`, header-replaying
media proxy with HLS rewriting) was reviewed in detail; it is well built, but it
has no source that may legally serve a licensed anime episode. The investigation,
the HTTP contract and the exact missing requirement are in
[TATAAKI.md](TATAAKI.md).

## Jellyfin provider

Files: `app/src/main/java/com/anistream/app/player/provider/jellyfin/`

- `JellyfinConfig` — server URL normalization (`host:8096`, `http(s)://…`,
  optional path prefix) and the `Authorization: MediaBrowser Token="…"` header.
  The key is created by the user in Jellyfin's dashboard and stored only in the
  app's DataStore.
- `HttpJellyfinApi` — read-only calls against documented endpoints:
  - `GET /Items?searchTerm=…&includeItemTypes=Series,Movie&recursive=true`
  - `GET /Shows/{id}/Episodes?fields=MediaSources`
  - `GET /Items/{id}?fields=MediaSources`
  - `401/403` → `JellyfinAuthException`; other non-2xx → `JellyfinHttpException`.
- `JellyfinMatching` — normalized title scoring (exact → containment → token
  overlap, minimum 0.6) and episode selection by `IndexNumber`, preferring the
  earliest season when numbers repeat. No match is reported, never guessed.
- `JellyfinPlaybackProvider` — resolves the series, the episode file and returns:
  - direct play when the container is `mp4/m4v/mkv/webm/mov/ts` and the server
    allows it: `GET /Videos/{id}/stream?static=true&MediaSourceId=…`
  - otherwise HLS: `GET /Videos/{id}/master.m3u8?MediaSourceId=…&VideoCodec=h264&…`
  - both with the Jellyfin auth header and AniStream's user agent; the player
    applies headers to playlists and segments through Media3's data source.

Nothing is written to the Jellyfin server: no playback reports, no scrobbling,
no library changes.

### Limitations

- Only files the user's server already holds can play; AniStream does not
  acquire content.
- Season handling is index-based. A library with absolute numbering across
  seasons (for example a single-season One Piece rip) matches by
  `IndexNumber`; a library that restarts numbering per season prefers season 1.
- A Jellyfin API key grants broad read access; users should create a dedicated
  key and remove it from **Settings → Playback provider** when done.
- HLS transcoding depends on the server's encoder; if it is disabled the player
  reports the HTTP/decoder error instead of retrying endlessly.
