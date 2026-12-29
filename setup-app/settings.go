package main

import (
	"encoding/json"
	"os"
	"path/filepath"
	"sort"
	"strings"
)

// TV is one paired television.
type TV struct {
	Name string `json:"name"`
	IP   string `json:"ip"`
}

// Pick is one channel chosen for Kelly's list, in list order. A channel
// is identified by its stream id when it has one (that's the membership
// identity the picker UI uses); Key + Category are kept alongside so a
// pick can still be found if ids ever change, and so the config builder
// knows which category the channel was picked from.
type Pick struct {
	StreamID string `json:"stream_id"`
	Key      string `json:"key"`
	Category string `json:"category"`
}

// Settings is everything the app remembers between runs. It is stored as
// JSON in a file on the PC (see findSettingsPath). The Xtream password
// lives only in this file.
type Settings struct {
	ServiceType string `json:"service_type"` // "xtream" or "m3u"
	Host        string `json:"host"`
	Username    string `json:"username"`
	Password    string `json:"password"`
	M3UUrl      string `json:"m3u_url"`

	Catalog []Channel `json:"catalog"` // channels from the last successful load

	// KellyPicks is Kelly's list: the channels Matthew picked, in the
	// order Kelly sees them. Channel numbers are just positions in
	// this list (1, 2, 3, ...).
	KellyPicks []Pick `json:"kelly_picks"`

	// Guide247Picks is the 24/7 list in the same shape as Kelly's:
	// the channels Matthew picked, in the order he arranged them.
	// (It used to be whole ticked categories — see migrate247.)
	Guide247Picks []Pick `json:"guide247_picks"`

	// The 24/7 builder's old shape: whole categories ticked, merged
	// by the app. Only read to migrate an older settings file into
	// Guide247Picks (see migrate247); cleared afterwards.
	Guide247Order    []string `json:"guide247_order,omitempty"`
	Guide247Selected []string `json:"guide247_selected,omitempty"`

	// SourceSort is the left (source) pane's display order in Kelly's
	// list builder: "playlist" (the order the service lists channels)
	// or "az" (alphabetical). It is display-only — it never changes
	// Kelly's list order, channel numbers, or the config.
	SourceSort string `json:"source_sort"`

	// Guide247Sort is the same display-only choice for the 24/7
	// builder's source pane, remembered separately.
	Guide247Sort string `json:"guide247_sort"`

	// Guide247OrderMode is how the 24/7 built list orders itself:
	// "az" (the list keeps itself alphabetical by channel name —
	// the default, for new and existing settings files alike) or
	// "mine" (Matthew's own order: picks append, rows drag). It
	// governs the built list only; Kelly's list is always his
	// order. (Named to avoid the legacy Guide247Order field above,
	// which is the old tick order, a []string.)
	Guide247OrderMode string `json:"guide247_order_mode"`

	// Legacy fields from the first list builder (whole categories plus
	// hidden channels and number overrides). They are only read to
	// migrate an old settings file into KellyPicks (see migrateLegacy);
	// after migration they are cleared and stay empty.
	MainOrder    []string            `json:"main_order,omitempty"`
	MainSelected []string            `json:"main_selected,omitempty"`
	Hidden       map[string][]string `json:"hidden,omitempty"`  // category -> channel keys left out of the main guide
	Numbers      map[string]string   `json:"numbers,omitempty"` // channel key -> number override (string)

	TVs []TV `json:"tvs"`
}

func newSettings() *Settings {
	return &Settings{
		ServiceType: "xtream",
		Hidden:      map[string][]string{},
		Numbers:     map[string]string{},
	}
}

func (s *Settings) normalize() {
	if s.ServiceType != "m3u" {
		s.ServiceType = "xtream"
	}
	if s.SourceSort != "az" {
		s.SourceSort = "playlist"
	}
	if s.Guide247Sort != "az" {
		s.Guide247Sort = "playlist"
	}
	if s.Guide247OrderMode != "mine" {
		s.Guide247OrderMode = "az"
	}
	if s.Hidden == nil {
		s.Hidden = map[string][]string{}
	}
	if s.Numbers == nil {
		s.Numbers = map[string]string{}
	}
	if s.Catalog == nil {
		s.Catalog = []Channel{}
	}
	if s.KellyPicks == nil {
		s.KellyPicks = []Pick{}
	}
	if s.Guide247Picks == nil {
		s.Guide247Picks = []Pick{}
	}
	if s.TVs == nil {
		s.TVs = []TV{}
	}
	s.migrateLegacy()
	s.migrate247()
	s.prunePicks()
	s.prune247Picks()
	s.sort247Picks()
}

// resolvePick finds the catalog channel a pick refers to: by stream id
// first (the picker's membership identity), then by category + key,
// then by key alone. ok is false when the channel is no longer in the
// loaded playlist.
func (s *Settings) resolvePick(p Pick) (ch Channel, ok bool) {
	if p.StreamID != "" {
		for _, c := range s.Catalog {
			if c.StreamID == p.StreamID {
				return c, true
			}
		}
	}
	for _, c := range s.Catalog {
		if c.Category == p.Category && c.Key == p.Key {
			return c, true
		}
	}
	if p.Key != "" {
		for _, c := range s.Catalog {
			if c.Key == p.Key {
				return c, true
			}
		}
	}
	return Channel{}, false
}

// migrateLegacy converts a settings file saved by the first list
// builder (whole categories ticked, some channels hidden, number
// overrides) into the picked-channel model: Kelly's list becomes the
// channels of the ticked categories — in category order, then playlist
// order — minus the hidden ones. Number overrides are dropped; numbers
// are positions now. The legacy fields are cleared afterwards so the
// migration runs exactly once. It waits until a catalog is loaded,
// because the picks are built from it.
func (s *Settings) migrateLegacy() {
	if len(s.KellyPicks) > 0 || len(s.MainSelected) == 0 || len(s.Catalog) == 0 {
		return
	}
	byCat := map[string][]Channel{}
	for _, ch := range s.Catalog {
		byCat[ch.Category] = append(byCat[ch.Category], ch)
	}
	picks := []Pick{}
	for _, cat := range s.MainOrder {
		if !contains(s.MainSelected, cat) {
			continue
		}
		hidden := map[string]bool{}
		for _, k := range s.Hidden[cat] {
			hidden[k] = true
		}
		for _, ch := range byCat[cat] {
			if hidden[ch.Key] {
				continue
			}
			picks = append(picks, Pick{StreamID: ch.StreamID, Key: ch.Key, Category: ch.Category})
		}
	}
	s.KellyPicks = picks
	s.MainOrder = nil
	s.MainSelected = nil
	s.Hidden = map[string][]string{}
	s.Numbers = map[string]string{}
}

// prunePicks drops picks whose channel is no longer in the loaded
// playlist (e.g. after loading a changed playlist) and removes
// duplicate picks of the same channel.
func (s *Settings) prunePicks() {
	if len(s.Catalog) == 0 || len(s.KellyPicks) == 0 {
		return
	}
	out := []Pick{}
	seen := map[string]bool{}
	for _, p := range s.KellyPicks {
		ch, ok := s.resolvePick(p)
		if !ok {
			continue
		}
		id := ch.Category + "\x00" + ch.Key
		if seen[id] {
			continue
		}
		seen[id] = true
		// Keep the pick's identity in step with the catalog.
		out = append(out, Pick{StreamID: ch.StreamID, Key: ch.Key, Category: ch.Category})
	}
	s.KellyPicks = out
}

// migrate247 converts a settings file saved when the 24/7 list was
// whole ticked categories into the picked-channel model: the built
// list becomes the merged channels of the ticked categories — in
// their saved order, playlist order within, and a channel key that
// appears in two ticked categories shows up once (the TV's merge
// rule, first occurrence wins). The old fields are cleared
// afterwards so the migration runs exactly once. Like migrateLegacy
// it waits until a catalog is loaded, because the picks are built
// from it.
func (s *Settings) migrate247() {
	if len(s.Guide247Picks) > 0 || len(s.Guide247Selected) == 0 || len(s.Catalog) == 0 {
		return
	}
	byCat := map[string][]Channel{}
	for _, ch := range s.Catalog {
		byCat[ch.Category] = append(byCat[ch.Category], ch)
	}
	picks := []Pick{}
	seen := map[string]bool{} // by channel key — the TV's merge identity
	for _, cat := range s.Guide247Order {
		if !contains(s.Guide247Selected, cat) {
			continue
		}
		for _, ch := range byCat[cat] {
			if seen[ch.Key] {
				continue
			}
			seen[ch.Key] = true
			picks = append(picks, Pick{StreamID: ch.StreamID, Key: ch.Key, Category: ch.Category})
		}
	}
	s.Guide247Picks = picks
	s.Guide247Order = nil
	s.Guide247Selected = nil
}

// prune247Picks is prunePicks for the 24/7 list, except duplicates
// are judged by channel key alone: the TV merges the 24/7 guide by
// key (first occurrence wins), so a second pick of the same key —
// even from another category — could never show.
func (s *Settings) prune247Picks() {
	if len(s.Catalog) == 0 || len(s.Guide247Picks) == 0 {
		return
	}
	out := []Pick{}
	seen := map[string]bool{}
	for _, p := range s.Guide247Picks {
		ch, ok := s.resolvePick(p)
		if !ok {
			continue
		}
		if seen[ch.Key] {
			continue
		}
		seen[ch.Key] = true
		out = append(out, Pick{StreamID: ch.StreamID, Key: ch.Key, Category: ch.Category})
	}
	s.Guide247Picks = out
}

// sort247Picks puts the 24/7 list into A–Z order by channel name
// (case-insensitive; the sort is stable, so channels with equal
// names keep their relative order), unless Matthew chose his own
// order ("mine"). It runs at the end of normalize, so the A–Z
// default reaches every list the app holds: a brand-new one, an
// existing file written before the mode existed, a list the tick
// migration just converted, and every save the page posts. Names
// come from the loaded catalog — the same names the page shows; a
// pick whose channel isn't in the catalog (nothing loaded yet)
// sorts by its key.
func (s *Settings) sort247Picks() {
	if s.Guide247OrderMode == "mine" || len(s.Guide247Picks) < 2 {
		return
	}
	type named struct {
		pick Pick
		name string
	}
	namedPicks := make([]named, len(s.Guide247Picks))
	for i, p := range s.Guide247Picks {
		name := p.Key
		if ch, ok := s.resolvePick(p); ok {
			name = ch.Name
		}
		namedPicks[i] = named{pick: p, name: strings.ToLower(name)}
	}
	sort.SliceStable(namedPicks, func(i, j int) bool {
		return namedPicks[i].name < namedPicks[j].name
	})
	for i := range namedPicks {
		s.Guide247Picks[i] = namedPicks[i].pick
	}
}

// findSettingsPath puts the settings file next to the executable, so the
// app and its settings travel together in one folder. If that folder is
// not writable, it falls back to the user's home folder.
func findSettingsPath() string {
	name := "Kelly-Vision-Setup-settings.json"
	if exe, err := os.Executable(); err == nil {
		dir := filepath.Dir(exe)
		probe := filepath.Join(dir, ".kelly-vision-setup-write-test")
		if f, err := os.Create(probe); err == nil {
			f.Close()
			os.Remove(probe)
			return filepath.Join(dir, name)
		}
	}
	if home, err := os.UserHomeDir(); err == nil {
		return filepath.Join(home, name)
	}
	return name
}

func loadSettings(path string) *Settings {
	s := newSettings()
	data, err := os.ReadFile(path)
	if err != nil {
		s.normalize()
		return s
	}
	if err := json.Unmarshal(data, s); err != nil {
		return newSettings()
	}
	s.normalize()
	return s
}

// saveSettings writes the settings atomically (temp file + rename).
func saveSettings(path string, s *Settings) error {
	data, err := json.MarshalIndent(s, "", "  ")
	if err != nil {
		return err
	}
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, data, 0600); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}

func contains(list []string, v string) bool {
	for _, x := range list {
		if x == v {
			return true
		}
	}
	return false
}

// normalizeHost trims whitespace and a trailing slash, and adds http://
// when the scheme is missing. The config contract wants scheme + host
// (+ port), no trailing path.
func normalizeHost(h string) string {
	h = strings.TrimSpace(h)
	h = strings.TrimSuffix(h, "/")
	if h != "" && !strings.Contains(h, "://") {
		h = "http://" + h
	}
	return h
}
