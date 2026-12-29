# Kelly Vision — Config Format

The Windows companion app (phase 2) produces one JSON config object and
pushes it to the TV. The TV app (`com.muse.kellyvision`, v0.1.0) consumes
exactly this format. Nothing else about the service is hard-coded in the
app — the config carries the service login, and the app derives everything
else.

## How the config gets to the TV (pairing protocol)

The TV shows the setup screen when it has no config, and later only via
long-pressing the remote's Info (ⓘ) button — long-pressing the Guide
button (the TV-icon key) works too — there is no other path to it, by
design. (The remote's MENU key belongs to the TV system and never
reaches the app; on Matthew's TCL the Guide key doesn't reach the app
as a toggle either, which is why Info is the primary path.)

While the setup screen is showing, the TV runs an HTTP listener:

- **Port:** `8848` (LAN only; the TV shows its own LAN IP on screen)
- **`GET /ping`** → `{"ok":true,"app":"kelly-vision","version":"0.1.9","config_applied":false,"last_send_id":""}`
  (use this to confirm you found the right device). Since v0.1.7 the
  reply also reports whether this setup session has accepted a config
  (`config_applied`) and the `send_id` of the last accepted push
  (`last_send_id`) — see below.
- **`POST /config`** with a JSON body:

```json
{
  "pairing_code": "123456",
  "send_id": "9f2ac41b77e04d03",
  "config": { ...the config object below... }
}
```

`pairing_code` is the 6-digit code on the TV screen (shown spaced, e.g.
`482 910` — send it unspaced). `send_id` is an optional per-send token
the PC generates (hex); the TV remembers the last one it accepted.
On a match the TV replies `{"ok":true}` **first** — the reply is on
the wire before the config is applied — then saves the config, shows
"Setup received!", and loads it. On a wrong code it replies HTTP 403
`{"ok":false,"error":"bad_code_or_config"}` and keeps waiting. A new
push **replaces** the saved config wholesale.

If the POST connection drops before the PC reads the reply, the send
may still have landed. The PC then re-pings: a `last_send_id` equal to
the token it just sent means the TV has the setup, and the PC reports
success instead of a failure.

## The config object

```json
{
  "version": 1,
  "service": {
    "type": "xtream",
    "host": "http://line.example.com:8080",
    "username": "USER",
    "password": "PASS",
    "epg_url": ""
  },
  "main_categories": ["Locals", "News", "Movies", "Home", "Sports"],
  "guide247_categories": ["Classic TV", "Western Channel", "Sitcoms 24/7"],
  "hidden": {
    "Movies": ["hbo.example.tv"]
  },
  "channel_numbers": {
    "kdka.example.tv": "2",
    "wtae.example.tv": "4"
  },
  "guide247_numbers": {
    "classic.example.tv": "1",
    "western.example.tv": "2"
  },
  "category_labels": {
    "USA Locals": "Locals"
  }
}
```

### `version` (number, required)

Always `1` for now. Reserved for future format changes.

### `service` (object, required)

**`type: "xtream"` — the primary service type.** Matthew's real service
is Xtream Codes. The config carries only the login; the app derives the
endpoints itself:

| Derived value | URL |
|---|---|
| Catalog (v0.1.8+) | `{host}/player_api.php?username={username}&password={password}&action=get_live_categories` and `…&action=get_live_streams` |
| Stream URL | `{host}/live/{username}/{password}/{stream_id}.m3u8` first (HLS — the player buffers it segment-wise and it plays smoother); if that form won't start, playback falls back to `{host}/live/{username}/{password}/{stream_id}.ts` automatically (v0.1.10+) |
| EPG | `{host}/xmltv.php?username={username}&password={password}` |

(Since v0.1.8 the TV no longer downloads the `get.php` m3u_plus file:
it mixes the provider's whole VOD library in with the live channels
and was too big to load safely. The player_api answers are live-only,
and the TV streams them, keeping only the configured categories —
the same source the setup app uses.)

- `host` — scheme + host (+ port if any), **no trailing path**, e.g.
  `http://line.example.com:8080`. A trailing slash is trimmed by the app.
- `username`, `password` — the Xtream login. They live only in this
  config on the PC and on the TV; they are never sent anywhere else.
- `epg_url` — optional override. Leave empty/absent to use the derived
  XMLTV URL. If set, it wins over the derived one.

**`type: "m3u"` — the secondary type**, for a plain playlist URL:

- `m3u_url` — full URL of an M3U/M3U-Plus playlist.
- `epg_url` — optional. If absent, the app uses the `url-tvg` /
  `x-tvg-url` attribute from the playlist header if the playlist
  provides one; otherwise the guide runs without EPG ("No guide info").

### `main_categories` (array of strings, required)

Playlist category names (`group-title` in the M3U), **in the order the
guide should show them**. Only channels in these categories appear in
the main TV guide; everything else in the playlist is ignored. Within a
category, channels keep playlist order (minus hidden ones).

### `guide247_categories` (array of strings, optional)

Categories merged into the 24/7 guide, in order. Duplicate channels
(same channel key) are shown once — first occurrence wins. How the
merged list is filtered and ordered depends on `guide247_numbers`:

- **Without `guide247_numbers`** (older sends): the categories merge
  as-is — `hidden` is not consulted and channels keep playlist
  order. Display numbers are 1, 2, 3… in merged order automatically;
  `channel_numbers` does not apply to them.
- **With `guide247_numbers`**: the built 24/7 list is honored
  exactly — see that field, and `hidden`, below.

### `hidden` (object, optional)

Map of category name → array of channel keys to leave out of that
category in the main guide. See "Channel keys" below.

When the config also carries `guide247_numbers`, `hidden` applies
to the 24/7 categories the same way — **except** that a channel
with a `guide247_numbers` entry is a 24/7 pick and is never hidden
from the 24/7 guide. That exception matters for a category shared
by both lists: its `hidden` entry is the *main* list's complement,
which can name a channel the 24/7 list picked, and the pick wins.

### `channel_numbers` (object, optional)

Map of channel key → display number (a string, so `"2"`, `"21"`,
`"505"` all work). Channels without an entry are auto-numbered: the app
walks the main list in order and assigns the next free integer starting
from 1 (entries in this map are skipped over, never reused). Locals
should get their real over-the-air numbers here.

### `guide247_numbers` (object, optional)

The 24/7 analogue of `channel_numbers`: map of channel key → its
1-based position (a string) in the built 24/7 list — the order the
setup app's user arranged. The companion app emits an entry for
every 24/7 pick and omits the field when there are no 24/7 picks.

When present, the TV orders the merged 24/7 guide by these numbers
(channels without an entry keep merged playlist order after the
numbered ones) and applies `hidden` to the 24/7 categories as
described there. Display numbers in the 24/7 guide are still the
list positions, so a fully numbered list shows exactly the built
order. When absent, the 24/7 guide behaves exactly as it did before
the field existed.

### `category_labels` (object, optional)

Map of playlist category name → the friendlier label shown as the
sub-line under the channel name in the guide. Without an entry, the
playlist category name itself is shown.

## Channel keys

A channel's key is:

- its **`tvg-id`** from the playlist, when present (e.g.
  `kdka.example.tv`) — this is also how EPG programmes are matched to
  channels;
- otherwise **`"name:" + the lowercased channel name`** (e.g.
  `name:kdka pittsburgh`).

Use these keys in `hidden` and `channel_numbers`. Xtream `m3u_plus`
playlists normally carry a `tvg-id` for every channel.

## Data behavior on the TV (for reference)

- **Cache-first:** at startup the app loads the last cached catalog +
  EPG from disk immediately (keyed to this config), then refreshes in
  the background and swaps fresh data in without restarting the playing
  channel or moving guide focus. The cache holds only the filtered
  catalog (the configured categories), never the provider's full list.
- **Refresh:** every 6 hours while the app runs, and immediately after a
  config push. A failed fetch keeps the cache — Kelly never sees an
  error screen for a refresh.
- **Loading is streamed and bounded (v0.1.8+):** the catalog and the
  XMLTV file are parsed as they download and filtered on the way in —
  only channels in `main_categories` + `guide247_categories` are kept,
  and only EPG events from 2 hours ago to 48 hours ahead. Nothing is
  ever held whole in memory, and any load failure (including running
  out of memory) lands on a plain "Couldn't load your channels" screen
  with a retry — never a crash.
- Logos come from the playlist (`tvg-logo` / Xtream stream icons) and
  are cached on the TV.

## Testing without the companion app

A config can also be sideloaded as a file — used only when no paired
config has been saved yet:

```
adb push kelly-config.json /sdcard/Android/data/com.muse.kellyvision/files/kelly-vision-config.json
```

(The file's contents are the config object itself, not the pairing
envelope.) Once a config has been paired, the paired config wins and
this file is ignored.
