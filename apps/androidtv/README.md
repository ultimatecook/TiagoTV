# TiagoTV for Android TV

A sideloadable Android TV app (package `com.tiagotv.androidtv`, "TiagoTV")
that shows TiagoTV liviano, the TV app in [`apps/webos-lite`](../webos-lite),
and plays its streams in a native player. Built for a Hisense PX1-PRO
projector running Android TV; it works from Android 6 (API 23) up. A
WebView older than Chrome 53 that cannot be updated (Android 6 without
Google Play, such as the ViewSonic M2e projector's Chromium 48) gets the
page's ES5 build (see "The page on old WebViews"). The Spanish install guide for the viewer is
[`docs/tiagotv-androidtv-instalar.md`](../../docs/tiagotv-androidtv-instalar.md).

## Architecture

One Activity (`MainActivity`), listed by TV launchers
(`LEANBACK_LAUNCHER`) and by ordinary ones (`LAUNCHER`: the M2e's own
app list is not a leanback one), with two views on top of each other:

- **`PlayerView`** (Media3 / ExoPlayer) at the bottom, full screen, no
  controller of its own. It plays HLS, MPEG-TS and files (MP4, MKV) and
  draws embedded subtitles with its `SubtitleView` (white on a dark band,
  large, like the page's own cues).
- **`WebView`** on top, transparent, showing the web bundle from
  `app/src/main/assets/www` through `WebViewAssetLoader`
  (`https://appassets.androidplatform.net/assets/www/index.html`), so
  `localStorage` (the viewer's server, user, lists, preferences) persists
  in the app's data. While a stream plays, the page clears its own
  backgrounds (`html.is-native-video`, `player.css`) and the native picture
  shows through; the page's OSD, menus and dialogs draw over it.

### The page on old WebViews

The page is built for Chrome 53 (LG webOS 4). Chrome 48 lacks
destructuring, default parameters, `let`/`const` and classes outside
strict mode and CSS custom properties, so `sync-assets.mjs` also builds
the page's legacy files (`build.mjs --legacy`, `apps/webos-lite/tools/legacy.mjs`):
`index-legacy.html` with `app-legacy.js` (the same bundle lowered to ES5
by Babel, with `legacy-polyfills.js` before the usual banner) and
`app-legacy.css` (the `:root` custom properties inlined). Their gates
reject anything but ES5, the Chrome 49+ built-ins the page could reach
and a custom property left over. `WebEngine` reads the WebView's Chrome
version from its user agent and loads `index-legacy.html` below 53, so a
WebView that is updated gets the normal page; `WebEngineTest` covers the
choice. `pnpm nx smoke androidtv -c legacy` runs the bridge smoke on the
legacy page with `legacy-shim.js` removing what Chrome 44–48 lacks.

### The page's size

The page draws a fixed 1920×1080 canvas (its viewport meta, `width=1920`)
and scales it to the screen itself, centred, letterboxed on another
shape (`apps/webos-lite/src/core/fit.ts`). `PageViewport` sets the
WebView to lay it out at that width whatever the screen
(`useWideViewPort`, `loadWithOverviewMode`), keeps the system's font-size
setting out of it (`textZoom = 100`) and disables zoom; `PageViewportTest`
checks those settings without a WebView.

### The provider's requests (CORS)

The page lives on an `https://appassets…` origin and the Xtream panels are
plain `http://` without CORS headers, so the WebView would refuse the
page's `XMLHttpRequest`s. `ProviderProxy` intercepts every other http(s)
GET/HEAD the page makes (`shouldInterceptRequest`), performs it with
`HttpURLConnection` on the WebView's worker thread (the page's own
`User-Agent`, redirects followed, long read timeout) and hands the answer
back with `Access-Control-Allow-Origin: *`. Mixed content is allowed for
the same reason. Nothing is cached and no URL is logged: the URLs carry
the account. The system log (tag `TiagoTV`) gets only sizes: each tunnelled
answer of 32 KB or more as the panel's file and action
(`player_api.php get_vod_streams: 3.1 MB`, `ProviderProxy.requestLabel`),
each shrunk picture, the device's memory at start and Android's
`onTrimMemory` calls, so `memoria.sh` (m2e branch) shows what the app
asked for before Android closed it.

On a device with less than 1.5 GB of RAM (`PictureShrinker.wanted`; the
ViewSonic M2e has 0.9 GB) pictures come back no larger than the page draws
them. Chromium decodes every picture in full and the page loads four at a
time, so a provider's 4K backdrops or 3000-pixel logos (25–35 MB each
decoded) were enough for Android to close the app while it browsed the
menu. `PictureShrinker` reads a JPEG, PNG, WebP or BMP (up to 12 MB) and,
past its budget (a wide picture: 960×540 pixels; any other: 320×480, for
cards drawn 220–300 wide), decodes it smaller and hands it on as JPEG, or
PNG when it has transparency; GIF and SVG go on untouched. Since 0.1.11
the budgets follow the cards, not TMDB's sizes: the M2e reserves about
175 MB for the video decoder (CMA, counted in MemFree but never given to
an app), and in the menu the decoded 612-pixel covers alone got the app
closed with "183 MB free".

Since 0.1.12 the bridge also answers `lowMemory()` (true under 1.5 GB):
the page then waits until the remote has been still for 350 ms before it
loads any picture, loads two at a time instead of four, renders one spare
card each side of a row's window instead of three, and gives cards only
to rows within 150 px of the screen instead of 700
(`apps/webos-lite/src/core/device.ts`). Moving fast through the menu was
what still closed the app on the M2e.
This keeps the web app unchanged (it reaches the panel exactly as it does
from `file://` on LG) and avoids the deprecated
`setAllowUniversalAccessFromFileURLs`. The native player makes its own
requests and is not affected.

On the app's https origin the page does not ask for an `http://` panel
directly: Chromium writes every such "insecure content" request to the
system log with its whole URL, the account included. The page wraps it
as `/provider?u=<encoded URL>` on its own origin
(`setRequestTunnel` in `apps/webos-lite/src/core/http.ts`) and
`ProviderProxy.tunnelTarget` unwraps it. For the same reason a release
build drops the page's console messages (`onConsoleMessage`), and a
tunnelled request that cannot be made fails for the page instead of
being left to the WebView, which would send it out as it is.

Some panels sit behind a firewall that refuses a client by its
`User-Agent` with a status of its own (a 512 on the ViewSonic M2e). The
app has three names, tried in this order: the IPTV player's that
TiagoTV's desktop app sends (`ProviderIdentity.PLAYER`, the same string
as `XTREAM_CLIENT_USER_AGENT`), the page's (the WebView's plus
`TiagoTV/<version>`) and the device's own (`http.agent`, what Android's
HTTP stack sends). The M2e's panel answered 512 to the last two and let
the desktop app in from the same network. `ProviderIdentity` asks a host
with the player's name; a refused request (not 401, 404 or 458) is asked
again with the others in order, and the name a host accepted is kept for
its next requests and for its streams (`PlayerHost` sets it on every
request of a playback). A host that refuses all of them is not asked
again under the others for a minute. The page shows the start of a
refusal's body beside its status (`errorDetail` in `core/http.ts`), so a
photo of the setup screen says who refused.

Android before 7.1.1 does not trust Let's Encrypt's roots, so posters
from `image.tmdb.org` and any panel behind Let's Encrypt would fail
there. `LegacyTrust` adds ISRG Root X1 and X2 (`res/raw`) to the
proxy's and the player's `HttpsURLConnection` on those versions only,
beside the system's own roots; `LegacyTrustTest` covers the combined
trust manager.

### Leaving through NordVPN

For a provider that refuses the home's network (an HTTP 512 to every
name), the app's own connections can leave through a NordVPN https proxy
(`NordExit`): ProviderProxy's requests and the player's streams, not the
WebView's own (the page's assets, posters it loads itself). A computer turns
it on over adb, never the page:

    adb shell am broadcast -n com.tiagotv.androidtv/.ExitReceiver -a com.tiagotv.androidtv.NORD \
        --es user <service user> --es pass <service password> [--es host esNNN.nordvpn.com]

Without a user and a password it turns it off. The receiver asks for
`android.permission.DUMP`, which the shell holds and apps cannot. The
credentials are Nord's service credentials (Nord Account → manual setup),
kept in the app's private preferences. The process's ProxySelector sends
every http(s) request to `ExitRelay` on 127.0.0.1, which opens TLS to the
Nord server (port 89, host name verified, only `*.nordvpn.com`) and adds
`Proxy-Authorization` to each request head, so no request the app builds
carries the credentials. The chosen server comes first, then Nord's list
for Spain, then a few known ones. A wrong password reaches the page as a
407 ("NordVPN no aceptó…"); an unreachable server as a 502 that says so.
The m2e branch's `mac.sh … nord` tests the account through Nord from the
Mac and sets it.

### The remote

The D-pad, OK, the digits and Page Up/Down reach the page as DOM key
events from the WebView itself. Back, CH+/CH−, the media keys, Info and
Next/Previous do not, so `MainActivity.dispatchKeyEvent` hands them to the
page as the LG remote's key codes (`RemoteKeys`, matching
`apps/webos-lite/src/core/keys.ts`) through
`window.__tiagotvNativeKey(code)`. The page answers whether it took the
key; the Activity finishes only when the page did **not** take Back
(the page shows its own "¿Salir de TiagoTV?" dialog on the root screen and
calls `TiagoTVNative.exit()` to close). Volume keys stay with the system.

### Typing

The app never opens the system keyboard: on the ViewSonic M2e it closed
as soon as it opened, and a TV remote cannot work most of them anyway.
With the bridge present the setup fields are read-only and OK on one
opens the page's own keyboard (`apps/webos-lite/src/ui/text-entry.ts`):
arrows and OK type, «Listo» moves to the next field, Back closes it and
keeps the text. A physical keyboard, or `adb shell input text`, types
straight into the focused field and OK then moves on. The Activity
keeps the IME hidden (`windowSoftInputMode`). What was typed for a test
that failed is kept (`loadDraft` in `apps/webos-lite/src/xtream/source.ts`)
until an account is saved, so after an update or a restart the screen
opens filled in, on «Probar y guardar».

### The playback bridge

`window.TiagoTVNative` (`NativeBridge`, `addJavascriptInterface`) exposes
`play(url, kind, startAt)`, `pause`, `resume`, `seek`, `stop`, `setVolume`,
`setProfile`, `selectAudio`, `selectSubtitle`, `setSubtitlesRaised` and
`exit`; every call is posted to the main thread in order. `PlayerHost`
owns the one ExoPlayer and reports through
`window.__tiagotvNativeEvent({type, …})`: `tracks`, `ready`, `playing`,
`waiting`, `paused`, `ended`, `error` (with the HTTP status a refused
stream failed with, so the page's busy/missing logic works), `timeupdate`
(twice a second) and `seeked`. A stream the panel refuses before it
starts (a 4xx) fails at once, without ExoPlayer's retries, so the page
sees the status within its own attempt timeout; once a stream plays, the
default retries ride over a transient segment error. Events are built by `BridgeEvents` as
JavaScript literals, never carrying a URL.

On the page, `src/player/native-media.ts` is a stand-in for the `<video>`
element (currentTime, duration, paused, play/pause, `textTracks`,
`audioTracks`, the media events) fed by those events, and the engine's
`android` candidates (`src/player/sources.ts`) start and stop streams
through it. The engine's rules are unchanged: one connection at a time
(`stop` before every `play`, and `PlayerHost.play` stops and clears the
player before it prepares), the candidates' order by "Fluidez" (Más
estable: HLS then TS; Normal: TS then HLS; never MSE), the busy retries and
the stall watch. "Más estable" also builds the player with larger buffers
(`DefaultLoadControl`: starts with 5 s in, keeps up to 3 min ahead);
"Normal" uses ExoPlayer's defaults. ExoPlayer keeps that buffer on the
Java heap (about 144 MiB by default), so on a smaller device
`PlayerHost.targetBufferBytes` caps it at a third of the heap and a 24th
of the device's RAM (about 37 MiB on the ViewSonic M2e, whose 916 MB ran
out with the default while a film played: the app has `largeHeap`, so
the heap's third alone did not cap it).
The renderers fall back to another decoder when the device's first one
fails to start (`setEnableDecoderFallback`).

### Subtitles and audio

The player's embedded tracks arrive in the `tracks` event with ids
`a:<group>:<track>` / `t:<group>:<track>` and appear in the page's
"Subtítulos" and "Audio" menus beside the provider's subtitle files. An
embedded subtitle track the page chooses is selected in ExoPlayer and
drawn natively by `SubtitleView` (the page draws nothing for it; the OSD
raises it while the progress bar shows). A provider's `.srt`/`.vtt` file
is still downloaded and drawn by the page, with the native selection
cleared. Audio is switched with a track-selection override, in place.

## Build

Needs a JDK 17+, Gradle 8.9+ on the PATH (or run `gradle wrapper` once in
this folder) and an Android SDK with platforms 35 and build-tools 34
(`ANDROID_HOME`, or `local.properties` with `sdk.dir=`):

```bash
pnpm nx build androidtv                # web bundle → assets, then assembleRelease
pnpm nx build androidtv -c debug       # assembleDebug
pnpm nx test androidtv                 # Kotlin unit tests (keys, events, proxy)
pnpm nx smoke androidtv                # the page's bridge, with a fake bridge in Chromium
pnpm nx smoke androidtv -c legacy      # the same on the ES5 page for old WebViews
node apps/androidtv/tools/sync-assets.mjs   # only the web bundle into app/src/main/assets/www
```

`app/src/main/assets/www` is generated and not committed. The APK lands in
`app/build/outputs/apk/<variant>/`. The version is in
`version.properties` (`versionName`, `versionCode`): raise both for every
release. The web app itself is gated for the LG TV (Chrome 53) by its
build, and its legacy files for Chrome 48 (above); nothing else is gated
here.

## Signing and releases

`.github/workflows/tiagotv-androidtv.yml` (Actions → "TiagoTV Android TV"
→ Run workflow, or a `tiagotv-androidtv-v*` tag) builds the bundle, runs
the unit tests, builds the release APK and publishes
`TiagoTV-androidtv-<version>.apk` as a GitHub pre-release. It signs with
the keystore in four repository secrets:

| Secret | Value |
| --- | --- |
| `ANDROIDTV_KEYSTORE_BASE64` | the `.jks` keystore, base64 |
| `ANDROIDTV_KEYSTORE_PASSWORD` | its store password |
| `ANDROIDTV_KEY_ALIAS` | the key alias |
| `ANDROIDTV_KEY_PASSWORD` | the key password |

Without them the APK is signed with the debug key and the release notes
say so (an update signed with another key will not install over it).
Locally, `app/build.gradle.kts` reads `TIAGOTV_KEYSTORE_FILE`,
`TIAGOTV_KEYSTORE_PASSWORD`, `TIAGOTV_KEY_ALIAS` and `TIAGOTV_KEY_PASSWORD`
from the environment. Never commit a keystore or a password.

## Not proven here

An Android 6 emulator without KVM (Chromium 44 WebView) has run the
legacy page: setup, the Home, a series' detail and an episode (VP8) in
the native player under the page's subtitles, and Back. Its software
H.264 decoder crashes on a CPU without SSE4.2, so live MPEG-TS was not
played there. These wait for a real device: the WebView actually transparent over the
`SurfaceView` (if the picture does not show, switch `app:surface_type` to
`texture_view` in `activity_main.xml`), the TV launcher's banner, and the
device's codecs for the providers' MKV audio (AC-3, E-AC-3, DTS come from
the device's decoders; Media3 ships none). The same emulator has run the
own keyboard, an update over 0.1.2 keeping the account, and a login
leaving no account data in the system log; it has no internet, so the
Let's Encrypt roots were only proven by the unit tests.
