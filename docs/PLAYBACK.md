# Playback providers

AniStream separates catalogue and episode data (AniList + Anivexa) from video
playback. A playback provider is the only thing that may turn an episode into a
stream, and it may only return sources it is allowed to use.

## What is bundled

`PlaybackProviderRegistry(listOf(AuthorizedMediaSourceProvider(...)))`.

`AuthorizedMediaSourceProvider` (`player/provider/usermedia/`) looks up a direct
media URL the user saved for that exact episode and returns it as a native Media3
source. Nothing is scraped, decrypted, proxied or guessed.

- Accepted: `.m3u8`, `.mpd`, `.mp4`, `.m4v`, `.mkv`, `.webm`, `.mov` over
  http(s). The MIME type comes from the saved record or from the file extension.
- Rejected: any other URL, including provider/embed pages. The player explains
  why instead of loading a page and hoping it plays.
- Stored per `(animeSlug, episodeNumber)` in the `episode_media_source` table, so
  one saved file never leaks into another episode.
- With nothing saved, the registry returns an explicit `UNAVAILABLE` result and
  the UI offers the official streaming links from AniList.

## Why Anivexa's stream routes are not used

Anivexa's `/watch` and `/stream` routes exist, but no provider behind them is
authorized and their extraction is out of bounds for this app:

| Signal in Anivexa | Why it is not used |
| --- | --- |
| All 13 providers scrape third-party streaming sites | No licence or permission from those sites; a public website is not permission to use its streams |
| `extractors/` decrypts AES-128-CBC / AES-GCM payloads | Encrypted-manifest decryption is prohibited |
| FlixCloud `.png`/`.webp` HLS segments XOR-unwrapped, WASM-derived keys | Segment obfuscation removal is prohibited |
| `anihq.js` rotates an anti-bot nonce scraped from the home page, spoofs a desktop UA | Anti-bot bypass and header spoofing are prohibited |
| 11 of 13 providers 403'd during verification | Not dependable even if it were permitted |

Anivexa's own README documents client-side FlixCloud manifest decryption, so this
is a deliberate property of the API, not an implementation detail.

## Media3 behaviour

Unchanged from the previous architecture:

- `Media3PlaybackEngine` owns a single `ExoPlayer` with `DefaultHttpDataSource`
  (15 s connect, 20 s read, cross-protocol redirects) and exposes a
  `PlaybackEngineState` flow (ready, playing, buffering, position, duration,
  error, audio/subtitle tracks).
- `PlayerView` renders the surface; `PlayerScreen` keeps the existing controls,
  quality dialog, track dialogs, fullscreen/orientation handling and resume
  notice.
- Progress is saved every 5 s while playing, on pause and on exit; resume starts
  from the saved position when it is more than 10 s in and not near the end.
- Errors are mapped to readable messages (network, HTTP status, decoder,
  malformed manifest) and the player offers retry; it never shows a playable
  state without a source.
- Subtitles are whatever the authorized source or manifest supplies; the track
  dialog lists them, and nothing is fetched from a third party.

## Adding an authorized provider later

Implement `PlaybackProvider` (or a `PlaybackSourceCatalog` and use
`CatalogPlaybackProvider`) and register it in `AppContainer.playbackProviders`.
Enabling it requires being able to state why that provider is authorized — that is
the bar Anivexa's providers do not clear.
