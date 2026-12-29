package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"net/url"
	"strings"
)

// This file loads the channel list from an Xtream service through its
// player_api. It only ever asks for LIVE categories and LIVE streams —
// movies live behind get_vod_streams and shows behind get_series, which
// this app never calls — so the list is live TV only by design. (The
// old get.php m3u_plus download mixed live, movies, and episodes
// together, which is the bug this replaces.)

// flexString decodes a JSON value that panels variously send as a
// string, a number, or null ("101", 101, null all occur in the wild).
type flexString string

func (f *flexString) UnmarshalJSON(b []byte) error {
	b = bytes.TrimSpace(b)
	if string(b) == "null" {
		*f = ""
		return nil
	}
	if len(b) > 0 && b[0] == '"' {
		var s string
		if err := json.Unmarshal(b, &s); err != nil {
			return err
		}
		*f = flexString(s)
		return nil
	}
	var n json.Number
	if err := json.Unmarshal(b, &n); err != nil {
		return err
	}
	*f = flexString(n.String())
	return nil
}

type apiCategory struct {
	ID   flexString `json:"category_id"`
	Name string     `json:"category_name"`
}

type apiStream struct {
	Name         string     `json:"name"`
	StreamID     flexString `json:"stream_id"`
	Icon         flexString `json:"stream_icon"`
	EPGChannelID flexString `json:"epg_channel_id"`
	CategoryID   flexString `json:"category_id"`
}

func playerAPIURL(host, username, password, action string) string {
	q := url.Values{}
	q.Set("username", username)
	q.Set("password", password)
	q.Set("action", action)
	return host + "/player_api.php?" + q.Encode()
}

// parseXtreamLive builds the live-only playlist from the two player_api
// answers. Channel keys follow CONFIG.md: the epg_channel_id (the
// playlist's tvg-id) when present, else the name key. Within a category
// the first occurrence of a key wins, as in parseM3U.
func parseXtreamLive(host, username, password string, catsBody, streamsBody []byte) (*Playlist, error) {
	badAnswer := fmt.Errorf("Your service answered in a way I don't understand — check the host name and try again.")
	var cats []apiCategory
	if err := json.Unmarshal(catsBody, &cats); err != nil {
		return nil, badAnswer
	}
	names := map[string]string{}
	for _, c := range cats {
		names[string(c.ID)] = c.Name
	}
	var streams []apiStream
	if err := json.Unmarshal(streamsBody, &streams); err != nil {
		return nil, badAnswer
	}
	pl := &Playlist{}
	seen := map[string]bool{} // category + "\x00" + key
	for _, st := range streams {
		name := strings.TrimSpace(st.Name)
		sid := strings.TrimSpace(string(st.StreamID))
		if name == "" || sid == "" {
			continue
		}
		ch := Channel{
			Name:     name,
			Category: names[string(st.CategoryID)],
			TvgID:    strings.TrimSpace(string(st.EPGChannelID)),
			Logo:     strings.TrimSpace(string(st.Icon)),
			StreamID: sid,
			// The same address the playlist itself would carry.
			URL: fmt.Sprintf("%s/live/%s/%s/%s.ts", host, username, password, sid),
		}
		ch.Key = channelKey(ch.TvgID, ch.Name)
		id := ch.Category + "\x00" + ch.Key
		if seen[id] {
			continue
		}
		seen[id] = true
		pl.Channels = append(pl.Channels, ch)
	}
	return pl, nil
}

// fetchXtreamLive loads only live TV from an Xtream service.
func fetchXtreamLive(s *Settings) (*Playlist, error) {
	host := normalizeHost(s.Host)
	if host == "" {
		return nil, fmt.Errorf("Type your service host first — it's the address your provider gave you.")
	}
	user := strings.TrimSpace(s.Username)
	if user == "" || s.Password == "" {
		return nil, fmt.Errorf("Type your service username and password first.")
	}
	catsBody, err := httpGet(playerAPIURL(host, user, s.Password, "get_live_categories"))
	if err != nil {
		return nil, err
	}
	streamsBody, err := httpGet(playerAPIURL(host, user, s.Password, "get_live_streams"))
	if err != nil {
		return nil, err
	}
	pl, err := parseXtreamLive(host, user, s.Password, catsBody, streamsBody)
	if err != nil {
		return nil, err
	}
	if len(pl.Channels) == 0 {
		return nil, fmt.Errorf("Your service didn't list any live TV channels — check your username and password.")
	}
	return pl, nil
}
