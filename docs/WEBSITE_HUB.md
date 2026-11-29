# Website Hub

Website Hub opens ordinary websites inside AniStream using an Android `WebView`,
wrapped in AniStream's own Compose chrome. The page stays web-rendered: there is
no attempt to convert a website into Compose screens.

Entry point: **Profile → Website Hub**, or the bottom toolbar's Home button from
inside the browser.

## Screens

| Screen | File | Contents |
| --- | --- | --- |
| Hub | `feature/websitehub/ui/WebsiteHubScreen.kt` | Address field, Open, Save, saved websites, recently visited, empty state, clear browsing data |
| Browser | `feature/websitehub/ui/WebsiteBrowserScreen.kt` | WebView, native top/bottom toolbars, progress, fullscreen video, error states, blocked/external link dialogs |

Supporting code:

| File | Purpose |
| --- | --- |
| `data/WebsiteUrls.kt` | Pure-Kotlin validation and canonicalisation of typed addresses |
| `data/WebsiteSecurityPolicy.kt` | The single gate every link passes through |
| `data/WebsiteWebViewConfig.kt` | All WebView settings in one auditable place |
| `data/WebsiteRepository.kt` | DataStore persistence for saved sites and recent visits |
| `data/WebsiteBrowsingData.kt` | Clears WebView cookies, site storage, form data and cache |
| `data/WebsiteExternalLinks.kt` | Confirmed `mailto:`/`tel:`/`sms:` hand-off |
| `model/SavedWebsite.kt` | `SavedWebsite`, `RecentWebsite`, naming and favicon rules |
| `viewmodel/` | `WebsiteHubViewModel`, `WebsiteBrowserViewModel` |
| `components/` | `WebsiteUrlBar`, `WebsiteTopToolbar`, `WebsiteBottomToolbar` |

## Address handling

`WebsiteUrls.parse` accepts what a person actually types:

- `example.com` → `https://example.com/`
- `http://example.com/watch?ep=1` → kept as HTTP (shown as not secure)
- `example.com:8080` → `https://example.com:8080/`
- `münchen.de` → `https://xn--mnchen-3ya.de/`
- `HTTPS://WWW.Example.COM/Path` → `https://www.example.com/Path`

It rejects, with an explanation shown under the field:

- `javascript:`, `file:`, `content:`, `intent:`, `data:`, `blob:`, `about:`,
  `chrome:`, `view-source:`, `ftp:`, `market:` and any other scheme
- addresses with embedded credentials (`https://user:pass@host`)
- spaces, control characters, empty input, addresses over 2048 characters,
  missing host names and out-of-range ports

## Navigation policy

Every `shouldOverrideUrlLoading` call goes through `WebsiteSecurityPolicy`:

| Link | Result |
| --- | --- |
| `http://`, `https://` | Loaded in AniStream's WebView |
| `mailto:`, `tel:`, `sms:`, `smsto:` | Native confirmation dialog, then handed to Android |
| `javascript:`, `file:`, `content:`, `intent:`, `data:`, `blob:`, `about:`, `chrome:`, `view-source:`, `ftp:`, `market:`, anything else | Refused with a dialog |

There is no `addJavascriptInterface` call anywhere in the feature, so a page
cannot reach AniStream's Kotlin objects.

## WebView configuration

Enabled: JavaScript (browser experience only), DOM storage, database storage,
cookies including third-party cookies for sign-in flows, wide viewport, zoom,
HTML5 media playback, Safe Browsing (API 26+).

Explicitly disabled: file access, content access, file-URL privileges, script
windows, multiple windows, geolocation, WebView debugging, mixed content
(`MIXED_CONTENT_NEVER_ALLOW`).

Certificate errors: `onReceivedSslError` always calls `handler.cancel()`. There
is no "proceed anyway" path.

## Browser behaviour

- Back/forward via WebView history; hardware back walks history first, then
  leaves the browser. With no history, the top-left button closes the site.
- Reload, native progress indicator, page title from `onReceivedTitle`.
- Network failures, HTTP 4xx/5xx responses and certificate failures each have
  their own in-app message.
- Fullscreen video: `WebChromeClient.onShowCustomView` re-parents the player's
  view, hides system bars, requests audio focus, and restores everything on
  exit (back button included).
- Rotation: the WebView saves its state on `ON_PAUSE` and restores it with
  `restoreState`, so history and scroll position survive an activity restart.
- Immersive browsing hides both toolbars and shows a small exit button.

## Storage

`anistream_website_hub` DataStore holds saved sites (URL, display name, favicon
URL, saved time) and up to 20 recent visits. Only addresses and labels are
written: no passwords, form data, page content or session tokens are read or
stored by AniStream. "Clear browsing data" removes both lists plus WebView
cookies, site storage, form data and HTTP cache.

## Known limitations

- Sites that require a native SDK, hardware DRM (Widevine L1 titles on some
  services), or block WebView user agents will not play or render fully. The
  app does not attempt to disguise the WebView or bypass such restrictions.
- Some sites refuse requests from a WebView user agent or expect their own
  app; AniStream does not disguise the WebView to work around that.
- `http://` pages load because a general browser must support them; the toolbar
  marks them "not secure" and mixed content is still blocked on HTTPS pages.
- Popups (`window.open`) navigate the same WebView instead of opening tabs.
- No ad blocking, reader mode, tabs, downloads manager or bookmarks import.
