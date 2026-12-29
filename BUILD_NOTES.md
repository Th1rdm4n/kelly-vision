# Kelly Vision v0.1.0 — Build Notes

## First install target

**Game Room TV — Android TV, <tv-ip>** (on the home network,
integrated in Home Assistant via Android TV Remote + Google Cast).
Every TV in the house is Android TV, so this is a standard Leanback
sideload — no Fire TV or other-platform workarounds.

Install:

```
adb install -r Kelly-Vision.apk
```

(If network debugging is enabled on the TV: `adb connect <tv-ip>:5555`
first, then the same install command.)

## What was built

One activity (`MainActivity`), framework-only Java (no Gradle, no
ExoPlayer — house manual pipeline: javac → d8 → aapt → zipalign →
apksigner, toolchain at `~/workspace/tools/`, debug keystore). All
screens are custom views drawn in the mockups' 1280×720 design space,
scaled to the TV, so the approved mockup geometry/colors/type hold at
any resolution.

- **Loading screen** — navy gradient, the KV logo (the approved
  `kelly-vision-logo.png` from the design folder, trimmed square and
  embedded as an asset), KELLY VISION wordmark, gold progress bar,
  "Getting your channels ready…".
- **Main guide** — per `guide-mockup-v1`: header + live clock, preview
  window top-left (the tuned channel keeps playing; border + LIVE bar
  with the current show drawn over it), info panel top-right (title,
  channel/time, description, "OK to watch"), 5 channels/page, 2-hour
  window in 30-minute columns, genre-colored blocks (news blue, movies
  purple, sports green, general steel blue), gold focus block with
  white inset border, red NOW line with marker, channel logos on light
  rounded tiles when the playlist provides them (text fallback
  otherwise), footer key hints, "More channels below/above" tail.
  Arrows move one cell, CH ▲▼ pages by 5, OK tunes, MENU switches to
  the 24/7 guide, BACK exits to watching.
- **24/7 guide** — per `guide-mockup-v2-247`: same skin, one ALL DAY
  bar per channel, merged from the config's 24/7 categories with
  duplicates removed (first wins), numbered in merged order. MENU
  toggles back.
- **Watching** — Banner A on every tune (~5s fade: big gold number,
  show, time range, progress bar, NEXT panel). Banner C browse on ▲▼
  (current show keeps playing; OK commits, BACK/timeout dismisses).
  CH ▲▼ zap (wraps), long-press BACK = previous channel ("Last"),
  number keys jump by channel number in both watching and the guide.
  Stream failure shows a calm "Can't play this channel right now"
  panel; the guide always still works.
- **Setup/pairing** — first run (no config) shows the pairing screen:
  6-digit code + TV's LAN IP, HTTP listener on port 8848
  (`GET /ping`, `POST /config`). Reachable later only via long-press
  MENU. Full format in **CONFIG.md**.
- **Demo mode** — bundled, runs end-to-end with zero setup: 18 channels
  (Locals/News/Movies/Home/Sports, Pittsburgh-flavored line-up matching
  the mockups) with EPG generated relative to "now" at runtime (never a
  static dated file), 12 merged 24/7 channels, public test HLS streams
  (Mux, Apple bipbop variants, Sintel/Big Buck Bunny/Tears of Steel
  trailers). Small DEMO tag in the guide header. From the first-run
  setup screen, OK enters the demo; the pairing screen stays reachable
  in demo via long-press MENU. Demo VOD streams loop on completion so a
  "channel" never ends.

## Service support

- **Xtream Codes is the first-class service type**: the config carries
  host + username + password; the app derives
  `get.php?...&type=m3u_plus&output=ts` and `xmltv.php` itself.
  **M3U URL** is the secondary type (EPG from config `epg_url` or the
  playlist's `url-tvg` header). No real credentials are in the app or
  were used anywhere in this build — demo mode is the test vehicle.

## EPG / refresh policy (as specified)

Cache-first startup (cached playlist+EPG load instantly, keyed to a
hash of the config), background swap-in that never restarts playback or
moves focus, auto-refresh every 6 hours and immediately after a config
push, EPG parsed and stored only for channels in the two lists, failed
fetches silently keep the cache.

## Verified

- Manual pipeline build clean end-to-end (javac, d8 min-api 24, aapt,
  zipalign, apksigner verify OK — house debug signer).
- `aapt dump badging`: package `com.muse.kellyvision`, versionName
  `0.1.0` (versionCode 1), minSdk 24, targetSdk 34, label
  "Kelly Vision", INTERNET / ACCESS_NETWORK_STATE / ACCESS_WIFI_STATE.
- Manifest XML tree confirms `MAIN` + `LAUNCHER` +
  `LEANBACK_LAUNCHER` categories and the `android.software.leanback`
  feature (required=false, so it also sideloads anywhere).
- APK: **119,723 bytes**, SHA-256
  `89bbed319e7975bd4ce2ce0f23e809c9f0011bd6a71d9aac998c2009e0c00273`.
- Static review of the key routing, focus model, and refresh swap
  paths against the spec (focus clamps, page math, cache keying).

## Not verified / known limits

- **Not run on a device yet** — no TV or emulator was available to this
  build; first run is the install on the game room TV above. UI was
  built pixel-faithful to the rendered mockups, but on-device
  confirmation (and Kelly's verdict) is still to come.
- **Playback is VideoView/MediaPlayer** (framework HLS). Most Xtream
  HLS streams play fine; some services use containers/codecs the
  framework player refuses (certain HEVC/AC3 or `.ts` quirks) — the
  planned swap is ExoPlayer or libVLC if real-service streams misbehave.
- Genre coloring is keyword-based (title/category), so a show can land
  in "general" steel blue when its title gives no hint.
- The pairing listener runs only while the setup screen is open, and a
  config push replaces the saved config wholesale (by design).
- The file-based test config (`kelly-vision-config.json` in the app's
  external files dir) is honored only until a paired config exists.
- Long-press BACK/MENU use a 650 ms threshold; remotes that send
  repeating key events instead of a clean down/up may need a tweak
  after on-device testing.

## Not done (by design)

- No GitHub publish — Kelly Vision is not on the auto-publish list.
- The Windows companion setup app is phase 2; it will produce exactly
  the config format in CONFIG.md and push it via the pairing protocol.

## v0.1.1 — Dec 28, 2026 (font tweaks + demo stream fixes)

Matthew installed v0.1.0 on the game room TV and approved these exact
changes from a photo of the running guide. APK: **119,723 bytes**,
SHA-256 `e5ee4ea805adbe61bd57181978ac2d482bdb0589b2021fae36763e5afb11d23d`.
versionCode 2, versionName 0.1.1 (badging verified after build).

### Font changes (GuideView.java, 1280x720 design units)

- **Channel column names**: font 24 -> 19, and the column widened
  (CHAN_W 190 -> 220, so the program area starts at x=244 instead of
  214); name fit width 112 -> 146. All 18 demo channel names now fit
  whole (widest, "Garden & Home", measures ~144 of 146 at 19px in
  Liberation Bold metrics, which run wider than Roboto Bold).
  Channel number (30) and category sub-line (16) sizes unchanged.
- **Program titles in grid blocks**: font 23 -> 21 (focused, unfocused,
  and the "No guide info" block label). Info-panel title/description,
  header, and footer text untouched, per Matthew's approval.

### Demo stream verification (curl, Dec 28, 2026)

Every demo URL was fetched and chain-checked: master playlist HTTP
200 + valid HLS, a variant playlist HTTP 200, and a media segment
HTTP 206. Codec check from each master's CODECS lines (H.264/avc1
required; VideoView/MediaPlayer is the player).

- `test-streams.mux.dev/x36xhzz/x36xhzz.m3u8` — OK, kept.
  All variants avc1 + AAC; variant and segment verified.
- `devstreaming-cdn.apple.com/.../img_bipbop_adv_example_ts/master.m3u8`
  — REPLACED. Playlist itself is live (200, no HEVC), but 16 of its
  renditions carry Dolby ac-3/ec-3 audio, which the framework player
  can pick and fail on. Replaced with the H.264+AAC-only bipbop:
  `devstreaming-cdn.apple.com/videos/streaming/examples/bipbop_16x9/bipbop_16x9_variant.m3u8`
  (200; variant + segment verified).
- `bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8` — DEAD,
  REPLACED. Returns HTTP 403 Access Denied (the alternate Bitmovin
  host bitmovin-a.akamaihd.net 403s as well). Replaced with
  `test-streams.mux.dev/pts_shift/master.m3u8` (200; all variants
  avc1 + AAC; variant + segment verified).
- `test-streams.mux.dev/test_001/stream.m3u8` — OK, kept.
  Variant and segment verified (low-res H.264 test pattern stream).
- `demo.unified-streaming.com/.../tears-of-steel.ism/.m3u8` — OK, kept.
  All variants avc1; variant + segment verified.

Also checked and rejected as replacements: the Akamai live test
stream (cph-p2p-msl.akamaized.net — master 200 but its variant
playlist 404s), the Wowza EC2 demo (no response), the Shaka Angel One
HLS (fMP4 segments — risky in the framework player), and USP Sintel /
Big Buck Bunny demo paths (404).

The graceful "Can't play this channel right now" fallback is
unchanged. Still not published to GitHub.

## v0.1.2 — Dec 28, 2026 (polish pass + real remote key map + Back fix)

APK: **119,723 bytes**, SHA-256
`580e741f2980879aa9ebd0d1c880618cdbd59b69268bfa496095814724626883`.
versionCode 3, versionName 0.1.2 (badging verified after build).
Built from Matthew's on-TV testing of v0.1.0/0.1.1 on the game room
TCL Google TV. Not published to GitHub.

### Polish (visual only — layout, sizes, behavior unchanged)

Implements the approved mockup `guide-mockup-v3-polish.png` across
the whole app (all drawing is in the shared 1280x720 design space):

- **Rounded corners + gaps**: program blocks, 24/7 bars, and the
  "No guide info" block are now inset (3px sides, ry+5..ry+57) with
  radius 8 and a 1px darkened outline, drawn with a real rounded
  gradient fill instead of a square-corner rect gradient. Panels
  (info panel, grid container, preview error fill, watch-error
  panel, setup code panel) use radius 12.
- **Gradients everywhere**: panels use (11,32,84)->(8,23,62) with a
  (70,105,175) 2px outline and a 1px top highlight; the grid uses
  (10,30,80)->(8,24,66); channel cells gradient (15,46,118)->
  (12,38,100); the preview LIVE bar is a translucent gradient.
- **Calmer genre palette** (mockup values): general (64,96,150)->
  (48,74,118), news (48,99,168)->(36,76,132), movies (112,62,162)->
  (86,46,124), sports kept in the same family (52,128,72)->(38,96,54).
- **Soft shadows** under the info panel, grid, watch-error panel,
  and the setup code panel: two cheap alpha rounded rects offset
  +6/+9 (no blur bitmaps — the guide redraws on every focus move).
- **Focus block**: translucent gold halo (alpha 110, expanded 6px,
  radius 12) behind the gold gradient (255,226,110)->(243,192,20),
  a (255,244,190) 2px outline, and the white inset border kept
  (now inset 3, width 2, radius 6). Same treatment on the 24/7 bar.
- **Header**: KV logo mark (rounded square, gold outline, gold "KV")
  left of the titles; "TV GUIDE" / "24/7 GUIDE" drawn letterspaced
  (+3 units/char) at 33px. Background/header gradients and the gold
  rule updated to the mockup values.
- **Chips**: footer hints and the OK chips (info panel, Banner C)
  are gradient (36,84,186)->(24,62,152) with a 1px (90,130,210)
  outline, radius 6.
- **NOW line**: soft glow (9px, alpha-90 red underlay) under the
  3px line; line color now (255,84,72).
- **Ruler**: hour marks bold white 21px, half-hour marks regular
  (170,195,235) 20px; hairline divider under the ruler; row dividers
  thinned to 1px (35,62,116), inset.
- **Banners A + C**: background is a gradient clipped to rounded
  TOP corners (radius 12; bottom stays flush), gold rule inset to
  match; Banner A's progress fill is the gold gradient with rounded
  ends and a 14px minimum width.
- **Loading screen**: progress fill is the gold gradient; track
  outline uses the panel line color. The approved logo PNG is
  untouched, as are all type sizes from v0.1.1.

### Remote key map (TCL Google TV remote, from Matthew's photo)

- **MENU (≡) is dead to the app**: TCL's system hijacks KEYCODE_MENU
  for its quick-settings panel; the app never receives it. v0.1.2
  drops KEYCODE_MENU entirely — `dispatchKeyEvent` passes it
  straight to the system — and both of its old jobs moved:
- **GUIDE (TV-icon key, KEYCODE_GUIDE)** is now the guide button,
  handled with the same short/long-press machinery as BACK:
  short press while watching opens the guide (24/7 guide if the
  playing channel is a 24/7 channel, else the main guide); short
  press in a guide toggles main <-> 24/7; **long-press (650 ms)
  opens setup/pairing** — this replaces long-press MENU as the only
  setup path. On the setup screen itself, long-press GUIDE goes
  back to where setup was opened from.
- **INFO (ⓘ, KEYCODE_INFO)**: while watching, shows Banner A for
  the current channel (restarts its ~5 s timer); in a guide, it is a
  backup main <-> 24/7 toggle in case GUIDE is also intercepted on
  some set.
- **CH rocker (KEYCODE_CHANNEL_UP/DOWN)**: confirmed handled —
  pages by 5 in the guides (GuideView), zaps while watching
  (routeWatchingKey). PAGE_UP/DOWN remain aliases.
- **Digits (KEYCODE_0..9, NUMPAD too)**: confirmed as designed —
  the 123 button's on-screen pad sends digits; they accumulate in
  the top-right echo (NumEntryView) and commit after 1.2 s, tuning
  (watching) or focusing (guide) the matching channel number.
- Footer hints updated: the "MENU" chip is now a "GUIDE" chip
  ("GUIDE 24/7 Guide" / "GUIDE TV Guide"). The setup screen gained a
  gradient panel behind the pairing code and a "Long-press the
  Guide button (TV icon) to go back." line; CONFIG.md's pairing
  description updated to match.

### Bug fix: BACK now exits the guide

Matthew: the footer promised "BACK Exit" but Back in the guide
appeared to do nothing. Audit of the v0.1.1 routing: BACK is (and
was) intercepted in `MainActivity.dispatchKeyEvent` before any view
can consume it — the custom views are all non-focusable, so no view
was eating the key. The real defect was the map around it: short
BACK in the guide did go to watching, but short BACK **in watching
re-opened the guide**, so Back bounced guide -> watching -> guide
and could never leave the app; it read as "Back does nothing."

v0.1.2 gives BACK an explicit unwinding model, one layer per press:

- Guide (main or 24/7): BACK exits to full-screen watching of the
  tuned channel.
- Watching with Banner C open: BACK closes the banner only.
- Watching with Banner A visible: BACK dismisses the banner only.
- Watching, no banner: BACK exits the app to the TV home screen
  (`finish()`, the standard behavior).
- Long-press BACK (650 ms) is unchanged — previous channel ("Last")
  in guide and watching — and a fired long-press still suppresses
  the short-press action on release, so the two never stack.
- SETUP keeps its existing BACK behavior (back to the screen setup
  was opened from; ignored on first run).

## v0.1.3 — Dec 28, 2026 (batched fix pass from on-TV testing)

APK: **119,723 bytes**, SHA-256
`124efaf191927a4d33ec7acd725c3130d2f427da7268b5497863b1c174172c75`.
versionCode 4, versionName 0.1.3 (badging verified after build).
Four fixes Matthew queued while testing v0.1.2 on the game room TCL,
released together ("Build away"). Not published to GitHub.

### 1. Banner A channel-name overflow — fixed, class audited

Photo-verified bug: on channel 27 the name "Movie Classics" ran past
the banner's left column and collided with the show title ("The
Christmas House") at the divider. Root cause: the name's fit budget
was a flat 300 units that ignored both the divider at x=330 and where
the name actually started, so the ellipsizer happily approved text
wider than its zone.

Fix: a new shared helper, `Ui.fitPaint()` — it shrinks the font in
1-unit steps (down to a readable floor) until the text fits its
zone, and `Ui.fit()` then ellipsizes as the last resort. A label now
gets smaller first and is only cut if it still doesn't fit, and it
can never cross into a neighbor. Applied to:

- **Banner A**: channel name (zone = name start to the divider,
  38px -> floor 24), the category sub-line under it, the show title
  (36 -> floor 27), and the NEXT label/title (30 -> floor 22).
- **Banner C**: the "you're watching" line, the browsed channel
  name, and the browsed program line. The name/program x-offset is
  also now measured from the browsed number's real width instead of
  the mockup's fixed 112, so a 3-digit channel number can't collide
  with the name either.
- **Watch error panel**: both lines shrink-fit to the panel's inner
  width.
- **Guide info panel**: the program title shrink-fits (31 -> floor
  24) on top of its existing ellipsize.
- **24/7 bars**: channel names shrink-fit (25 -> floor 19) inside
  the existing pill-aware budget.

The guide grid's channel column (fixed in v0.1.1) and the preview
LIVE line (already fitted to its real remaining width) were checked
and left alone.

### 2. BACK is a guide <-> watching toggle again

v0.1.2's unwinding model (banner -> watching -> exit app) was
rejected on the TV: with Back exiting to the home screen, "you get
stuck" — there was no remote path back into the guide. BACK now
toggles, cable-box style:

- Watching, no banner: BACK opens the guide (24/7 guide if the
  playing channel is a 24/7 channel, else the main guide).
- In a guide: BACK returns to full-screen watching.
- Watching with Banner A or C up: BACK closes the banner only.
- Setup screen: BACK returns to the previous screen (unchanged).
- BACK never calls `finish()` anymore — leaving the app is the TV
  Home button's job.
- Long-press BACK = previous channel is unchanged (Matthew asked
  for it to stay, redundant with item 4).

### 3. INFO (ⓘ) is the primary guide switch; setup moves to it

Confirmed on Matthew's TCL: KEYCODE_INFO is the key that actually
swaps the guides; the TV-icon KEYCODE_GUIDE never presented as a
toggle there. INFO is now handled in `dispatchKeyEvent` with the
same short/long-press machinery as BACK and GUIDE:

- Short INFO in a guide: toggles main <-> 24/7 (was the "backup"
  path in v0.1.2; now the documented primary). Short INFO while
  watching: shows Banner A (unchanged behavior, new routing).
- **Long-press INFO (650 ms) opens setup/pairing** — the primary
  setup path. Long-press GUIDE still opens setup as a bonus, and
  either long-press goes back from the setup screen.
- Footer hint chips in both guides now read "INFO 24/7 Guide" /
  "INFO TV Guide" (were "GUIDE ...").
- The setup screen's back line now reads "Long-press the ⓘ Info
  button to go back.", and CONFIG.md's pairing section names Info
  as the primary setup path.

Short INFO now fires on key-up (like BACK/GUIDE) instead of
key-down, so a long press can suppress it — the two never stack.

### 4. Left arrow while watching = previous channel

DPAD_LEFT in the watching state zaps to the previously watched
channel — the same `goPreviousChannel()` action as long-press BACK.
If Banner C is open, `tune()` closes it and shows Banner A for the
channel landed on, so Left both dismisses the browse banner and
zaps back in one press. DPAD_RIGHT keeps its old behavior (re-show
Banner A). In the guides, Left/Right keep their time-shift meaning;
this change is watching-state only.

## v0.1.4 — Dec 28, 2026 (button-icon hints + Home-to-exit note)

Two changes from Matthew, verbatim intent: make the Info hint "show
an icon of the actual button (so it's idiot proof)" and "add home
to exit note."

### 1. The Info hint chip now draws the actual button

New `Ui.infoButton()` draws a replica of the remote's Info button
from Canvas primitives — a stroked ring with a lowercase "i" (dot +
rounded stem) — no Unicode glyph, so it renders as the button at
any size. New `Ui.hintInfo()` is a footer hint whose chip carries
that icon (white on the standard gradient chip, ring radius 10.5 in
the 30-tall chip) instead of the "INFO" text; the label after it is
unchanged ("24/7 Guide" / "TV Guide").

- Both guide footers use `hintInfo()` for the guide-switch hint.
- The setup screen's go-back line now leads with the same drawn
  icon (in PALE, sized to the 20-unit line) before the words
  "Long-press the Info button to go back." — the ⓘ glyph is gone
  from the rendered text.

### 2. HOME chip labeled "Exit" joins the guide footers

- Both guide footers gain a final hint: HOME chip + "Exit" (Home
  is the way out of the app since the v0.1.3 Back-toggle change).
- The BACK chip's label changed "Exit" -> "Watching", matching
  what Back actually does in a guide since v0.1.3 (returns to
  full-screen watching); Home owns "Exit" now.
- The longer hint row still fits the 1280 canvas: the right-side
  "More channels below/above" tail now shrinks via `fitPaint`
  (21 -> floor 16) into whatever room the hints leave, instead of
  being dropped or overlapping.

Nothing else changed: no key handling, layout, or behavior changes
in this build.

## v0.1.5 — Dec 28, 2026 (guide never browses into the past)

One change from Matthew: "make it so you can't go back in history
in the guide. No reason to." All changes are in GuideView; the
window's left edge now stops at the start of the current half-hour
block (the block containing "now"), and programs that have already
ended are unreachable by focus.

### What changed

- New `earliestWinMs()` helper = `floor30(now)`. It is the floor
  for every window movement.
- `ensureFocusVisible()` — the backward scroll that used to pull
  the window to `floor30(focusStartMs)` is now clamped:
  `winStartMs = max(earliestWinMs(), floor30(focusStartMs))`.
  Previously, focusing a program that started before the current
  half-hour (e.g. a long movie already in progress) dragged the
  whole window back with it, and from there Left kept walking
  through history. The forward scroll loop is untouched.
- `moveProgram(-1)` — the previous-program target is rejected if
  it has already ended (`stopMs <= now`), so pressing Left on the
  earliest reachable program is a no-op: no wrap, no error, no
  focus jump. The program currently on air started earlier but is
  still running (`stopMs > now`), so it stays reachable.
- `refocusProgramAt(t)` — the EPG lookup time is clamped to
  `max(t, earliestWinMs())`, so channel moves and background data
  swaps can't resurrect focus onto an ended program via a stale
  saved focus time; they land on the program on air now instead.

### Agreement between focus and rendering

- Rendering needed no change: `drawBlocks` draws
  `epg.inWindow(winStartMs, winEnd)`, and with the window clamped,
  ended programs (`stopMs <= winStartMs`) fall outside it
  automatically. An in-progress program that started before the
  window still renders normally — its block overlaps the first
  column, clipped at the left edge with the existing "◄ " prefix,
  and the NOW line sits inside it.
- Forward browsing (DPAD_RIGHT) is byte-for-byte the old path,
  including its existing far-future behavior.
- The 24/7 guide has no time axis and is completely unaffected:
  no window, no program focus, nothing to clamp. Footer hints are
  unchanged ("◄► Time" is still accurate in the main guide).

## v0.1.6 — Dec 28, 2026 (real-config parsing, real Exit, resume fix)

APK: **123,819 bytes**, SHA-256
`03481c8426ce45a323f5a9fd9111c617352171ec6f2b231ad8f8ba6fa50deead`.
versionCode 7, versionName 0.1.6 (badging verified after build).

### Empty-main finding: the TV couldn't read a real config at all

Inspection for "how does a config with zero main channels and
non-empty 24/7 categories behave?" found the problem one layer
earlier: `Config.fromJson` never read the CONFIG.md format the
Windows setup app sends. It looked for `main_list`, `guide247`, and
a nested `service.xtream` object; the setup app (per CONFIG.md)
sends `main_categories` + `hidden`, `guide247_categories`, and the
Xtream login flat on the service object. So **any** real pushed
config parsed to no service and no lists: `derivedPlaylistUrl()`
came back null, `Playlist.fetchText` threw "No playlist URL", and
the TV landed on the "Couldn't load your channels" error screen.
Demo mode never exercised this path, and the setup app had only
ever been push-tested against a mock TV, so it stayed hidden until
Matthew's first real send.

- **Fix (`Config.fromJson`):** read the documented format —
  flat `host`/`username`/`password` for Xtream (nested `xtream`
  still accepted), `main_categories` with the top-level `hidden`
  map folded into each entry, and `guide247_categories` (old
  `guide247` still accepted). Legacy keys remain as fallbacks, so
  previously saved or sideloaded configs keep working.
- **Empty-main behavior itself needed no fix.** With the parse
  fixed, a zero-main / non-empty-24/7 config: `finishLoad` picks
  the first 24/7 channel, sets `mode247`, and the app starts in the
  24/7 guide playing it. Toggling (ⓘ/GUIDE) into the empty main
  guide shows the guide's existing empty state — the info panel
  reads "No channels / No channels are in this list yet." and the
  grid shows "Showing 0 of 0" — no crash, no void, and Back/ⓘ lead
  straight back out. EPG fetch/refresh keys off both lists
  (`wantedEpgIds`), so a main-less config refreshes normally.

### Long-press BACK is now a real Exit

Matthew: "not crazy about the menu to exit. I'd rather an actual
exit that kills the app." (He means the leave-with-Home model.)

- `onLongBack` (existing 650 ms machinery) no longer calls
  `goPreviousChannel`; in the guide or while watching it calls the
  new `exitApp()`: `video.stopPlayback()`, pairing server stopped,
  `finish()`, then `Process.killProcess(myPid())` + `System.exit(0)`
  — the next launch is completely fresh, cache load and all.
- Previous-channel is **not** lost: DPAD_LEFT has done it since
  v0.1.3. Short-press Back keeps the guide ↔ watching toggle.
- Footer hints updated to match: the "HOME Exit" chip is gone;
  the row now ends with BACK "Watching" (short press) and BACK
  "Hold: Exit" (long press). The ⓘ icon chip is unchanged. No
  other screen mentioned exiting via Home.

### Re-entry fix: retune on resume (the Home path)

Matthew also hit "not responsive when you try to go back in" after
leaving with Home. Audit found no `onPause`/`onResume` at all.
Keys were never blocked — `dispatchKeyEvent` lives on the activity
and works the moment it's foreground — but **VideoView loses its
surface while backgrounded and never restarts the stream**, so the
app returned to a frozen frame that looked dead.

- New `onResume`: when a channel is tuned and the state is guide
  or watching, if `video.isPlaying()` is false the current channel
  is retuned from scratch (`setVideoURI` + `start`) — covering both
  full-screen playback and the guide preview — and the guide is
  invalidated so the screen is visibly alive immediately. First
  launch is unaffected (no channel tuned yet, so it's a no-op).

### Verified

- Manual pipeline build clean end-to-end (javac, d8, aapt,
  zipalign, apksigner — house debug signer); badging confirms
  versionCode 7 / versionName 0.1.6.
- Static trace of the 24/7-only startup, toggle, Back, and refresh
  paths against the fixed parser (see above). Like every build so
  far, not run on a device here — Matthew's game room TV is the
  test.

## v0.1.7 — Dec 28, 2026 (pairing send fix: byte-exact body read, reply before apply)

Matthew's first real multi-TV send: the setup app reported "The TV
stopped answering while the setup was being sent" for the Bedroom
TV, code freshly typed, setup screen open. The TV was never the
problem — its pairing listener was.

### The bug: chars counted against a byte count

`PairingServer.handle` read the POST body into a `char[]` sized by
the Content-Length header, filling it through a UTF-8 decoding
reader. Content-Length counts **bytes**; the reader produces
**chars**. Pure ASCII made them equal, so every test passed. A real
config is not ASCII: an emoji in a category name (🎯, 🔞) is 4 bytes
but 2 chars, accented letters 2 bytes but 1 char — so the loop
waited for `(bytes − chars)` more characters that could never
arrive, blocked until the 10 s socket timeout, and the catch-all
closed the socket **with no response at all**. The PC's failed POST
was reported, correctly per its wording, as a TV that stopped
answering. The config was never parsed, let alone applied.

### The fix

- **Byte-exact reads.** Headers are read byte-wise and the body is
  read as exactly Content-Length bytes from the raw stream, decoded
  as UTF-8 only afterwards. Any characters in names survive.
- **Reply before apply.** On a code match the server records the
  acceptance, writes the `{"ok":true}` reply and flushes it, and
  only then invokes the callback that saves + reloads the config.
  Applying can no longer tear down the connection the reply is
  travelling on. (In v0.1.6 the callback ran first; it happened to
  be quick, but the ordering was wrong on principle.)
- **Confirmation support.** `/ping` now also returns
  `config_applied` and `last_send_id` — the `send_id` tag of the
  last accepted push (the setup app tags every send since this
  pass). If a reply is ever lost in transit anyway, the PC re-pings,
  matches its tag, and reports a confirmed success instead of a
  failure. Protocol updated in CONFIG.md.
- `/ping`'s version string, stale at "0.1.0" since the first build,
  now reports "0.1.7".

### Verified

- Manual pipeline build clean end-to-end (javac, d8, aapt,
  zipalign, apksigner — house debug signer); badging confirms
  versionCode 8 / versionName 0.1.7; the new `/ping` fields are
  present in the compiled dex.
- The PC side of the protocol is covered by new Go tests against
  stand-in TVs (accept-then-drop → confirmed success; drop-without-
  accepting → the genuine failure message; slow answer → clean
  success), all green. The Java read loop itself has no harness
  here — as ever, the real TVs are the test: resend to the Bedroom
  TV and it should land first try.

## v0.1.8 — Dec 28, 2026 (real-data load: streamed catalog, crash-proof pipeline)

The first real send changed everything: the Bedroom TV accepted
Matthew's real config, showed "Getting your channels ready…", and
crashed — and then crashed on every launch, because the saved config
made every startup retry the same load. Demo mode never did this.
The difference is his provider's data: tens of thousands of playlist
entries (5,000 live channels in ONE category) with the whole VOD
library mixed into the same file. This section is the audit of the
old load path, then the fix.

### Audit — how v0.1.7 loaded data, and where it died

1. **The catalog fetch held the entire playlist in memory as one
   String.** `Playlist.fetchText` → `HttpUtil.getString` read the
   full `get.php?type=m3u_plus` response into a `StringBuilder` and
   returned it whole. That file is live channels PLUS every movie
   and series episode the panel carries. An Android `String` is
   UTF-16 (~2 bytes per char) and the builder's buffer doubles as it
   grows, so a big panel's file costs several times its download
   size in heap before parsing even starts.
2. **The parse then built an object for every entry.** `Playlist.
   parse` created a `Channel` (six-plus strings) for each of those
   tens of thousands of entries, VOD included, plus a `byCategory`
   list for every category on the panel. The config's filtering
   only happened afterwards, in `GuideData.assemble` — by then the
   memory was already spent.
3. **The failure escaped the error handling — that's the crash.**
   Every loader thread (`networkLoad`, the cache thread, the
   background refresh) caught `Exception`. An `OutOfMemoryError` is
   an `Error`, not an `Exception`, so it tore through the catch,
   killed the loader thread uncaught, and took the process down.
   And because the crash happened before any cache write, the next
   launch found no cache, took the same network path, and died the
   same way — the observed crash-on-every-startup loop.
4. **The EPG was the healthy part — and never got to run.** `Epg.
   load` already streamed (XmlPullParser over the socket stream,
   gzip handled in `HttpUtil.openStream`) and retained only listed
   channels inside a time window. The photo evidence agrees the
   crash was upstream of it: the loading bar sat at its initial
   0.08 (the 0.45 bump happens only after the playlist is fetched
   AND parsed), so the app died in the catalog step.
5. **Secondary scale hazards.** `GuideData.assemble` tested
   membership with `List.contains` — with the setup app compiling
   individual picks into a "hidden" list of every unpicked channel
   (~5,000 keys) against a 5,000-channel category, one assemble was
   ~25M string comparisons. `Cache.readAll` also slurped the whole
   cached playlist into a String — the same hazard on the cache
   path.

**Likeliest crash, stated plainly:** the catalog fetch (step 1+2),
an out-of-memory in `HttpUtil.getString`/`Playlist.parse` on the
m3u_plus download, escaping the `catch (Exception)` as an Error.

### The fix

- **Xtream catalog via the player_api, streamed.** When the config
  carries Xtream credentials, the TV now fetches `get_live_
  categories` + `get_live_streams` — live-only by design, the same
  source the setup app uses — and parses both with a streaming
  `JsonReader`. Entries are retained only if their category is in
  the config; the rest are discarded as the bytes flow past.
  Ids/names/icons are read flexibly (panels send them as strings,
  numbers, or nulls), one malformed entry is skipped rather than
  fatal, and stream URLs are derived as
  `{host}/live/{user}/{pass}/{stream_id}.ts`. `get.php` is never
  downloaded.
- **M3U path streams too.** Line-by-line parse from the socket (or
  the cache file), same retain-only-configured-categories rule,
  plus the setup app's VOD URL filter (`/movie/`, `/series/`,
  .mp4/.mkv/.avi/.mov/.mpg) mirrored exactly, and channel keys now
  follow CONFIG.md precisely (tvg-id, else `"name:" +` lowercased
  name — the old parser's bare-name keys were a latent mismatch
  with the setup app's `hidden`/`channel_numbers`).
- **EPG: same streaming parser, tighter window.** Kept events are
  now bounded to now −2h … +48h (was −12h), each programme is
  individually guarded, and gzip handling is unchanged.
- **The cache stores only the filtered catalog.** After a load,
  the retained channels are written back as a small M3U; startup
  stream-parses that file. The provider's full list is never
  written to disk or read back whole again.
- **Crash-proofing.** Every loader thread and the EPG fetch now
  catch `Throwable`, so ANY failure — out-of-memory included —
  lands on the existing "Couldn't load your channels" screen (OK
  retries; long-press Info/Guide still reaches setup) instead of
  killing the process. A config that can't load therefore can't
  crash-loop: worst case it fails to the error screen every time,
  visibly, with a way back. `closeSetup` also gained a fallback so
  backing out of setup from a failed load returns to that error
  screen rather than a blank. `GuideData.assemble` membership tests
  are set-based now, and the HTTP read timeout rose to 60 s for
  slow panels. Demo mode is untouched.

### Verified

- Manual pipeline build clean; badging confirms versionCode 9 /
  versionName 0.1.8, house debug signer; the dex contains the new
  player_api loader.
- Desktop harness tests (AOSP `JsonReader` + the app's own
  classes): the M3U parser against a mixed fixture — wanted/
  unwanted categories, VOD by path and by extension, duplicate
  keys, comma-bearing names, missing tvg-ids — retained exactly
  the right channels, and a write/read round-trip through the
  cache format is lossless. The Xtream parser against a
  20,500-entry fake `get_live_streams` (1.8 MB, numeric/string/
  null id shapes): exactly the 504 wanted channels retained, the
  20,000-entry unwanted category fully discarded, correct stream
  URLs. (The harness feeds byte streams directly — this VM resets
  Java TCP, so the socket leg itself is exercised only on the TV.)
- **Only Matthew's retest can confirm the real thing:** install
  v0.1.8 on the Bedroom TV (it still holds the config that crashed
  v0.1.7 — no re-send needed) and launch. Expected: the guide comes
  up with his real channels. The Game Room TV should get v0.1.8
  too before its first send.

## v0.1.9 — Dec 28, 2026 (the built 24/7 list, honored exactly)

### The gap

The setup app's unified builder made the 24/7 list an explicit,
ordered pick list, compiled to `guide247_categories` + `hidden`.
The TV only half-listened:

1. `GuideData.assemble` merged the 24/7 guide from the categories
   without ever consulting `hidden` (only main categories applied
   it), so a channel removed from the middle of a 24/7 category
   still appeared on the TV.
2. Within the merge, channels kept playlist order, so the built
   list's drag order never reached the TV.

### The contract addition: `guide247_numbers`

CONFIG.md gains one optional field, the exact analogue of
`channel_numbers` for the main list: every 24/7 pick's channel key
→ its 1-based position in the built list, as a string. The setup
app emits it whenever there are 24/7 picks and omits it otherwise
(setup-app side of this fix; three new Go tests pin the compile,
including the shared-category case below, and the field's omission
when there are no picks).

### The fix (TV)

- `Config` parses `guide247_numbers`, and now also keeps the
  top-level `hidden` map whole (before, it was folded into the
  main entries only) so the 24/7 merge can consult it.
- `GuideData.assemble`, when `guide247_numbers` is present:
  `hidden` applies to the 24/7 categories exactly as for main —
  with one necessary exception. A channel WITH a number is a pick
  and wins over `hidden`: in a category shared by both lists,
  `hidden` holds the *main* complement, which can name a 24/7
  pick, and hiding the pick would break the list it was built
  for. The merged list is then ordered by number; channels
  without a number (or with an unparseable one — guarded, never
  fatal) keep merge order after the numbered ones. Display
  numbers are list positions, so a fully numbered list shows the
  built order exactly.
- When `guide247_numbers` is absent (every older send), the merge
  is the old code path in effect: `hidden` is not consulted and
  playlist order stands. Demo mode is untouched.
- The pairing `/ping` version string and the manifest move to
  0.1.9 / versionCode 10.

### Verified

- Manual pipeline build clean; badging confirms versionCode 10 /
  versionName 0.1.9, house debug signer. APK 123,819 bytes,
  SHA-256 `4581bbe6d6b5681c7641ac4283829f40a1f5f3a50969803222f35a9538df1d48`.
- Desktop harness (real org.json + the app's own data classes,
  configs parsed through `Config.fromJson`): eight checks, all
  passing — a legacy config merges exactly as before (hidden
  ignored, playlist order); a removed channel (hidden, no number)
  stays out; an interleaved drag order across two categories is
  honored by number, with the unpicked hidden channel dropped;
  the shared-category pick survives the main-complement `hidden`
  while the main list is unaffected; an unparseable number is
  tolerated; a duplicate key across categories still shows once,
  first occurrence winning.
- **Only Matthew's retest can confirm the real thing:** install
  v0.1.9 on the TVs and re-send from the updated setup app; a
  channel removed from the middle of a 24/7 category should now
  be gone from the TV's 24/7 guide, in the order he dragged.

## v0.1.10 — Dec 28, 2026 (playback buffering: HLS first, .ts fallback, prebuffer hold)

Matthew's first real viewing: "Little bit of buffering on streams.
24/7 streams seem worse." And the telling detail on the main
stations: it "only buffers ONCE after a few seconds on turning the
station on" — tune, plays, one stall a few seconds in, then solid.
That's the startup-buffer signature, not a throughput problem: the
app built every Xtream stream URL in the raw .ts form, which the
framework player starts on a thin initial buffer; the buffer
drains a few seconds in, the player rebuffers once to steady
state, and from there it's fine.

### The change (playback only — no UI, guide, or config changes)

- **HLS first.** The Xtream catalog now stores the .m3u8 form of
  each stream (`Config.xtreamHlsUrl`); the .ts builder stays as
  the fallback form. The framework player buffers HLS segment by
  segment, prefetched ahead of the playhead, which is exactly the
  cushion the .ts form lacks. CONFIG.md's derived-URL table says
  so now too.
- **Automatic fallback, decided before the first frame.** A tune
  is an "attempt" (`MainActivity.startAttempt`). If an HLS attempt
  errors (player error callback) or reaches no first frame —
  `MEDIA_INFO_VIDEO_RENDERING_START` — within 12 s
  (`FIRST_FRAME_TIMEOUT_MS`, the first startup timeout the app has
  had), the same tune retries once in .ts form. If that also
  errors or stalls out, the existing "Can't play this channel
  right now" panel / guide preview error shows, exactly as before.
  Errors after the first frame keep the old behavior — no mid-
  stream form swapping.
- **Session memory.** A channel that fell back is remembered by
  key (`tsPreferred`, in-memory only) and later tunes that session
  go straight to .ts — channel surfing doesn't re-pay the failed
  HLS attempt. A restart re-tries HLS first, in case the panel's
  HLS side was only having a bad night.
- **Prebuffer hold on the .ts form.** A tune that lands on .ts
  (fallback or remembered) loads the player but holds the start:
  a poll every 200 ms releases it early when the buffer reports
  ≥25% full, and in any case after 1.8 s (`PREBUFFER_MS`). The
  fill happens while the previous picture is still up, so the
  classic one-time startup stall is absorbed before the picture
  moves instead of a few seconds into the show. The first-frame
  watchdog for a .ts tune runs from the actual start, not the
  hold. HLS tunes get no hold — segment prefetch is already the
  cushion, and tune response stays instant. (Caveat: players that
  won't buffer ahead while paused simply use up the 1.8 s window
  as a short delay — no worse than today's stall, just moved.)
- **Scope guards.** The form swap only ever touches URLs that
  match this config's own Xtream live pattern
  (`Config.isXtreamLiveUrl`: host + /live/user/pass/ prefix,
  .m3u8/.ts ending) under an Xtream config. M3U-sourced channels
  keep their playlist URLs byte-for-byte, with no watchdog and no
  hold; demo streams likewise. Main and 24/7 channels share the
  one tune path, so both get the strategy. `onResume`'s retune
  goes through the same attempt path, so returning from Home also
  respects the remembered form. Cached catalogs written by v0.1.9
  (which stored .ts URLs) self-heal: the first attempt derives the
  HLS form from the stored URL.
- The pairing `/ping` version string and the manifest move to
  0.1.10 / versionCode 11.

### Limits, stated plainly

This addresses the player-side part of buffering: stream form and
startup behavior. It cannot fix buffering whose cause is the
provider's servers or the home Wi-Fi — if a channel's server
can't feed the stream steadily, no URL form will save it, and
the 24/7 channels (often the flakiest sources on a panel) may
still stutter mid-stream. What should measurably improve: the
one-stall-after-tune pattern on healthy stations, and overall
smoothness wherever the panel's HLS side is well-behaved.

### Verified

- Manual pipeline build clean; badging confirms versionCode 11 /
  versionName 0.1.10, house debug signer. APK 127,915 bytes,
  SHA-256 `7cb8be239eb446088ccb069d999f48f7fc459e63089d3f39e00aa94a09cef37d`.
- **Only Matthew's viewing can confirm the real thing:** on the
  main stations the one early stall should be gone (HLS) or
  absorbed invisibly (prebuffer hold on .ts); a channel whose
  panel has no working HLS should still come up, a few seconds
  later, via the automatic .ts fallback.

## v0.1.11 — logo legibility: navy halo behind light artwork

### The problem (Matthew's photo, Dec 28, 2026)

Logos were loading fine — the artwork itself is the issue. Many
networks ship white/light logos designed for dark backgrounds;
on the guide's light logo tiles (locked design, unchanged) they
rendered nearly invisible — AMC, TV Land and AXS TV were ghosts,
while dark artwork like [adult swim] looked perfect.

### The fix

`LogoCache.addHalo()` pre-composites each logo once, at fetch
time, before it enters the cache — so every surface that draws
from the cache (main guide rows, 24/7 guide rows, demo mode)
gets the treated bitmap with no draw-site changes:

1. The logo's own alpha silhouette is drawn through a
   PorterDuffColorFilter tinted the guide's dark navy (#0a2470,
   SRC_IN), into a bitmap 1/4 the size — the downscale is the
   blur.
2. That silhouette is drawn back up to full size with bilinear
   filtering, twice (the upscale spreads the alpha thin; the
   second pass deepens it to a readable level), centered in a
   slightly padded output bitmap.
3. The original logo is drawn on top.

Because the halo follows the alpha silhouette, transparent
padding in a source logo stays transparent — no visible
rectangle. Dark logos are essentially unchanged apart from a
faint definition edge; fully opaque logos gain a soft shadow
fringe. Any compositing failure falls back to the raw bitmap,
and failed logo loads keep the existing text fallback.

The pairing `/ping` version string and the manifest move to
0.1.11 / versionCode 12.

### Verified

- Manual pipeline build clean; badging confirms versionCode 12 /
  versionName 0.1.11, house debug signer. APK 127,915 bytes,
  SHA-256 `778be6897af91f89b2b2b51a447b0c6c13bef0448ebc8f7aa0bea4e50e697b77`.
  (`addHalo` confirmed present in the dex.)
- **Only Matthew's TV can confirm the real thing:** AMC, TV Land
  and AXS TV should now read clearly on their tiles, and dark
  logos like [adult swim] should look as they did.

## v0.1.12 — Dec 28, 2026 (regression fix: 24/7 channels not playing at all)

Matthew's report on v0.1.10: main stations play and their
buffering is fixed — but **24/7 stations are not playing at all**,
though they played (with buffering) before v0.1.10. His own
diagnosis: "Maybe HLS on those is the issue." The audit says he
was right, and found why the v0.1.10 fallback — which should have
rescued exactly this case — never fired.

### The audit: the fallback only guarded the road to the first frame

Both guides' channels are the same catalog objects carrying the
same .m3u8 URLs, and there is exactly one tune path
(`tune()` -> `startAttempt()`, used by the guide tune and every
fullscreen tune, plus the onResume retune), so the difference
was never in the plumbing — it's in what the player does with a
24/7 channel's HLS answer. v0.1.10's fallback had two holes, and
24/7 channels fall into both:

1. **Completion was swallowed by the demo-loop listener.** The
   completion listener unconditionally restarted the stream
   ("demo streams are VOD — loop them") and was never routed to
   the fallback. Panels commonly serve 24/7 channels — created
   channels the panel loops from files — as **finite VOD-style
   HLS playlists (with #EXT-X-ENDLIST)**. The attempt renders a
   frame (disarming the first-frame watchdog), reaches the end
   of the playlist, and "completes": the listener restarted it
   or start() no-opped from the completed state, leaving a
   frozen/black frame forever — no error, no watchdog, no
   fallback. A zero-length playlist completes even sooner.
2. **A first frame disarmed everything, even if playback then
   stalled dead.** The error listener only fell back while no
   frame had rendered, and the 12 s watchdog was cancelled at
   the first frame. An HLS answer that renders one frame and
   then stalls (dead segment URLs, a live-edge playlist that
   never advances) produces buffering callbacks, not an error —
   so nothing ever fired the fallback and the tune hung on that
   frame indefinitely.

Main stations' HLS is a true live playlist that keeps playing,
so neither trap springs for them — which is exactly the split
Matthew reported.

### The fix

- **Per-list attempt order.** Tunes from the 24/7 guide now try
  **.ts first** — the form those channels played in before
  v0.1.10 — prebuffer hold included, falling back to HLS only
  if .ts fails. Main-list tunes keep **HLS first** (Matthew
  confirmed it fixed their buffering). Session memory is now
  symmetric: whichever form a channel fell back TO
  (`tsPreferred` / `hlsPreferred`) leads its later tunes,
  whichever guide they come from.
- **Proven playback.** An eligible attempt is no longer trusted
  at its first frame. It is "proven" only after a 6 s prove-it
  window (`PROVE_MS`): ending the window still playing (and, if
  the player reported a stall inside it, with the position
  advancing) earns trust. Inside the window, a player error, a
  completion, or an unrecovered stall all count as an attempt
  failure and fall back to the other form; a failure on the
  second form lands on the usual error panel. After an attempt
  is proven, errors behave as before, and a completion is an
  error (a live channel never legitimately ends). Demo and M3U
  streams are untouched: no second form exists for them, a
  first frame settles them as before, and demo completions
  still loop.
- The pairing `/ping` version string and the manifest move to
  0.1.12 / versionCode 13. Everything from v0.1.11 (the logo
  halo) is unchanged.

### Verified

- Manual pipeline build clean; badging confirms versionCode 13 /
  versionName 0.1.12, house debug signer. APK 127,915 bytes,
  SHA-256 `2bd306e14588565d6f763622e8e58f9eae348a282fce8c4e288a8adad5e4f579`.
  (New fallback code — `armProveTimer`, `firstFormHls`,
  `hlsPreferred` — confirmed present in the dex.)
- **Only Matthew's TV can confirm the real thing:** 24/7
  channels should play again (starting on .ts, as they did
  before v0.1.10), and the main stations should keep their
  fixed buffering.

## v0.1.13 — Dec 28, 2026 (logos: adaptive tiles; guide gaps + time-step; number order)

Three fixes from Matthew's on-TV reports and photos of v0.1.12
(the same evening: 24/7 playback confirmed working again).

### 1. Logos still ghosting — per-logo adaptive tiles replace the halo approach

The v0.1.11 navy halo helped dark-on-light edges but white and
thin-stroke artwork (Crime+ Investigation, Wild Basin,
Curiosity's text, Discovery Turbo's outline art) still washed
out on the light tile; colored/dark logos (Destination America,
MGM+, OWN) already looked great.

Audit: logo tiles are drawn in exactly one place —
`GuideView.drawChanCell` (the banners and preview overlay draw
no channel logos) — always with the same light `Ui.LOGO_TILE`,
and `LogoCache` served one halo'd bitmap per URL with no
per-logo tile decision.

Fix: when a logo is fetched, `LogoCache.isLightArt` measures
the mean luminance of its opaque pixels (alpha >= 128) on the
raw decoded bitmap. Predominantly light artwork (mean > 178 —
white ~255, pale grays 200+, while gold measures ~170 and
saturated colors far less, so the logos that already read well
stay put) is flagged in a per-URL map exposed as
`wantsDarkTile(url)`, and `drawChanCell` renders that channel's
tile in the guide's dark navy (`Ui.LOGO_TILE_DARK`, #0a2470)
so the white art pops. Light art gets NO halo (it doesn't need
one on navy); dark/colored art keeps the light tile and the
faint v0.1.11 halo, which there is only a definition edge. The
decision is cached with the bitmap; an unmeasured or failed
logo defaults to the light tile, and demo logos flow through
the same path.

### 2. Blank patch kicked the guide to 5:00 AM — gap cells + window-anchored time steps

Matthew: "I ran into a program with a blank time patch and it
kicked the entire guide forward to 5:00 AM." Photo: a 3:30 AM
window at ~8 PM, and ch 76's row a completely empty stretch.

Audit — two mechanisms, both programme-anchored focus:

- (a) `drawBlocks` substituted a "No guide info" block only
  when a channel had NO programmes overlapping the window at
  all. Partial coverage — a hole before, between, or after
  programmes — rendered as bare grid background: no cell,
  nothing focusable. (Ch 76's visible row was the uncovered
  span before a 5:00 AM programme.)
- (b) Focus resolution leapt gaps twice over:
  `focusedProgram()` fell back to `currentOrNext` (the next
  programme, however far away), and `moveProgram` walked
  programme-to-programme while `ensureFocusVisible` dragged
  the window in 30-min steps until the target was visible.
  One Right press on a channel whose next programme started
  at 5:00 AM re-anchored the whole guide to a window
  containing 5:00 AM. The window had no step semantics of
  its own; it was a slave to programme boundaries.

Fix:

- `Epg.cells(ch, from, to)` (new, pure) returns the row as
  contiguous programme + gap cells clipped to and covering
  the window exactly (overlaps in bad data flattened).
  `drawBlocks` draws every cell: gap cells are muted blocks
  labelled "No information", take the gold focus treatment
  when focused, and OK on one tunes the channel like any
  cell. The fully-empty-window case is now just a
  full-width gap cell.
- `focusStartMs` is now a focus ANCHOR — an instant inside
  the focused cell. `focusedProgram()` returns the programme
  AT the anchor or null (gap focus; the info panel's
  existing no-info state shows). `refocusProgramAt` places
  the anchor without snapping to a programme start.
- `moveProgram` steps the WINDOW by a fixed 30 min from its
  current start; the anchor rides by the same delta and
  lands on whatever cell covers it. Clamps: forward stops
  at the last window intersecting the loaded EPG
  (floor30 of `Epg.maxStopMs()` - 1; no movement when no
  EPG is loaded), backward stops at the earliest browsable
  window (the v0.1.5 no-past rule). A programme that started
  before the window but is still running stays reachable —
  the anchor inside it resolves through `Epg.at`.

### 3. Channel numbers out of order — the main list now sorts by them

Photo: rows 51, 52, 53, **24**, 54 (Discovery Turbo carries
24 but sits between 53 and 54).

Audit: `GuideData.assemble` built `mainList` strictly in
config-entry order (per category, playlist order within) and
used `channel_numbers` only as a label lookup — the number
was stamped onto `ch.number` but never used as a sort key.
The 24/7 merge has sorted by `guide247_numbers` since
v0.1.9; the main list never got the same treatment, so any
numbering that didn't coincide with category assembly order
rendered out of sequence.

Fix: after assembly, `mainList` is stable-sorted strictly
by the parsed `channel_numbers` value; channels with no
usable number keep assembly order after the numbered ones.
Labels are exactly as assigned — only row order changes.
The 24/7 sort was re-verified by harness with every channel
numbered (see below); its code is unchanged.

### Verified

- Manual pipeline build clean; badging confirms versionCode
  14 / versionName 0.1.13, house debug signer. APK 127,915
  bytes, SHA-256
  `261869fed5e30a460c623992e6732987e7ba7b6e46853d03f6933fb9f83eedc6`.
  New code confirmed in the dex ("No information",
  "wantsDarkTile").
- Desktop harness against the real `GuideData.assemble`,
  `Config`, `Playlist`, and `Epg` classes (real org.json
  jar, android.jar stubs, no android methods called) —
  12/12 checks pass:
  - main list assembled as 51,52,53,...,24,54 comes out
    24,51,52,53,54, with unnumbered and unparseable-number
    channels after, in assembly order; labels unchanged;
  - 24/7 list with every channel numbered follows
    guide247_numbers exactly, against merge order;
  - Epg.cells: gap/programme/gap/programme/gap over a
    window, contiguous and covering it exactly; cellAt in a
    gap returns the gap; a no-data channel is one gap cell;
    a spanning programme clips to one cell; overlapping
    programmes flatten contiguously; maxStopMs is the last
    programme end (0 for an empty EPG).
- The luminance thresholds and the guide's feel are only
  confirmable on the real TV: white/outline logos should
  now sit on navy tiles, gaps should show "No information"
  and take focus, Right should step the window 30 minutes
  at a time without ever leaping, and the main guide should
  run in strict number order.
