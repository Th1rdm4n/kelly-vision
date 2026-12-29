# Kelly Vision

An Android TV IPTV player that works like a 2000s cable box — because it
was designed for someone who finds modern streaming apps (and
TiviMate-class players) too complicated. Navy-and-gold electronic
program guide, five channels to a page, a two-hour window, big type,
and a remote that only needs D-pad / OK / Back / Channel / Volume.
All setup is hidden from the viewer and done from a Windows PC instead.

Two pieces:

- **Kelly Vision** (the TV app) — the guide and player. It knows nothing
  about your service until the companion app tells it.
- **Kelly Vision Setup** (Windows companion) — holds the service login,
  lets you curate which playlist categories and channels make the list,
  assign channel numbers, build the separate 24/7 channel list, and
  pushes the finished setup to each TV over your home Wi-Fi.

## The TV app

- **Main guide** — 2000s cable set-top styling (navy `#0a2470`, gold
  `#ffd94d`): 5 channels per page, 2-hour window, live preview window,
  info panel, genre-colored program cells, red NOW line. Channel logos
  sit on light tiles; logos that are mostly white artwork are measured
  at load and get a navy tile instead, so they stay readable.
- **24/7 guide** — a second guide (same skin, no time grid) for
  always-on channels, merged from as many playlist categories as you
  pick, duplicates shown once. Toggled with the remote's **Info (ⓘ)**
  button (on TCL Google TV sets the Menu key belongs to the TV system
  and never reaches apps).
- **Watching** — classic channel-change banner (channel, program,
  progress bar, what's next) plus a browse banner: arrow keys browse
  other channels, OK commits. Back toggles guide ↔ watching; Left goes
  to the previous channel; hold Back to really exit.
- **Playback** — Xtream channels try the HLS (`.m3u8`) form first and
  fall back to the raw `.ts` stream automatically; 24/7 channels go
  raw-first (many providers serve them as finite playlists that break
  HLS players). A short prebuffer hold on raw streams absorbs the
  classic one-stall-right-after-tuning. No pause/timeshift — by design.
- **Data** — cache-first: the last catalog + EPG load instantly at
  startup, refresh in the background every 6 hours and after every
  setup push. Catalog and XMLTV are streamed and filtered on the way
  in (only your configured categories are kept, EPG bounded to
  −2 h…+48 h), so even a provider with tens of thousands of channels
  and a full VOD library can't blow up the TV's memory. Any load
  failure lands on a plain error screen — never a crash loop.
- **Demo mode** — with no setup received, the app runs on 18 built-in
  demo channels with public test streams.

## How setup works (pairing)

The TV never sees a keyboard and the config is far too big for a QR
code, so the handoff runs the other way:

1. The TV's setup screen (long-press **Info** to reach it after the
   first run) shows its LAN address and a **6-digit pairing code**.
2. In Kelly Vision Setup on the PC, add the TV by address, type the
   code, and send. The TV confirms receipt, saves the config, and
   loads it. The PC remembers every TV, so later changes can be pushed
   to any or all of them.
3. The exact wire format and pairing protocol are specified in
   [`CONFIG.md`](CONFIG.md).

## Kelly Vision Setup (Windows)

- Single `.exe` (Go, embedded web UI on 127.0.0.1 — same recipe as the
  AD5X Profile Maker). No installer.
- Imports your service **live-only** via the Xtream `player_api`
  (`get_live_categories` / `get_live_streams`) — the `get.php` playlist
  file mixes the whole VOD library in, so it's never used. Plain M3U
  URLs also work (VOD entries are filtered out).
- One two-pane builder for both lists: expandable categories on the
  left, your built list on the right with drag-to-reorder and
  positional channel numbers. Search across categories and channels;
  big categories render in chunks with a Show-all button.
- Kelly's list is hand-ordered. The 24/7 list **defaults to A–Z**
  (with a "Use my order" switch) and has a Clear-all button.
- Settings live in `Kelly-Vision-Setup-settings.json` next to the exe.
  Your service password exists only in that file, on your PC — it is
  sent only to your provider and to your TVs on your home network.
  See [`SETUP_APP_NOTES.md`](SETUP_APP_NOTES.md).

## Setup

1. **Install** `Kelly-Vision.apk` from Releases on each Android TV
   (sideload; allow installs from unknown sources). It opens in demo
   mode.
2. **Run** `Kelly-Vision-Setup.exe` on your Windows PC, enter your
   Xtream login (or an M3U URL), and build your lists.
3. **Pair** each TV: long-press Info on the TV remote to open its
   setup screen, add the TV in the PC app with the on-screen code,
   and send.

## Building

TV app — framework-only Java, programmatic views, no AndroidX, no
Gradle. Manual build-tools pipeline:

```sh
./build.sh   # aapt -> javac -> d8 (min-api 24) -> zipalign -> apksigner
```

Requires Android SDK build-tools 34 + platform android-34 and a debug
keystore at `~/.android/debug.keystore`. See `BUILD_NOTES.md` for the
full design and bug history.

Setup app — Go 1.23+, standard library only:

```sh
cd setup-app
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -ldflags="-s -w" -o ../Kelly-Vision-Setup.exe .
go test ./...   # config contract, M3U/Xtream parsing, settings roundtrip, mock-TV push
```

## Status

**v0.1.13** — running on real channels in the bedroom and the game
room, and approved by Kelly herself. Streamed catalog loading (no
more whole-playlist OOM), HLS-first playback with per-list fallback,
adaptive logo tiles, guide gaps rendered as focusable "No information"
cells, and the main guide sorted strictly by the assigned channel
numbers.

## License

MIT — see `LICENSE`. No third-party libraries: the TV app is Android
framework only, and the setup app is Go standard library only. Demo
mode streams are public test streams (Mux, Apple, Unified Streaming).
