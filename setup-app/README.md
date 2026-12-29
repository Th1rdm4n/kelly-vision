# Kelly Vision Setup (Windows .exe, Go + embedded HTML)

Same recipe as the AD5X Profile Maker: a Go binary that embeds one HTML
page, serves it on 127.0.0.1, and opens it in the default browser. All
contract logic (M3U parsing, config building per ../CONFIG.md, the TV
pairing push to port 8848) lives in Go so it is covered by headless tests.

Build:
```
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 ~/workspace/tools/go/bin/go build -ldflags="-s -w" -o ../Kelly-Vision-Setup.exe .
```

Test:
```
~/workspace/tools/go/bin/go test ./...
```
Tests: sample-playlist parsing (sample.m3u), config generation checked
field-by-field against CONFIG.md, settings save/load roundtrip, and the
push client against a mock TV (right code, wrong code, no TV).

Files:
- main.go — local web server + /api/state, /api/load, /api/push, /api/config
- index.html — the whole UI (embedded)
- m3u.go — M3U/M3U-Plus parser (VOD entries filtered out), channel keys per CONFIG.md
- config.go — BuildConfig: settings -> exact TV config object
- fetch.go — load dispatch + plain-word load summary (per-mode fetch below)
- xtream.go — Xtream player_api client: get_live_categories + get_live_streams (live only)
- push.go — GET /ping check + POST /config pairing envelope
- settings.go — settings struct + Kelly-Vision-Setup-settings.json persistence

Settings live next to the exe (fallback: home folder) and include the
Xtream password in plain text — see ../SETUP_APP_NOTES.md.
