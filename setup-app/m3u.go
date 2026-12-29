package main

import (
	"regexp"
	"strings"
)

// Channel is one parsed playlist entry. Key is the identity used by the
// config's "hidden" and "channel_numbers" maps: the tvg-id when present,
// otherwise "name:" + the lowercased channel name (see CONFIG.md).
type Channel struct {
	Key      string `json:"key"`
	Name     string `json:"name"`
	Category string `json:"category"`
	TvgID    string `json:"tvg_id"`
	Logo     string `json:"logo"`
	StreamID string `json:"stream_id"`
	URL      string `json:"url"`
}

// Playlist is a parsed M3U/M3U-Plus document.
type Playlist struct {
	EPGURL   string // url-tvg / x-tvg-url from the header, if any
	Channels []Channel
	Skipped  int // entries left out because they are movies/shows (VOD)
}

var attrRe = regexp.MustCompile(`([A-Za-z0-9_-]+)="([^"]*)"`)

// channelKey implements the CONFIG.md channel-key rule.
func channelKey(tvgID, name string) string {
	if tvgID != "" {
		return tvgID
	}
	return "name:" + strings.ToLower(name)
}

// streamIDFromURL pulls the Xtream stream id out of a stream URL:
// http://host/live/user/pass/12345.ts -> "12345". Returns "" when the
// last path segment doesn't look like an id.
func streamIDFromURL(u string) string {
	if i := strings.Index(u, "?"); i >= 0 {
		u = u[:i]
	}
	u = strings.TrimSuffix(u, "/")
	seg := u[strings.LastIndex(u, "/")+1:]
	if i := strings.LastIndex(seg, "."); i > 0 {
		seg = seg[:i]
	}
	if seg == "" {
		return ""
	}
	for _, r := range seg {
		if r < '0' || r > '9' {
			return ""
		}
	}
	return seg
}

// vodExts are file extensions that mark a stream URL as a movie or
// episode file rather than a live channel.
var vodExts = []string{".mp4", ".mkv", ".avi", ".mov", ".mpg"}

// isVODURL reports whether a stream URL points at video-on-demand
// content: Xtream serves movies under /movie/ and series episodes under
// /series/, and VOD files carry a movie-file extension. Live channels
// (.ts, .m3u8, or extensionless) are not VOD.
func isVODURL(u string) bool {
	if i := strings.IndexAny(u, "?#"); i >= 0 {
		u = u[:i]
	}
	low := strings.ToLower(u)
	if strings.Contains(low, "/movie/") || strings.Contains(low, "/series/") {
		return true
	}
	for _, ext := range vodExts {
		if strings.HasSuffix(low, ext) {
			return true
		}
	}
	return false
}

// parseM3U parses an M3U/M3U-Plus playlist. Within a category, the first
// occurrence of a channel key wins (later duplicates are dropped), and
// channels keep playlist order. Movie and show (VOD) entries are left
// out and counted in Playlist.Skipped — Kelly Vision is live TV only.
func parseM3U(text string) *Playlist {
	pl := &Playlist{}
	lines := strings.Split(text, "\n")
	seen := map[string]bool{} // category + "\x00" + key
	var pending *Channel
	flush := func(url string) {
		if pending == nil {
			return
		}
		if isVODURL(url) {
			pl.Skipped++
			pending = nil
			return
		}
		pending.URL = url
		pending.StreamID = streamIDFromURL(url)
		id := pending.Category + "\x00" + pending.Key
		if !seen[id] {
			seen[id] = true
			pl.Channels = append(pl.Channels, *pending)
		}
		pending = nil
	}
	for _, raw := range lines {
		line := strings.TrimSpace(raw)
		if line == "" {
			continue
		}
		switch {
		case strings.HasPrefix(line, "#EXTM3U"):
			attrs := map[string]string{}
			for _, m := range attrRe.FindAllStringSubmatch(line, -1) {
				attrs[strings.ToLower(m[1])] = m[2]
			}
			if v := attrs["url-tvg"]; v != "" {
				pl.EPGURL = v
			} else if v := attrs["x-tvg-url"]; v != "" {
				pl.EPGURL = v
			}
		case strings.HasPrefix(line, "#EXTINF:"):
			rest := line[len("#EXTINF:"):]
			// Skip the duration token.
			if i := strings.IndexAny(rest, " \t"); i >= 0 {
				rest = rest[i+1:]
			}
			attrs := map[string]string{}
			lastEnd := 0
			for _, m := range attrRe.FindAllStringSubmatchIndex(rest, -1) {
				attrs[strings.ToLower(rest[m[2]:m[3]])] = rest[m[4]:m[5]]
				lastEnd = m[1]
			}
			name := strings.TrimSpace(rest[lastEnd:])
			name = strings.TrimSpace(strings.TrimPrefix(name, ","))
			if name == "" {
				pending = nil
				continue
			}
			ch := &Channel{
				Name:     name,
				Category: attrs["group-title"],
				TvgID:    attrs["tvg-id"],
				Logo:     attrs["tvg-logo"],
			}
			ch.Key = channelKey(ch.TvgID, ch.Name)
			pending = ch
		case strings.HasPrefix(line, "#"):
			// Other directives (#EXTGRP, #EXTVLCOPT, ...) are ignored;
			// a pending EXTINF stays pending until its URL line.
			continue
		default:
			flush(line)
		}
	}
	return pl
}

// Categories returns the category names in first-appearance order.
func (pl *Playlist) Categories() []string {
	var out []string
	seen := map[string]bool{}
	for _, ch := range pl.Channels {
		if !seen[ch.Category] {
			seen[ch.Category] = true
			out = append(out, ch.Category)
		}
	}
	return out
}

// ChannelsIn returns the channels of one category, in playlist order.
func (pl *Playlist) ChannelsIn(category string) []Channel {
	var out []Channel
	for _, ch := range pl.Channels {
		if ch.Category == category {
			out = append(out, ch)
		}
	}
	return out
}
