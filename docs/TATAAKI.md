# Tatakai playback investigation (November 2026)

Reviewed at `Snozxyx/Tatakai` and `Snozxyx/TatakaiServer` (MPL-2.0). This note
records what their playback path actually is, what it would take to play *One
Piece* episode 1 through it, and why AniStream does not ship that integration.

## 1. What Tatakai is

Tatakai is a client (web, Electron, Capacitor Android/iOS) with **no bundled
video source**. Its Watch page asks every connected source server for streams.
Sources come from extensions the user installs:

- native compatibility runtimes for **Aniyomi/Mihon** (`eu.kanade.tachiyomi.*`
  APKs), **CloudStream** (`.cs3`), and **Sora**, **Mangayomi**, **Stremio**,
  **Seanime**, **Kodi** adapters;
- `.kai` packages with a `manifest.json` + `bundle.js` (`type: torrent |
  onlinestream | custom`);
- native engines fetched at runtime, e.g. the `aniyomiAndroid-plugin.apk` /
  `aniyomiDesktop-plugin.jar` from `DartotsuExtensionBridge`
  (`desktop/runtime/compatibility/aniyomi-artifacts.json`).

TatakaiServer is an **extension runtime plus media proxy**, not a catalogue. A
fresh install starts with `extensions: []` and `repositories: []`
(`TatakaiServer/src/core.mjs`, setup state). The operator adds repositories and
installs extensions by hand (`docs/extensions/overview.md`, "Only add
repositories you trust").

Nothing in the source-descriptor contract carries a licence or an authorization
flag. `ServerSource` / `SourceDescriptor` is only:

```ts
{ id, extensionId, name, ecosystem, enabled, priority, languages,
  kind: 'watch' | 'read' | 'novel', available, reason }
```

So Tatakai cannot tell a client whether a source is allowed to be played; the
client has to know, or trust the extension.

## 2. The documented HTTP contract (what an AniStream client would use)

Base: `<server-origin>/api/server/v1` (the origin is set in Tatakai under
Settings → Extension Hub → Extension Servers).

| Endpoint | Purpose |
| --- | --- |
| `GET /health` | protocol version, `setupRequired`, capabilities, proxy limits |
| `POST /auth/login` `{password, role:"viewer", label}` | returns a 90-day viewer bearer token (public servers need none) |
| `POST /auth/pair` `{code, label}` | single-use pairing token |
| `GET /sources` | enabled sources with `ecosystem`, `kind`, `languages` |
| `POST /invoke` `{sourceId, op, args}` | one extension operation (`search`, `info`, `episodes`, `resolve`, …) |
| `POST /resolve` `{anilistId, title, episode, dub, contentMode}` | fan-out across every enabled watch source; returns `{sources, subtitles, statuses}`, or NDJSON progress when `Accept: application/x-ndjson` |
| `GET /media/{ticket}` | media proxy: replays stored request headers, rewrites HLS playlists |
| `GET /diagnostics`, `GET /logs`, `GET /export` | operational data |

Playback details that matter for Media3:

- `/resolve` returns already-proxied URLs. The server seals the origin URL and
  headers into a ticket valid for 6 h (`src/proxy.mjs`), so a client never sees
  the real host and never needs the extension's cookies.
- `Referer`, `User-Agent`, `Accept`, `Accept-Language` are replayed on every
  request; other credentials are stripped when the origin changes.
- HLS: the proxy parses `application/vnd.apple.mpegurl`, resolves **relative
  segment/playlist URLs against the effective (post-redirect) playlist URL**,
  and rewrites them through the same ticket. Range requests are honoured
  (`bytes=start-end`, bounded on serverless platforms).
- A revoked/expired device token yields `401 device_revoked`; an expired media
  ticket yields `410 media_expired` ("resolve again").

This is genuinely good infrastructure, and it is the part worth reusing.

## 3. What would actually provide One Piece episode 1

Tatakai's own provider test suite lists the streaming hosts it targets
(`scripts/test-all-toko-providers.ts`): `animepahe.*`, `anikoto.*`, `anizone.*`,
`animeheaven.*`, `aniworld.to`, `animelok.com`, `reanime.org`, `4anime.gg`,
`toons…`, `senshi.live`, `animeya.cc`. These are unlicensed re-hosts: they hold
no rights to *One Piece* and their pages are not an interface the rights holder
authorized for third-party playback.

The Aniyomi compatibility layer is built for the same pattern. Its extractor
libraries are file-hoster decryptors — `streamwish`, `dood`, `streamtape`,
`mixdrop`, `mp4upload`, `filemoon`, `vidhide`, `vidsrc`, `gdriveplayer` — plus a
`cloudflare-interceptor` (anti-bot circumvention), and the compiled
`AniyomiEngine` bytecode contains `solveCloudflare`/`webView` call paths.

The one catalogue that *is* clean today is Aniyomi's own repository
(`aniyomiorg/aniyomi-extensions`, `repo/index.min.json`): after upstream
cleanup it contains exactly three extensions —

- `Aniyomi: Jellyfin`
- `Aniyomi: Google Drive`
- `Aniyomi: GoogleDriveIndex`

All three play media the user already owns or is authorized to access. None of
them carries a *One Piece* catalogue. CloudStream's, Sora's and Mangayomi's
community repositories are the scraper ecosystem again.

Consequence: within Tatakai's supported extensions there is **no source that may
legally serve *One Piece* episode 1**. Connecting AniStream to a TatakaiServer
would therefore only add a second, indirect route to the same unlicensed hosts —
which the project's playback rule forbids (`docs/PLAYBACK.md`: a publicly
reachable site is not permission to use its streams; no anti-bot bypass, no
credential replay, no extracted restricted URLs).

## 4. Decision

No Tatakai playback provider is added. Reusing "/resolve + media proxy" only
makes sense on top of a source that is allowed to be played, and Tatakai has no
such source for this title. Wiring it to the extensions that do have one would
make AniStream a scraper client and would break the provider contract the app
already enforces.

The native **Jellyfin** provider stays the authorized playback path
(`docs/PLAYBACK.md`), and official provider links remain the fallback.

## 5. Exact missing requirement

One of these, none of which Tatakai or this repository can supply:

1. **A licensed library the user controls** — a Jellyfin server holding *One
   Piece* (purchased discs, licensed digital copies, or a library the user is
   authorized to stream). Already supported: Settings → Playback provider.
2. **A partner/licensed playback API** — an agreement with the rights holder or
   distributor (Crunchyroll, Netflix, Pluto TV, …). None publishes a public
   third-party playback API, and their terms forbid automated extraction.
3. **An official embed where the rights holder enables it** — e.g. a licensed
   YouTube channel. Requires a per-region mapping from episode to video and a
   Data API key; region blocks make it unreliable, and it is not Tatakai.

## 6. If an authorized Tatakai-compatible extension appears

The integration is a small, testable client, and the contract above is enough to
build it without guessing:

1. Settings: server origin (HTTPS in release), optional viewer token; never a
   password, never an admin token.
2. `GET /health`, then `GET /sources`; keep only `kind == "watch"` sources whose
   extension is on a compiled-in **authorized** allowlist.
3. `POST /resolve` with the Jikan title, episode number and dub flag; consume
   NDJSON progress so the player screen can show per-source status.
4. Present `sources` (already proxied, quality-labelled) in the existing
   quality picker; hand the URL to Media3 — the proxy already handles HLS
   relative segments and headers, so no custom data source is required.
5. Persist progress through the existing history/resume repository.

Until such a source exists, steps 2–4 would have nothing authorized to return.

## 7. Verification status

Inspected: Tatakai `src/core/extensions/server/client.ts`,
`src/hooks/media/useRemoteExtensionSources.ts`,
`scripts/test-all-toko-providers.ts`, `desktop/runtime/compatibility/*`;
TatakaiServer `src/core.mjs`, `src/proxy.mjs`, `src/contracts.ts`,
`src/extensions.mjs`, `README.md`, `THIRD_PARTY.md`; Aniyomi's published
extension index.

Not done, deliberately: no TatakaiServer was deployed, no account created, no
extension installed from those repositories, and no episode was played. Nothing
here is claimed as tested playback.
