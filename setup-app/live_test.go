package main

import (
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"strings"
	"testing"
)

// player_api fixtures, shaped the way real Xtream panels answer —
// including the messy bits: ids as numbers on some entries and strings
// on others, a null icon, and an entry with no epg_channel_id.
const apiCatsFixture = `[
  {"category_id":"1","category_name":"Locals","parent_id":0},
  {"category_id":2,"category_name":"News","parent_id":0},
  {"category_id":"3","category_name":"Classic TV","parent_id":0}
]`

const apiStreamsFixture = `[
  {"num":1,"name":"KDKA Pittsburgh","stream_type":"live","stream_id":101,
   "stream_icon":"http://img.example.com/kdka.png","epg_channel_id":"kdka.example.tv",
   "added":"1600000000","category_id":"1","custom_sid":"","tv_archive":0},
  {"num":2,"name":"WTAE Pittsburgh","stream_type":"live","stream_id":"102",
   "stream_icon":"","epg_channel_id":"wtae.example.tv",
   "added":"1600000000","category_id":1,"custom_sid":"","tv_archive":0},
  {"num":3,"name":"World News Now","stream_type":"live","stream_id":201,
   "stream_icon":null,"epg_channel_id":"",
   "added":"1600000000","category_id":"2","custom_sid":"","tv_archive":0},
  {"num":4,"name":"KDKA Pittsburgh","stream_type":"live","stream_id":101,
   "stream_icon":"http://img.example.com/kdka.png","epg_channel_id":"kdka.example.tv",
   "added":"1600000000","category_id":"1","custom_sid":"","tv_archive":0},
  {"num":5,"name":"Western Roundup","stream_type":"live","stream_id":402,
   "stream_icon":"http://img.example.com/western.png","epg_channel_id":"western.example.tv",
   "added":"1600000000","category_id":"3","custom_sid":"","tv_archive":0}
]`

func loadAPIFixture(t *testing.T) *Playlist {
	t.Helper()
	pl, err := parseXtreamLive("http://line.example.com:8080", "user", "pass",
		[]byte(apiCatsFixture), []byte(apiStreamsFixture))
	if err != nil {
		t.Fatal(err)
	}
	return pl
}

func TestParseXtreamLive(t *testing.T) {
	pl := loadAPIFixture(t)
	// 5 streams in, one exact duplicate dropped.
	if len(pl.Channels) != 4 {
		t.Fatalf("want 4 channels, got %d: %+v", len(pl.Channels), pl.Channels)
	}
	cats := pl.Categories()
	want := []string{"Locals", "News", "Classic TV"}
	if strings.Join(cats, "|") != strings.Join(want, "|") {
		t.Errorf("categories = %v, want %v", cats, want)
	}
	kdka := pl.Channels[0]
	if kdka.Key != "kdka.example.tv" || kdka.TvgID != "kdka.example.tv" ||
		kdka.Name != "KDKA Pittsburgh" || kdka.Category != "Locals" ||
		kdka.Logo != "http://img.example.com/kdka.png" || kdka.StreamID != "101" {
		t.Errorf("kdka parsed wrong: %+v", kdka)
	}
	// The stream address is built the way the playlist itself carries it.
	if kdka.URL != "http://line.example.com:8080/live/user/pass/101.ts" {
		t.Errorf("kdka URL = %q", kdka.URL)
	}
	// Entry with no icon keeps an empty logo; numeric category_id maps.
	wtae := pl.Channels[1]
	if wtae.Logo != "" || wtae.Category != "Locals" || wtae.StreamID != "102" {
		t.Errorf("wtae parsed wrong: %+v", wtae)
	}
	// No epg_channel_id -> CONFIG.md name-key fallback; null icon -> "".
	news := pl.ChannelsIn("News")
	if len(news) != 1 || news[0].Key != "name:world news now" || news[0].Logo != "" {
		t.Errorf("name-key fallback wrong: %+v", news)
	}
	if pl.Skipped != 0 {
		t.Errorf("API loads never skip; Skipped = %d", pl.Skipped)
	}
}

// TestBuildConfigFromAPI checks a config built from player_api-shaped
// data against the CONFIG.md contract, the same way
// TestBuildConfigMatchesContract does for playlist-shaped data.
func TestBuildConfigFromAPI(t *testing.T) {
	pl := loadAPIFixture(t)
	s := newSettings()
	s.ServiceType = "xtream"
	s.Host = "http://line.example.com:8080/"
	s.Username = "user"
	s.Password = "pass"
	s.Catalog = pl.Channels
	// Kelly's list: both Locals, then the Classic TV channel.
	s.KellyPicks = picksOf(
		pl.ChannelsIn("Locals")[0],
		pl.ChannelsIn("Locals")[1],
		pl.ChannelsIn("Classic TV")[0],
	)
	// The 24/7 list: the Classic TV channel, picked.
	s.Guide247Picks = picksOf(pl.ChannelsIn("Classic TV")...)
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	raw, _ := json.Marshal(cfg)
	var m map[string]any
	if err := json.Unmarshal(raw, &m); err != nil {
		t.Fatal(err)
	}
	if m["version"] != float64(1) {
		t.Errorf("version = %v, want 1", m["version"])
	}
	svc, _ := m["service"].(map[string]any)
	if svc["type"] != "xtream" || svc["host"] != "http://line.example.com:8080" ||
		svc["username"] != "user" || svc["password"] != "pass" || svc["epg_url"] != "" ||
		len(svc) != 5 {
		t.Errorf("service block wrong: %v", svc)
	}
	mc, _ := m["main_categories"].([]any)
	if len(mc) != 2 || mc[0] != "Locals" || mc[1] != "Classic TV" {
		t.Errorf("main_categories = %v, want [Locals Classic TV]", mc)
	}
	// Both main categories were picked whole, so nothing is hidden.
	if _, bad := m["hidden"]; bad {
		t.Errorf("hidden should be omitted when every main channel is picked: %v", m["hidden"])
	}
	nums, _ := m["channel_numbers"].(map[string]any)
	if nums["kdka.example.tv"] != "1" || nums["wtae.example.tv"] != "2" ||
		nums["western.example.tv"] != "3" || len(nums) != 3 {
		t.Errorf("channel_numbers = %v, want positional kdka:1 wtae:2 western:3", nums)
	}
}

const mixedPlaylist = `#EXTM3U url-tvg="http://line.example.com:8080/xmltv.php?username=user&password=pass"
#EXTINF:-1 tvg-id="kdka.example.tv" tvg-logo="" group-title="Locals",KDKA Pittsburgh
http://line.example.com:8080/live/user/pass/101.ts
#EXTINF:-1 tvg-id="film.example.tv" tvg-logo="" group-title="Movies",A Big Movie
http://line.example.com:8080/movie/user/pass/555.mp4
#EXTINF:-1 tvg-id="show.example.tv" tvg-logo="" group-title="Series",A Show S01E01
http://line.example.com:8080/series/user/pass/777.mkv
#EXTINF:-1 tvg-id="news.example.tv" tvg-logo="" group-title="News",World News Now
http://line.example.com:8080/live/user/pass/201.m3u8
#EXTINF:-1 tvg-id="sneaky.example.tv" tvg-logo="" group-title="Movies",A Movie Wearing A TS Suit
http://line.example.com:8080/movie/user/pass/999.ts
#EXTINF:-1 tvg-id="upper.example.tv" tvg-logo="" group-title="Movies",Uppercase Film
http://line.example.com:8080/live/user/pass/100.MP4
#EXTINF:-1 tvg-id="plain.example.tv" tvg-logo="" group-title="News",Plain Live
http://line.example.com:8080/live/user/pass/202
`

func TestM3UVODFilter(t *testing.T) {
	pl := parseM3U(mixedPlaylist)
	// Kept: the .ts live channel, the .m3u8 live channel, the
	// extensionless live channel. Left out: /movie/ .mp4, /series/ .mkv,
	// /movie/ .ts (path rule beats extension), uppercase .MP4.
	if len(pl.Channels) != 3 {
		t.Fatalf("want 3 live channels kept, got %d: %+v", len(pl.Channels), pl.Channels)
	}
	if pl.Skipped != 4 {
		t.Errorf("want 4 movies/shows left out, got %d", pl.Skipped)
	}
	cats := pl.Categories()
	if strings.Join(cats, "|") != "Locals|News" {
		t.Errorf("categories = %v, want [Locals News] (Movies and Series must be gone)", cats)
	}
	for _, ch := range pl.Channels {
		if isVODURL(ch.URL) {
			t.Errorf("VOD entry survived the filter: %+v", ch)
		}
	}
}

func TestLoadSummary(t *testing.T) {
	// Playlist-link mode reports what was left out, in plain words.
	pl := parseM3U(mixedPlaylist)
	s := newSettings()
	s.ServiceType = "m3u"
	got := loadSummary(s, pl)
	want := "Loaded 3 channels in 2 categories — left out 4 movies and shows."
	if got != want {
		t.Errorf("m3u summary = %q, want %q", got, want)
	}
	// Xtream mode reports live counts only.
	pl2 := loadAPIFixture(t)
	s2 := newSettings()
	got2 := loadSummary(s2, pl2)
	want2 := "Loaded 4 live channels in 3 categories."
	if got2 != want2 {
		t.Errorf("xtream summary = %q, want %q", got2, want2)
	}
}

// startMockTVOn listens on a specific port (the end-to-end smoke test
// pushes to the real Kelly Vision port, 8848).
func startMockTVOn(t *testing.T, code string, port int) *mockTV {
	t.Helper()
	m := &mockTV{code: code}
	ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", port))
	if err != nil {
		t.Skipf("port %d unavailable: %v", port, err)
	}
	m.ln = ln
	m.port = port
	go http.Serve(ln, m.handler())
	t.Cleanup(func() { ln.Close() })
	return m
}

// TestEndToEndLiveSmoke is the full chain: a local server answers the
// player_api -> fetchPlaylist loads live channels -> BuildConfig builds
// the contract config -> PushConfig sends it to a mock TV on port 8848.
func TestEndToEndLiveSmoke(t *testing.T) {
	apiMux := http.NewServeMux()
	apiMux.HandleFunc("/player_api.php", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		switch r.URL.Query().Get("action") {
		case "get_live_categories":
			w.Write([]byte(apiCatsFixture))
		case "get_live_streams":
			w.Write([]byte(apiStreamsFixture))
		default:
			w.Write([]byte(`{}`))
		}
	})
	apiLn, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer apiLn.Close()
	go http.Serve(apiLn, apiMux)

	s := newSettings()
	s.ServiceType = "xtream"
	s.Host = "http://" + apiLn.Addr().String()
	s.Username = "user"
	s.Password = "pass"

	pl, err := fetchPlaylist(s)
	if err != nil {
		t.Fatalf("load failed: %v", err)
	}
	if len(pl.Channels) != 4 {
		t.Fatalf("want 4 live channels from the API, got %d", len(pl.Channels))
	}
	s.Catalog = pl.Channels
	// Kelly's list built from a picked list: the two Locals channels.
	s.KellyPicks = picksOf(pl.ChannelsIn("Locals")...)
	// The 24/7 list: the Classic TV channel, picked.
	s.Guide247Picks = picksOf(pl.ChannelsIn("Classic TV")...)

	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatalf("config failed: %v", err)
	}

	tv := startMockTVOn(t, "482910", tvPort)
	if _, err := PushConfig("127.0.0.1", "482 910", cfg); err != nil {
		t.Fatalf("push failed: %v", err)
	}
	sent, ok := tv.got["config"].(map[string]any)
	if !ok {
		t.Fatalf("mock TV got no config envelope: %v", tv.got)
	}
	svc, _ := sent["service"].(map[string]any)
	if svc["type"] != "xtream" || svc["host"] != s.Host {
		t.Errorf("sent service block wrong: %v", svc)
	}
	mc, _ := sent["main_categories"].([]any)
	if len(mc) != 1 || mc[0] != "Locals" {
		t.Errorf("sent main_categories = %v", mc)
	}
	g, _ := sent["guide247_categories"].([]any)
	if len(g) != 1 || g[0] != "Classic TV" {
		t.Errorf("sent guide247_categories = %v, want [Classic TV]", g)
	}
	nums, _ := sent["channel_numbers"].(map[string]any)
	if nums["kdka.example.tv"] != "1" || nums["wtae.example.tv"] != "2" || len(nums) != 2 {
		t.Errorf("sent channel_numbers = %v, want positional kdka:1 wtae:2", nums)
	}
}
