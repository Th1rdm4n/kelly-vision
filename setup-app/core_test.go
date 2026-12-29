package main

import (
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func loadSample(t *testing.T) *Playlist {
	t.Helper()
	data, err := os.ReadFile("sample.m3u")
	if err != nil {
		t.Fatal(err)
	}
	return parseM3U(string(data))
}

func TestParseSample(t *testing.T) {
	pl := loadSample(t)
	if len(pl.Channels) != 7 {
		t.Fatalf("want 7 channels, got %d", len(pl.Channels))
	}
	if !strings.HasPrefix(pl.EPGURL, "http://line.example.com:8080/xmltv.php") {
		t.Errorf("EPG URL not captured from header: %q", pl.EPGURL)
	}
	cats := pl.Categories()
	want := []string{"Locals", "News", "Movies", "Classic TV"}
	if strings.Join(cats, "|") != strings.Join(want, "|") {
		t.Errorf("categories = %v, want %v", cats, want)
	}
	kdka := pl.Channels[0]
	if kdka.Key != "kdka.example.tv" || kdka.TvgID != "kdka.example.tv" ||
		kdka.Name != "KDKA Pittsburgh" || kdka.Category != "Locals" ||
		kdka.Logo != "http://img.example.com/kdka.png" || kdka.StreamID != "101" {
		t.Errorf("kdka parsed wrong: %+v", kdka)
	}
	// Channel without a tvg-id falls back to the name key (CONFIG.md).
	news := pl.ChannelsIn("News")
	if len(news) != 1 || news[0].Key != "name:world news now" {
		t.Errorf("name-key fallback wrong: %+v", news)
	}
	if got := len(pl.ChannelsIn("Classic TV")); got != 2 {
		t.Errorf("Classic TV should have 2 channels, got %d", got)
	}
}

// picksOf builds a pick list from catalog channels, in the order given.
func picksOf(channels ...Channel) []Pick {
	out := []Pick{}
	for _, ch := range channels {
		out = append(out, Pick{StreamID: ch.StreamID, Key: ch.Key, Category: ch.Category})
	}
	return out
}

func sampleSettings(t *testing.T) *Settings {
	t.Helper()
	pl := loadSample(t)
	s := newSettings()
	s.ServiceType = "xtream"
	s.Host = "http://line.example.com:8080/"
	s.Username = "user"
	s.Password = "pass"
	s.Catalog = pl.Channels
	// Kelly's list: both Locals, then HBO from Movies (AMC left out).
	s.KellyPicks = picksOf(
		pl.ChannelsIn("Locals")[0],
		pl.ChannelsIn("Locals")[1],
		pl.ChannelsIn("Movies")[0],
	)
	// The 24/7 list: the whole Classic TV category, picked.
	s.Guide247Picks = picksOf(pl.ChannelsIn("Classic TV")...)
	return s
}

// TestBuildConfigMatchesContract checks the generated config field by
// field against CONFIG.md.
func TestBuildConfigMatchesContract(t *testing.T) {
	cfg, err := BuildConfig(sampleSettings(t))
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
	svc, ok := m["service"].(map[string]any)
	if !ok {
		t.Fatalf("service missing: %v", m)
	}
	if svc["type"] != "xtream" || svc["host"] != "http://line.example.com:8080" ||
		svc["username"] != "user" || svc["password"] != "pass" || svc["epg_url"] != "" {
		t.Errorf("service block wrong (host must lose its trailing slash): %v", svc)
	}
	if len(svc) != 5 {
		t.Errorf("xtream service should have exactly 5 fields, got %v", svc)
	}
	mc, _ := m["main_categories"].([]any)
	if len(mc) != 2 || mc[0] != "Locals" || mc[1] != "Movies" {
		t.Errorf("main_categories = %v, want [Locals Movies]", mc)
	}
	g, _ := m["guide247_categories"].([]any)
	if len(g) != 1 || g[0] != "Classic TV" {
		t.Errorf("guide247_categories = %v, want [Classic TV]", g)
	}
	// Hidden is the complement of the picks: in Movies only AMC was
	// left unpicked, and Locals was picked whole so it has no entry.
	hidden, _ := m["hidden"].(map[string]any)
	hm, _ := hidden["Movies"].([]any)
	if len(hm) != 1 || hm[0] != "amc.example.tv" {
		t.Errorf("hidden = %v, want Movies:[amc.example.tv]", hidden)
	}
	if _, bad := hidden["Locals"]; bad {
		t.Errorf("fully picked categories need no hidden entry: %v", hidden)
	}
	// Numbers are purely positional: 1, 2, 3 in pick order, for every
	// picked channel and nothing else.
	nums, _ := m["channel_numbers"].(map[string]any)
	if nums["kdka.example.tv"] != "1" || nums["wtae.example.tv"] != "2" ||
		nums["hbo.example.tv"] != "3" || len(nums) != 3 {
		t.Errorf("channel_numbers = %v, want kdka:1 wtae:2 hbo:3", nums)
	}
	if _, bad := m["category_labels"]; bad {
		t.Errorf("category_labels should be omitted when unused")
	}
}

// TestBuildConfigFromPicksOrder checks that a hand-arranged picked
// list drives the config: main_categories follow the order categories
// first appear in the picks, and every number is the pick's position.
func TestBuildConfigFromPicksOrder(t *testing.T) {
	pl := loadSample(t)
	s := sampleSettings(t)
	// An interleaved order: a Movies channel first, then a Local,
	// then the other Movies channel.
	s.KellyPicks = picksOf(
		pl.ChannelsIn("Movies")[0], // HBO East
		pl.ChannelsIn("Locals")[0], // KDKA
		pl.ChannelsIn("Movies")[1], // AMC
	)
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if got := strings.Join(cfg.MainCategories, "|"); got != "Movies|Locals" {
		t.Errorf("main_categories = %v, want [Movies Locals] (first-appearance order)", cfg.MainCategories)
	}
	wantNums := map[string]string{
		"hbo.example.tv":  "1",
		"kdka.example.tv": "2",
		"amc.example.tv":  "3",
	}
	if len(cfg.ChannelNumbers) != len(wantNums) {
		t.Errorf("channel_numbers = %v, want %v", cfg.ChannelNumbers, wantNums)
	}
	for k, v := range wantNums {
		if cfg.ChannelNumbers[k] != v {
			t.Errorf("channel_numbers[%s] = %q, want %q (positional)", k, cfg.ChannelNumbers[k], v)
		}
	}
	// Movies was picked whole -> no hidden entry. Locals has WTAE
	// unpicked -> it alone is hidden there.
	if _, bad := cfg.Hidden["Movies"]; bad {
		t.Errorf("Movies picked whole, hidden should not list it: %v", cfg.Hidden)
	}
	if got := cfg.Hidden["Locals"]; len(got) != 1 || got[0] != "wtae.example.tv" {
		t.Errorf("hidden[Locals] = %v, want [wtae.example.tv]", got)
	}
}

func TestBuildConfigM3U(t *testing.T) {
	s := sampleSettings(t)
	s.ServiceType = "m3u"
	s.M3UUrl = "http://example.com/list.m3u"
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if cfg.Service["type"] != "m3u" || cfg.Service["m3u_url"] != "http://example.com/list.m3u" {
		t.Errorf("m3u service block wrong: %v", cfg.Service)
	}
	if _, present := cfg.Service["epg_url"]; present {
		t.Errorf("m3u service should omit epg_url when no override is set")
	}
}

func TestBuildConfigErrors(t *testing.T) {
	s := newSettings()
	if _, err := BuildConfig(s); err == nil {
		t.Error("empty settings should not build a config")
	}
	// Both lists empty (no picks in either) is the one blocked case,
	// with the plain-word message.
	s2 := sampleSettings(t)
	s2.KellyPicks = nil
	s2.Guide247Picks = nil
	_, err := BuildConfig(s2)
	if err == nil {
		t.Fatal("a setup with neither list filled should not build a config")
	}
	want := "Nothing to send yet — add channels to Kelly's list or to the 24/7 list."
	if err.Error() != want {
		t.Errorf("both-empty error = %q, want %q", err.Error(), want)
	}
}

// TestBuildConfig247Only checks Matthew's case: nothing picked for
// Kelly's list, only 24/7 channels picked. That is a complete setup
// and must build a valid contract config — main_categories present as
// an empty array, the 24/7 categories listed, and no hidden or
// channel_numbers blocks (the picked 24/7 category is picked whole,
// so it has no unpicked complement to hide, and channel numbers are
// meaningless without main picks).
func TestBuildConfig247Only(t *testing.T) {
	s := sampleSettings(t)
	s.KellyPicks = nil
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatalf("24/7-only setup should build: %v", err)
	}
	if cfg.MainCategories == nil || len(cfg.MainCategories) != 0 {
		t.Errorf("main_categories = %v, want a present empty list", cfg.MainCategories)
	}
	if len(cfg.Guide247Categories) != 1 || cfg.Guide247Categories[0] != "Classic TV" {
		t.Errorf("guide247_categories = %v, want [Classic TV]", cfg.Guide247Categories)
	}
	if len(cfg.Hidden) != 0 {
		t.Errorf("hidden = %v, want none without main picks", cfg.Hidden)
	}
	if len(cfg.ChannelNumbers) != 0 {
		t.Errorf("channel_numbers = %v, want none without main picks", cfg.ChannelNumbers)
	}
	raw, _ := json.Marshal(cfg)
	var m map[string]any
	if err := json.Unmarshal(raw, &m); err != nil {
		t.Fatal(err)
	}
	mc, present := m["main_categories"].([]any)
	if !present || len(mc) != 0 {
		t.Errorf("marshaled main_categories = %v, want [] (present, empty)", m["main_categories"])
	}
	if _, bad := m["channel_numbers"]; bad {
		t.Errorf("channel_numbers should be omitted for a 24/7-only config")
	}
	if _, bad := m["hidden"]; bad {
		t.Errorf("hidden should be omitted for a 24/7-only config")
	}
	g, _ := m["guide247_categories"].([]any)
	if len(g) != 1 || g[0] != "Classic TV" {
		t.Errorf("marshaled guide247_categories = %v, want [Classic TV]", g)
	}
	if _, ok := m["service"]; !ok {
		t.Errorf("24/7-only config missing service block: %v", m)
	}
}

// TestPush247OnlyToMockTV runs the mock-TV push smoke with a
// 24/7-only config, the way Matthew hit the bug.
func TestPush247OnlyToMockTV(t *testing.T) {
	m := startMockTV(t, "482910")
	s := sampleSettings(t)
	s.KellyPicks = nil
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := pushToTV("127.0.0.1", m.port, "482 910", cfg); err != nil {
		t.Fatalf("24/7-only push failed: %v", err)
	}
	sent, ok := m.got["config"].(map[string]any)
	if !ok {
		t.Fatalf("envelope has no config object: %v", m.got)
	}
	mc, _ := sent["main_categories"].([]any)
	if len(mc) != 0 {
		t.Errorf("sent main_categories = %v, want empty", mc)
	}
	g, _ := sent["guide247_categories"].([]any)
	if len(g) != 1 || g[0] != "Classic TV" {
		t.Errorf("sent guide247_categories = %v, want [Classic TV]", g)
	}
}

// mockTV plays the TV's side of the pairing protocol, including the
// v0.1.7 /ping fields (config_applied, last_send_id). mode selects
// failure theatre for the reply-loss tests:
//
//	""         — answer normally
//	"drop"     — accept and record the config, then close the
//	             connection without answering (the lost-reply case)
//	"dropdead" — close the connection without recording anything
//	"slow"     — think for 2 seconds, then answer normally
type mockTV struct {
	code          string
	mode          string
	got           map[string]any
	applied       bool
	appliedSendID string
	port          int
	ln            net.Listener
}

func (m *mockTV) handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/ping", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		fmt.Fprintf(w, `{"ok":true,"app":"kelly-vision","version":"0.1.7","config_applied":%v,"last_send_id":%q}`,
			m.applied, m.appliedSendID)
	})
	mux.HandleFunc("/config", func(w http.ResponseWriter, r *http.Request) {
		var body map[string]any
		json.NewDecoder(r.Body).Decode(&body)
		if m.mode == "dropdead" {
			closeConn(w)
			return
		}
		m.got = body
		w.Header().Set("Content-Type", "application/json")
		if body["pairing_code"] != m.code {
			w.WriteHeader(http.StatusForbidden)
			w.Write([]byte(`{"ok":false,"error":"bad_code_or_config"}`))
			return
		}
		m.applied = true
		m.appliedSendID, _ = body["send_id"].(string)
		switch m.mode {
		case "drop":
			closeConn(w)
			return
		case "slow":
			time.Sleep(2 * time.Second)
		}
		w.Write([]byte(`{"ok":true}`))
	})
	return mux
}

// closeConn drops the connection with no response at all, the way a
// lost reply looks to the PC.
func closeConn(w http.ResponseWriter) {
	hj, ok := w.(http.Hijacker)
	if !ok {
		return
	}
	if conn, _, err := hj.Hijack(); err == nil {
		conn.Close()
	}
}

func startMockTV(t *testing.T, code string) *mockTV {
	t.Helper()
	return startMockTVMode(t, code, "")
}

func startMockTVMode(t *testing.T, code, mode string) *mockTV {
	t.Helper()
	m := &mockTV{code: code, mode: mode}
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	m.ln = ln
	m.port = ln.Addr().(*net.TCPAddr).Port
	go http.Serve(ln, m.handler())
	t.Cleanup(func() { ln.Close() })
	return m
}

func TestPushToMockTV(t *testing.T) {
	m := startMockTV(t, "482910")
	cfg, err := BuildConfig(sampleSettings(t))
	if err != nil {
		t.Fatal(err)
	}
	// Code typed the way the TV shows it: with a space.
	confirmed, err := pushToTV("127.0.0.1", m.port, "482 910", cfg)
	if err != nil {
		t.Fatalf("push failed: %v", err)
	}
	if confirmed {
		t.Error("a clean reply is a clean send — confirmed should be false")
	}
	if m.got["pairing_code"] != "482910" {
		t.Errorf("pairing_code sent = %v, want unspaced 482910", m.got["pairing_code"])
	}
	// Every send carries a send_id, and the TV echoes it in /ping.
	sid, _ := m.got["send_id"].(string)
	if sid == "" {
		t.Errorf("envelope has no send_id: %v", m.got)
	} else if m.appliedSendID != sid {
		t.Errorf("TV recorded send_id %q, envelope carried %q", m.appliedSendID, sid)
	}
	sent, ok := m.got["config"].(map[string]any)
	if !ok {
		t.Fatalf("envelope has no config object: %v", m.got)
	}
	if sent["version"] != float64(1) {
		t.Errorf("sent config version = %v", sent["version"])
	}
	if _, ok := sent["service"]; !ok {
		t.Errorf("sent config missing service: %v", sent)
	}
}

func TestPushWrongCode(t *testing.T) {
	m := startMockTV(t, "111111")
	cfg, _ := BuildConfig(sampleSettings(t))
	_, err := pushToTV("127.0.0.1", m.port, "222222", cfg)
	if err == nil || !strings.Contains(err.Error(), "code doesn't match") {
		t.Errorf("wrong code should give the plain-word code error, got: %v", err)
	}
}

func TestPushNoTV(t *testing.T) {
	cfg, _ := BuildConfig(sampleSettings(t))
	// Port 1 on loopback: nothing listens there.
	_, err := pushToTV("127.0.0.1", 1, "123456", cfg)
	if err == nil || !strings.Contains(err.Error(), "Couldn't find Kelly Vision") {
		t.Errorf("missing TV should give the plain-word find error, got: %v", err)
	}
}

// TestPushDropButLanded is Matthew's lost-reply case: the TV takes
// the config but the connection drops before its answer arrives.
// The push must come back as a confirmed success (the TV's /ping
// names the send_id it accepted), not as a failure.
func TestPushDropButLanded(t *testing.T) {
	m := startMockTVMode(t, "482910", "drop")
	cfg, err := BuildConfig(sampleSettings(t))
	if err != nil {
		t.Fatal(err)
	}
	confirmed, err := pushToTV("127.0.0.1", m.port, "482910", cfg)
	if err != nil {
		t.Fatalf("a landed send with a lost reply should succeed: %v", err)
	}
	if !confirmed {
		t.Error("want confirmed=true when the TV confirms via /ping")
	}
	if m.got == nil {
		t.Fatal("mock TV never received the envelope")
	}
	if _, ok := m.got["config"].(map[string]any); !ok {
		t.Errorf("envelope has no config object: %v", m.got)
	}
	if m.appliedSendID == "" || m.got["send_id"] != m.appliedSendID {
		t.Errorf("send_id mismatch: envelope %v, TV recorded %q",
			m.got["send_id"], m.appliedSendID)
	}
}

// TestPushDropNeverLanded is the other half: the connection drops
// and the TV never took anything (its /ping says so). That keeps
// the genuine failure message.
func TestPushDropNeverLanded(t *testing.T) {
	m := startMockTVMode(t, "482910", "dropdead")
	cfg, _ := BuildConfig(sampleSettings(t))
	confirmed, err := pushToTV("127.0.0.1", m.port, "482910", cfg)
	if err == nil || !strings.Contains(err.Error(), "stopped answering") {
		t.Errorf("an unlanded dropped send should keep the stopped-answering error, got: %v", err)
	}
	if confirmed {
		t.Error("confirmed should be false when the TV never took the setup")
	}
}

// TestPushSlowTV checks a TV that answers, just slowly: a normal
// success, not a confirmation case.
func TestPushSlowTV(t *testing.T) {
	m := startMockTVMode(t, "482910", "slow")
	cfg, _ := BuildConfig(sampleSettings(t))
	confirmed, err := pushToTV("127.0.0.1", m.port, "482910", cfg)
	if err != nil {
		t.Fatalf("a slow-but-answering TV should succeed: %v", err)
	}
	if confirmed {
		t.Error("a slow clean reply is a clean send — confirmed should be false")
	}
}

func TestSettingsRoundtrip(t *testing.T) {
	path := filepath.Join(t.TempDir(), "settings.json")
	s := sampleSettings(t)
	s.TVs = []TV{{Name: "Test TV", IP: "192.168.1.50"}}
	s.SourceSort = "az"
	s.Guide247Sort = "az"
	if err := saveSettings(path, s); err != nil {
		t.Fatal(err)
	}
	back := loadSettings(path)
	if back.Password != "pass" || back.Host != s.Host ||
		len(back.TVs) != 1 || back.TVs[0].Name != "Test TV" ||
		len(back.KellyPicks) != 3 || back.KellyPicks[0].Key != "kdka.example.tv" ||
		back.KellyPicks[2].Key != "hbo.example.tv" || len(back.Catalog) != 7 {
		t.Errorf("roundtrip mismatch: %+v", back)
	}
	// The 24/7 picks survive the roundtrip too.
	if len(back.Guide247Picks) != 2 ||
		back.Guide247Picks[0].Key != "classic.example.tv" ||
		back.Guide247Picks[1].Key != "western.example.tv" {
		t.Errorf("guide247_picks roundtrip = %+v", back.Guide247Picks)
	}
	// Each section's source-pane sort choice is remembered between
	// runs, and an old settings file without them defaults both to
	// playlist order.
	if back.SourceSort != "az" {
		t.Errorf("source_sort roundtrip = %q, want %q", back.SourceSort, "az")
	}
	if back.Guide247Sort != "az" {
		t.Errorf("guide247_sort roundtrip = %q, want %q", back.Guide247Sort, "az")
	}
	fresh := loadSettings(filepath.Join(t.TempDir(), "missing.json"))
	if fresh.SourceSort != "playlist" || fresh.Guide247Sort != "playlist" {
		t.Errorf("default sorts = %q/%q, want playlist/playlist",
			fresh.SourceSort, fresh.Guide247Sort)
	}
}

// TestBuildConfig247PicksCompile checks the 24/7 picked list compiles
// to the contract the same way Kelly's picks do: guide247_categories
// in first-appearance order among the picks, and — for a category
// that is only in the 24/7 list — hidden carries the unpicked
// complement, so the TV shows exactly the picked channels.
func TestBuildConfig247PicksCompile(t *testing.T) {
	pl := loadSample(t)
	s := sampleSettings(t)
	s.KellyPicks = nil
	// Interleaved picks: one Movies channel, then one of the two
	// Classic TV channels (Western Roundup left out), then the
	// other Movies channel.
	s.Guide247Picks = picksOf(
		pl.ChannelsIn("Movies")[0],     // HBO East
		pl.ChannelsIn("Classic TV")[0], // Classic Shows
		pl.ChannelsIn("Movies")[1],     // AMC
	)
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if got := strings.Join(cfg.Guide247Categories, "|"); got != "Movies|Classic TV" {
		t.Errorf("guide247_categories = %v, want [Movies Classic TV] (first-appearance order)",
			cfg.Guide247Categories)
	}
	if len(cfg.MainCategories) != 0 {
		t.Errorf("main_categories = %v, want empty", cfg.MainCategories)
	}
	// Movies was picked whole -> no hidden entry. Classic TV has
	// Western Roundup unpicked -> it alone is the hidden complement.
	if _, bad := cfg.Hidden["Movies"]; bad {
		t.Errorf("Movies picked whole, hidden should not list it: %v", cfg.Hidden)
	}
	if got := cfg.Hidden["Classic TV"]; len(got) != 1 || got[0] != "western.example.tv" {
		t.Errorf("hidden[Classic TV] = %v, want [western.example.tv]", got)
	}
	if len(cfg.ChannelNumbers) != 0 {
		t.Errorf("channel_numbers = %v, want none (numbers are a main-list concept)",
			cfg.ChannelNumbers)
	}
}

// TestBuildConfig247DedupesByKey: the TV merges the 24/7 guide by
// channel key, first occurrence wins — so a second pick of the same
// key, even from another category, compiles to nothing extra.
func TestBuildConfig247DedupesByKey(t *testing.T) {
	s := sampleSettings(t)
	s.KellyPicks = nil
	dup := Channel{Key: "western.example.tv", Name: "Western Roundup (alt)",
		Category: "News", TvgID: "western.example.tv", StreamID: "999"}
	s.Catalog = append(s.Catalog, dup)
	pl := loadSample(t)
	s.Guide247Picks = picksOf(pl.ChannelsIn("Classic TV")[1], dup) // western, then its twin
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if got := strings.Join(cfg.Guide247Categories, "|"); got != "Classic TV" {
		t.Errorf("guide247_categories = %v, want [Classic TV] only (twin dropped by key)", got)
	}
}

// TestBuildConfig247SharedCategory: a category in BOTH lists keeps
// the main list's hidden complement — a channel picked for Kelly's
// list but removed from the 24/7 list must stay visible in the main
// guide (the hidden map is shared, and the main picks win).
func TestBuildConfig247SharedCategory(t *testing.T) {
	pl := loadSample(t)
	s := sampleSettings(t)
	// Kelly's list: HBO from Movies. 24/7 list: AMC from Movies only.
	s.KellyPicks = picksOf(pl.ChannelsIn("Movies")[0])
	s.Guide247Picks = picksOf(pl.ChannelsIn("Movies")[1])
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if got := strings.Join(cfg.Guide247Categories, "|"); got != "Movies" {
		t.Errorf("guide247_categories = %v, want [Movies]", got)
	}
	// hidden[Movies] is the main complement: AMC (not picked for the
	// main list) is hidden there — and HBO, the main pick, is NOT
	// hidden even though the 24/7 list left it out.
	got := cfg.Hidden["Movies"]
	if len(got) != 1 || got[0] != "amc.example.tv" {
		t.Errorf("hidden[Movies] = %v, want [amc.example.tv] (main complement wins)", got)
	}
}

// TestMigration247FromTicks feeds loadSettings a file in the ticked-
// categories shape (guide247_order + guide247_selected, no
// guide247_picks) and checks it becomes the merged picked list: the
// ticked categories in their saved order, playlist order within, and
// a channel key appearing in two ticked categories picked once,
// from the first. The compiled config must be the one the ticked
// setup used to send: same guide247_categories, and no hidden
// entries for the migrated categories (they are picked whole).
func TestMigration247FromTicks(t *testing.T) {
	catalog := []Channel{
		{Key: "one.tv", Name: "One", Category: "Alpha", TvgID: "one.tv", StreamID: "1"},
		{Key: "two.tv", Name: "Two", Category: "Alpha", TvgID: "two.tv", StreamID: "2"},
		{Key: "two.tv", Name: "Two (B feed)", Category: "Beta", TvgID: "two.tv", StreamID: "3"},
		{Key: "three.tv", Name: "Three", Category: "Beta", TvgID: "three.tv", StreamID: "4"},
		{Key: "four.tv", Name: "Four", Category: "Gamma", TvgID: "four.tv", StreamID: "5"},
	}
	catJSON, err := json.Marshal(catalog)
	if err != nil {
		t.Fatal(err)
	}
	// The order mode is pinned to "mine" here so this test keeps
	// pinning the migration itself (merge order); the default A–Z
	// mode sorting a migrated list is covered separately in
	// TestMigration247SortsUnderDefaultAZ.
	old := fmt.Sprintf(`{
  "service_type": "xtream",
  "host": "http://line.example.com:8080/",
  "username": "user",
  "password": "pass",
  "catalog": %s,
  "guide247_order": ["Beta", "Alpha", "Gamma"],
  "guide247_selected": ["Beta", "Alpha"],
  "guide247_order_mode": "mine",
  "tvs": [{"name": "Test TV", "ip": "192.168.1.50"}]
}`, catJSON)
	path := filepath.Join(t.TempDir(), "settings.json")
	if err := os.WriteFile(path, []byte(old), 0600); err != nil {
		t.Fatal(err)
	}
	s := loadSettings(path)
	// Beta first (saved order), playlist order within: Two (the B
	// feed) then Three. Alpha then contributes One; its own Two is
	// the duplicate key and drops. Gamma was never ticked.
	wantPicks := []Pick{
		{StreamID: "3", Key: "two.tv", Category: "Beta"},
		{StreamID: "4", Key: "three.tv", Category: "Beta"},
		{StreamID: "1", Key: "one.tv", Category: "Alpha"},
	}
	if len(s.Guide247Picks) != len(wantPicks) {
		t.Fatalf("migrated 247 picks = %+v, want %+v", s.Guide247Picks, wantPicks)
	}
	for i, w := range wantPicks {
		if s.Guide247Picks[i] != w {
			t.Errorf("pick %d = %+v, want %+v", i, s.Guide247Picks[i], w)
		}
	}
	if len(s.Guide247Selected) != 0 || len(s.Guide247Order) != 0 {
		t.Errorf("tick fields not cleared: selected=%v order=%v",
			s.Guide247Selected, s.Guide247Order)
	}
	// The compiled config lists both categories in merge order.
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if got := strings.Join(cfg.Guide247Categories, "|"); got != "Beta|Alpha" {
		t.Errorf("guide247_categories = %v, want [Beta Alpha]", got)
	}
	// Hidden is judged per category, exactly as compiled: Beta was
	// picked whole (no entry). Alpha's two.tv was picked from Beta,
	// so under Alpha itself it counts as unpicked and lands in
	// hidden — a field the TV consults only for the main guide, and
	// Alpha is not a main category here. The 24/7 guide still shows
	// Two once, from Beta, first occurrence wins.
	if _, bad := cfg.Hidden["Beta"]; bad {
		t.Errorf("Beta picked whole, hidden should not list it: %v", cfg.Hidden)
	}
	if got := cfg.Hidden["Alpha"]; len(got) != 1 || got[0] != "two.tv" {
		t.Errorf("hidden[Alpha] = %v, want [two.tv]", got)
	}
	// And the migrated file, saved and reloaded, stays migrated.
	if err := saveSettings(path, s); err != nil {
		t.Fatal(err)
	}
	again := loadSettings(path)
	if len(again.Guide247Picks) != 3 || len(again.Guide247Selected) != 0 {
		t.Errorf("247 migration did not stick: %+v", again.Guide247Picks)
	}
}

// TestMigration247WaitsForCatalog: a ticked-categories file with no
// catalog loaded yet must not migrate (or clear the ticks) until
// the channels arrive — then the next normalize migrates it.
func TestMigration247WaitsForCatalog(t *testing.T) {
	old := `{
  "service_type": "xtream",
  "guide247_order": ["Classic TV"],
  "guide247_selected": ["Classic TV"]
}`
	path := filepath.Join(t.TempDir(), "settings.json")
	if err := os.WriteFile(path, []byte(old), 0600); err != nil {
		t.Fatal(err)
	}
	s := loadSettings(path)
	if len(s.Guide247Picks) != 0 || len(s.Guide247Selected) != 1 {
		t.Fatalf("migration ran without a catalog: picks=%v selected=%v",
			s.Guide247Picks, s.Guide247Selected)
	}
	s.Catalog = loadSample(t).Channels
	s.normalize()
	if len(s.Guide247Picks) != 2 || len(s.Guide247Selected) != 0 {
		t.Errorf("migration after catalog load: picks=%+v selected=%v",
			s.Guide247Picks, s.Guide247Selected)
	}
}

// TestMigrationFromLegacySettings feeds loadSettings a file in the
// FIRST list builder's shape (ticked categories + hidden channels +
// number overrides, no kelly_picks) and checks it becomes the picked
// list: ticked categories in order, playlist order within, hidden
// channels left out, overrides gone.
func TestMigrationFromLegacySettings(t *testing.T) {
	pl := loadSample(t)
	catJSON, err := json.Marshal(pl.Channels)
	if err != nil {
		t.Fatal(err)
	}
	old := fmt.Sprintf(`{
  "service_type": "xtream",
  "host": "http://line.example.com:8080/",
  "username": "user",
  "password": "pass",
  "catalog": %s,
  "main_order": ["Locals", "News", "Movies", "Classic TV"],
  "main_selected": ["Locals", "Movies"],
  "guide247_order": ["Locals", "News", "Movies", "Classic TV"],
  "guide247_selected": ["Classic TV"],
  "hidden": {"Movies": ["amc.example.tv"]},
  "numbers": {"kdka.example.tv": "2", "wtae.example.tv": "4"},
  "tvs": [{"name": "Test TV", "ip": "192.168.1.50"}]
}`, catJSON)
	path := filepath.Join(t.TempDir(), "settings.json")
	if err := os.WriteFile(path, []byte(old), 0600); err != nil {
		t.Fatal(err)
	}
	s := loadSettings(path)
	wantKeys := []string{"kdka.example.tv", "wtae.example.tv", "hbo.example.tv"}
	if len(s.KellyPicks) != len(wantKeys) {
		t.Fatalf("migrated picks = %+v, want keys %v", s.KellyPicks, wantKeys)
	}
	for i, k := range wantKeys {
		if s.KellyPicks[i].Key != k {
			t.Errorf("pick %d = %q, want %q", i, s.KellyPicks[i].Key, k)
		}
	}
	if s.KellyPicks[0].StreamID != "101" || s.KellyPicks[0].Category != "Locals" {
		t.Errorf("pick identity not carried over: %+v", s.KellyPicks[0])
	}
	// The legacy fields are cleared so the migration runs once. The
	// file's 24/7 ticks (Classic TV) migrate in the same pass — see
	// TestMigration247FromTicks for the details — and the TVs are
	// untouched.
	if len(s.MainSelected) != 0 || len(s.Numbers) != 0 || len(s.Hidden) != 0 {
		t.Errorf("legacy fields not cleared: selected=%v numbers=%v hidden=%v",
			s.MainSelected, s.Numbers, s.Hidden)
	}
	if len(s.Guide247Picks) != 2 || len(s.Guide247Selected) != 0 || len(s.TVs) != 1 {
		t.Errorf("24/7 migration wrong alongside the main one: picks=%+v selected=%v tvs=%v",
			s.Guide247Picks, s.Guide247Selected, s.TVs)
	}
	// A config built from the migrated settings numbers by position —
	// the old overrides (KDKA was "2") do not survive.
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if cfg.ChannelNumbers["kdka.example.tv"] != "1" ||
		cfg.ChannelNumbers["wtae.example.tv"] != "2" ||
		cfg.ChannelNumbers["hbo.example.tv"] != "3" {
		t.Errorf("migrated numbers = %v, want positional 1/2/3", cfg.ChannelNumbers)
	}
	if got := cfg.Hidden["Movies"]; len(got) != 1 || got[0] != "amc.example.tv" {
		t.Errorf("migrated hidden = %v, want Movies:[amc.example.tv]", cfg.Hidden)
	}
	// And the migrated file, saved and reloaded, stays migrated.
	if err := saveSettings(path, s); err != nil {
		t.Fatal(err)
	}
	again := loadSettings(path)
	if len(again.KellyPicks) != 3 || len(again.MainSelected) != 0 {
		t.Errorf("migration did not stick: %+v", again.KellyPicks)
	}
}

// TestBuildConfig247Numbers: guide247_numbers is the 24/7 analogue
// of channel_numbers — every 24/7 pick's key maps to its 1-based
// position in the built 24/7 list, in pick (drag) order, even when
// the picks interleave categories.
func TestBuildConfig247Numbers(t *testing.T) {
	pl := loadSample(t)
	s := sampleSettings(t)
	s.KellyPicks = nil
	// Drag order deliberately NOT playlist order and interleaved:
	// Western Roundup (Classic TV), then HBO (Movies), then
	// Classic Shows (Classic TV).
	s.Guide247Picks = picksOf(
		pl.ChannelsIn("Classic TV")[1], // Western Roundup
		pl.ChannelsIn("Movies")[0],     // HBO East
		pl.ChannelsIn("Classic TV")[0], // Classic Shows
	)
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	want := map[string]string{
		"western.example.tv": "1",
		"hbo.example.tv":     "2",
		"classic.example.tv": "3",
	}
	if len(cfg.Guide247Numbers) != len(want) {
		t.Fatalf("guide247_numbers = %v, want %v", cfg.Guide247Numbers, want)
	}
	for k, v := range want {
		if cfg.Guide247Numbers[k] != v {
			t.Errorf("guide247_numbers[%s] = %q, want %q (pick order)", k, cfg.Guide247Numbers[k], v)
		}
	}
	// And on the wire: present as an object of strings.
	raw, _ := json.Marshal(cfg)
	var m map[string]any
	if err := json.Unmarshal(raw, &m); err != nil {
		t.Fatal(err)
	}
	gn, _ := m["guide247_numbers"].(map[string]any)
	if gn["western.example.tv"] != "1" || gn["hbo.example.tv"] != "2" ||
		gn["classic.example.tv"] != "3" || len(gn) != 3 {
		t.Errorf("marshalled guide247_numbers = %v, want western:1 hbo:2 classic:3", gn)
	}
}

// TestBuildConfig247NumbersSharedCategory: in a category shared by
// both lists, hidden holds the MAIN complement, so a 24/7 pick can
// sit in hidden — its guide247_numbers entry is what tells the TV
// the pick wins. Both halves must be emitted together.
func TestBuildConfig247NumbersSharedCategory(t *testing.T) {
	pl := loadSample(t)
	s := sampleSettings(t)
	// Kelly's list: HBO from Movies. 24/7 list: AMC from Movies only.
	s.KellyPicks = picksOf(pl.ChannelsIn("Movies")[0])
	s.Guide247Picks = picksOf(pl.ChannelsIn("Movies")[1])
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if got := cfg.Hidden["Movies"]; len(got) != 1 || got[0] != "amc.example.tv" {
		t.Fatalf("hidden[Movies] = %v, want [amc.example.tv] (main complement)", got)
	}
	if cfg.Guide247Numbers["amc.example.tv"] != "1" || len(cfg.Guide247Numbers) != 1 {
		t.Errorf("guide247_numbers = %v, want amc:1 (the pick that hidden names)",
			cfg.Guide247Numbers)
	}
}

// TestBuildConfig247NumbersOmitted: no 24/7 picks -> the field is
// left out entirely, so older TVs see a config identical to before.
func TestBuildConfig247NumbersOmitted(t *testing.T) {
	s := sampleSettings(t)
	s.Guide247Picks = nil
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if len(cfg.Guide247Numbers) != 0 {
		t.Errorf("guide247_numbers = %v, want none without 24/7 picks", cfg.Guide247Numbers)
	}
	raw, _ := json.Marshal(cfg)
	var m map[string]any
	if err := json.Unmarshal(raw, &m); err != nil {
		t.Fatal(err)
	}
	if _, present := m["guide247_numbers"]; present {
		t.Errorf("guide247_numbers must be omitted when empty: %s", raw)
	}
}

// TestCleared247ListPersistsAndCompilesEmpty covers the end state
// the 24/7 pane's Clear all button leaves behind: an emptied
// guide247_picks survives the settings save/load roundtrip, and
// BuildConfig then emits no guide247 fields at all — the send
// stays valid on Kelly's list alone.
func TestCleared247ListPersistsAndCompilesEmpty(t *testing.T) {
	path := filepath.Join(t.TempDir(), "settings.json")
	s := sampleSettings(t)
	if len(s.Guide247Picks) == 0 {
		t.Fatal("sample settings should start with 24/7 picks")
	}
	s.Guide247Picks = []Pick{} // what Clear all leaves behind
	if err := saveSettings(path, s); err != nil {
		t.Fatal(err)
	}
	back := loadSettings(path)
	if len(back.Guide247Picks) != 0 {
		t.Fatalf("cleared 24/7 list came back: %+v", back.Guide247Picks)
	}
	cfg, err := BuildConfig(back)
	if err != nil {
		t.Fatal(err)
	}
	if len(cfg.Guide247Categories) != 0 || len(cfg.Guide247Numbers) != 0 {
		t.Errorf("config carries 24/7 fields after clear: cats=%v numbers=%v",
			cfg.Guide247Categories, cfg.Guide247Numbers)
	}
	raw, _ := json.Marshal(cfg)
	var m map[string]any
	if err := json.Unmarshal(raw, &m); err != nil {
		t.Fatal(err)
	}
	for _, k := range []string{"guide247_categories", "guide247_numbers"} {
		if _, present := m[k]; present {
			t.Errorf("%s must be omitted after clearing the 24/7 list: %s", k, raw)
		}
	}
	// Kelly's list is untouched by the clear.
	if len(cfg.MainCategories) == 0 {
		t.Errorf("main list lost after clearing 24/7: %s", raw)
	}
}

// TestGuide247OrderDefaultsToAZ: a settings file whose 24/7 list is
// NOT alphabetical and which carries no order-mode field (every
// file written before the mode existed) loads with the mode set to
// "az" and the list sorted A–Z by channel name — case-insensitive,
// equal names keeping their relative order — and the compiled
// guide247_numbers follow that alphabetical order.
func TestGuide247OrderDefaultsToAZ(t *testing.T) {
	catalog := []Channel{
		{Key: "delta.tv", Name: "delta", Category: "Mix", TvgID: "delta.tv", StreamID: "14"},
		{Key: "beta.tv", Name: "beta", Category: "Mix", TvgID: "beta.tv", StreamID: "12"},
		{Key: "alpha.tv", Name: "Alpha", Category: "Mix", TvgID: "alpha.tv", StreamID: "11"},
		{Key: "charlie.tv", Name: "Charlie", Category: "Mix", TvgID: "charlie.tv", StreamID: "13"},
		{Key: "alpha2.tv", Name: "alpha", Category: "Other", TvgID: "alpha2.tv", StreamID: "15"},
	}
	catJSON, err := json.Marshal(catalog)
	if err != nil {
		t.Fatal(err)
	}
	// Deliberately unsorted, and "Alpha"/"alpha" tie on the
	// case-insensitive compare: alpha.tv was picked before
	// alpha2.tv, so the stable sort keeps it first.
	picks := []Pick{
		{StreamID: "14", Key: "delta.tv", Category: "Mix"},
		{StreamID: "12", Key: "beta.tv", Category: "Mix"},
		{StreamID: "11", Key: "alpha.tv", Category: "Mix"},
		{StreamID: "13", Key: "charlie.tv", Category: "Mix"},
		{StreamID: "15", Key: "alpha2.tv", Category: "Other"},
	}
	picksJSON, err := json.Marshal(picks)
	if err != nil {
		t.Fatal(err)
	}
	old := fmt.Sprintf(`{
  "service_type": "xtream",
  "host": "http://line.example.com:8080/",
  "username": "user",
  "password": "pass",
  "catalog": %s,
  "guide247_picks": %s
}`, catJSON, picksJSON)
	path := filepath.Join(t.TempDir(), "settings.json")
	if err := os.WriteFile(path, []byte(old), 0600); err != nil {
		t.Fatal(err)
	}
	s := loadSettings(path)
	if s.Guide247OrderMode != "az" {
		t.Errorf("guide247_order_mode = %q, want %q (the default)", s.Guide247OrderMode, "az")
	}
	wantKeys := []string{"alpha.tv", "alpha2.tv", "beta.tv", "charlie.tv", "delta.tv"}
	if len(s.Guide247Picks) != len(wantKeys) {
		t.Fatalf("sorted 247 picks = %+v, want keys %v", s.Guide247Picks, wantKeys)
	}
	for i, k := range wantKeys {
		if s.Guide247Picks[i].Key != k {
			t.Errorf("pick %d = %q, want %q (A–Z, ties stable)", i, s.Guide247Picks[i].Key, k)
		}
	}
	// The compiled numbers are the alphabetical positions.
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	wantNums := map[string]string{
		"alpha.tv": "1", "alpha2.tv": "2", "beta.tv": "3",
		"charlie.tv": "4", "delta.tv": "5",
	}
	if len(cfg.Guide247Numbers) != len(wantNums) {
		t.Fatalf("guide247_numbers = %v, want %v", cfg.Guide247Numbers, wantNums)
	}
	for k, v := range wantNums {
		if cfg.Guide247Numbers[k] != v {
			t.Errorf("guide247_numbers[%s] = %q, want %q (alphabetical position)",
				k, cfg.Guide247Numbers[k], v)
		}
	}
	// The sorted order and the mode survive a save/load roundtrip.
	if err := saveSettings(path, s); err != nil {
		t.Fatal(err)
	}
	again := loadSettings(path)
	if again.Guide247OrderMode != "az" || len(again.Guide247Picks) != len(wantKeys) {
		t.Fatalf("roundtrip lost the mode or picks: mode=%q picks=%+v",
			again.Guide247OrderMode, again.Guide247Picks)
	}
	for i, k := range wantKeys {
		if again.Guide247Picks[i].Key != k {
			t.Errorf("roundtrip pick %d = %q, want %q", i, again.Guide247Picks[i].Key, k)
		}
	}
}

// TestGuide247OrderMinePreserves: with the mode set to "mine", a
// hand-arranged (unsorted) 24/7 list is left exactly as arranged —
// on load, and through a save/load roundtrip.
func TestGuide247OrderMinePreserves(t *testing.T) {
	catalog := []Channel{
		{Key: "delta.tv", Name: "delta", Category: "Mix", TvgID: "delta.tv", StreamID: "14"},
		{Key: "beta.tv", Name: "beta", Category: "Mix", TvgID: "beta.tv", StreamID: "12"},
		{Key: "alpha.tv", Name: "Alpha", Category: "Mix", TvgID: "alpha.tv", StreamID: "11"},
	}
	catJSON, err := json.Marshal(catalog)
	if err != nil {
		t.Fatal(err)
	}
	picks := []Pick{ // his order: delta, Alpha, beta — not A–Z
		{StreamID: "14", Key: "delta.tv", Category: "Mix"},
		{StreamID: "11", Key: "alpha.tv", Category: "Mix"},
		{StreamID: "12", Key: "beta.tv", Category: "Mix"},
	}
	picksJSON, err := json.Marshal(picks)
	if err != nil {
		t.Fatal(err)
	}
	old := fmt.Sprintf(`{
  "service_type": "xtream",
  "host": "http://line.example.com:8080/",
  "username": "user",
  "password": "pass",
  "catalog": %s,
  "guide247_picks": %s,
  "guide247_order_mode": "mine"
}`, catJSON, picksJSON)
	path := filepath.Join(t.TempDir(), "settings.json")
	if err := os.WriteFile(path, []byte(old), 0600); err != nil {
		t.Fatal(err)
	}
	wantKeys := []string{"delta.tv", "alpha.tv", "beta.tv"}
	check := func(s *Settings, when string) {
		t.Helper()
		if s.Guide247OrderMode != "mine" {
			t.Errorf("%s: guide247_order_mode = %q, want %q", when, s.Guide247OrderMode, "mine")
		}
		if len(s.Guide247Picks) != len(wantKeys) {
			t.Fatalf("%s: 247 picks = %+v, want keys %v", when, s.Guide247Picks, wantKeys)
		}
		for i, k := range wantKeys {
			if s.Guide247Picks[i].Key != k {
				t.Errorf("%s: pick %d = %q, want %q (his order, untouched)",
					when, i, s.Guide247Picks[i].Key, k)
			}
		}
	}
	s := loadSettings(path)
	check(s, "load")
	if err := saveSettings(path, s); err != nil {
		t.Fatal(err)
	}
	check(loadSettings(path), "roundtrip")
	// And the compiled numbers follow his order, not the alphabet.
	cfg, err := BuildConfig(s)
	if err != nil {
		t.Fatal(err)
	}
	if cfg.Guide247Numbers["delta.tv"] != "1" || cfg.Guide247Numbers["alpha.tv"] != "2" ||
		cfg.Guide247Numbers["beta.tv"] != "3" {
		t.Errorf("guide247_numbers = %v, want delta:1 alpha:2 beta:3 (his order)",
			cfg.Guide247Numbers)
	}
}

// TestMigration247SortsUnderDefaultAZ: the tick migration feeds
// into the same default — a file in the old ticked-categories
// shape, with no order mode recorded, migrates AND comes out
// A–Z (where the same file in "mine" mode keeps merge order, as
// TestMigration247FromTicks pins).
func TestMigration247SortsUnderDefaultAZ(t *testing.T) {
	catalog := []Channel{
		{Key: "one.tv", Name: "One", Category: "Alpha", TvgID: "one.tv", StreamID: "1"},
		{Key: "two.tv", Name: "Two", Category: "Alpha", TvgID: "two.tv", StreamID: "2"},
		{Key: "two.tv", Name: "Two (B feed)", Category: "Beta", TvgID: "two.tv", StreamID: "3"},
		{Key: "three.tv", Name: "Three", Category: "Beta", TvgID: "three.tv", StreamID: "4"},
	}
	catJSON, err := json.Marshal(catalog)
	if err != nil {
		t.Fatal(err)
	}
	old := fmt.Sprintf(`{
  "service_type": "xtream",
  "host": "http://line.example.com:8080/",
  "username": "user",
  "password": "pass",
  "catalog": %s,
  "guide247_order": ["Beta", "Alpha"],
  "guide247_selected": ["Beta", "Alpha"]
}`, catJSON)
	path := filepath.Join(t.TempDir(), "settings.json")
	if err := os.WriteFile(path, []byte(old), 0600); err != nil {
		t.Fatal(err)
	}
	s := loadSettings(path)
	// Merge order would be Two (B feed), Three, One; A–Z by name
	// is One, Three, Two (B feed).
	wantKeys := []string{"one.tv", "three.tv", "two.tv"}
	if len(s.Guide247Picks) != len(wantKeys) {
		t.Fatalf("migrated+sorted 247 picks = %+v, want keys %v", s.Guide247Picks, wantKeys)
	}
	for i, k := range wantKeys {
		if s.Guide247Picks[i].Key != k {
			t.Errorf("pick %d = %q, want %q (migrated, then A–Z)", i, s.Guide247Picks[i].Key, k)
		}
	}
	if s.Guide247Picks[2].Category != "Beta" {
		t.Errorf("the surviving two.tv pick should be Beta's (first occurrence): %+v",
			s.Guide247Picks[2])
	}
	if len(s.Guide247Selected) != 0 {
		t.Errorf("tick fields not cleared: %v", s.Guide247Selected)
	}
}
