package main

import (
	"errors"
	"strconv"
	"strings"
)

// Config is the object the TV consumes. It is built to match CONFIG.md
// field-for-field; BuildConfig is covered by headless tests.
type Config struct {
	Version            int                 `json:"version"`
	Service            map[string]any      `json:"service"`
	MainCategories     []string            `json:"main_categories"`
	Guide247Categories []string            `json:"guide247_categories,omitempty"`
	Hidden             map[string][]string `json:"hidden,omitempty"`
	ChannelNumbers     map[string]string   `json:"channel_numbers,omitempty"`
	Guide247Numbers    map[string]string   `json:"guide247_numbers,omitempty"`
}

// BuildConfig turns the saved settings into the exact config object the
// TV app consumes (see CONFIG.md in the Kelly Vision project).
func BuildConfig(s *Settings) (*Config, error) {
	if len(s.Catalog) == 0 {
		return nil, errors.New("Load your channels first — there's nothing to send yet.")
	}

	cfg := &Config{Version: 1}

	// Service block. Xtream carries only the login; the TV derives the
	// playlist and guide addresses itself.
	if s.ServiceType == "m3u" {
		url := strings.TrimSpace(s.M3UUrl)
		if url == "" {
			return nil, errors.New("Type your playlist link first.")
		}
		cfg.Service = map[string]any{
			"type":    "m3u",
			"m3u_url": url,
		}
	} else {
		host := normalizeHost(s.Host)
		if host == "" || strings.TrimSpace(s.Username) == "" || s.Password == "" {
			return nil, errors.New("Fill in your service host, username, and password first.")
		}
		cfg.Service = map[string]any{
			"type":     "xtream",
			"host":     host,
			"username": strings.TrimSpace(s.Username),
			"password": s.Password,
			"epg_url":  "",
		}
	}

	// Kelly's list is an explicit picked list of channels, in the
	// order Matthew arranged them. The TV config is category-shaped,
	// so the picks compile down to it:
	//   - main_categories: the picks' categories, in the order they
	//     first appear in the picked list;
	//   - hidden: every channel of those categories that was NOT
	//     picked (so the TV shows exactly the picked channels);
	//   - channel_numbers: every picked channel's number is simply
	//     its position in the list — 1, 2, 3, ...
	picked := []Channel{}
	pickedSet := map[string]bool{} // category + "\x00" + key
	for _, p := range s.KellyPicks {
		ch, ok := s.resolvePick(p)
		if !ok {
			continue
		}
		id := ch.Category + "\x00" + ch.Key
		if pickedSet[id] {
			continue
		}
		pickedSet[id] = true
		picked = append(picked, ch)
	}

	// The 24/7 list is a picked list too, compiled the same way:
	// its categories in the order they first appear among the
	// picks. Duplicates are judged by channel key — the TV merges
	// the 24/7 guide by key, first occurrence wins, so a second
	// pick of the same key could never show.
	picked247 := []Channel{}
	picked247Set := map[string]bool{} // channel key
	picked247InCat := map[string]bool{}
	for _, p := range s.Guide247Picks {
		ch, ok := s.resolvePick(p)
		if !ok {
			continue
		}
		if picked247Set[ch.Key] {
			continue
		}
		picked247Set[ch.Key] = true
		picked247InCat[ch.Category+"\x00"+ch.Key] = true
		picked247 = append(picked247, ch)
	}
	guide247 := []string{}
	guide247Set := map[string]bool{}
	for _, ch := range picked247 {
		if !guide247Set[ch.Category] {
			guide247Set[ch.Category] = true
			guide247 = append(guide247, ch.Category)
		}
	}

	// A send needs something in it, but either list on its own is a
	// complete setup: Kelly's channels, a 24/7-only guide, or both.
	// Only a setup with neither is blocked.
	if len(picked) == 0 && len(picked247) == 0 {
		return nil, errors.New("Nothing to send yet — add channels to Kelly's list or to the 24/7 list.")
	}
	cfg.Guide247Categories = guide247

	cfg.MainCategories = []string{}
	mainSet := map[string]bool{}
	for _, ch := range picked {
		if !mainSet[ch.Category] {
			mainSet[ch.Category] = true
			cfg.MainCategories = append(cfg.MainCategories, ch.Category)
		}
	}

	// Hidden channels: in each main category, everything that was not
	// picked — the TV then shows exactly the picked channels. A
	// category that is only in the 24/7 list gets the same treatment
	// (the unpicked complement of its 24/7 picks). A category in
	// BOTH lists keeps the main list's complement: the hidden map is
	// shared, and the main guide's picks win so a 24/7 removal can
	// never hide a channel Kelly's list picked.
	hidden := map[string][]string{}
	for _, ch := range s.Catalog {
		if mainSet[ch.Category] {
			if !pickedSet[ch.Category+"\x00"+ch.Key] {
				hidden[ch.Category] = append(hidden[ch.Category], ch.Key)
			}
			continue
		}
		if guide247Set[ch.Category] && !picked247InCat[ch.Category+"\x00"+ch.Key] {
			hidden[ch.Category] = append(hidden[ch.Category], ch.Key)
		}
	}
	if len(hidden) > 0 {
		cfg.Hidden = hidden
	}

	// Channel numbers are purely positional: a picked channel's
	// number is its place in Kelly's list. (If the same channel key
	// was picked from two categories, the first position wins — the
	// TV shows that number for both.)
	numbers := map[string]string{}
	for i, ch := range picked {
		if _, taken := numbers[ch.Key]; !taken {
			numbers[ch.Key] = strconv.Itoa(i + 1)
		}
	}
	cfg.ChannelNumbers = numbers

	// The 24/7 analogue of channel_numbers: every 24/7 pick's key
	// maps to its position in the built 24/7 list. The TV orders
	// the merged 24/7 guide by these numbers (and lets a number
	// win over the shared hidden map — see BuildConfig's hidden
	// comment), so the drag order and per-channel removals are
	// honored exactly. Omitted when there are no 24/7 picks.
	if len(picked247) > 0 {
		numbers247 := map[string]string{}
		for i, ch := range picked247 {
			numbers247[ch.Key] = strconv.Itoa(i + 1)
		}
		cfg.Guide247Numbers = numbers247
	}

	return cfg, nil
}
