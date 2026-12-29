package main

import (
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"
)

// httpGet downloads a URL and returns the body. All errors are
// plain-word messages meant to be shown to Matthew as-is.
func httpGet(target string) ([]byte, error) {
	req, err := http.NewRequest("GET", target, nil)
	if err != nil {
		return nil, fmt.Errorf("That address doesn't look right — check it and try again.")
	}
	req.Header.Set("User-Agent", "KellyVisionSetup/1.0")
	client := &http.Client{Timeout: 90 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		return nil, fmt.Errorf("That address didn't answer — check the host name and your internet connection.")
	}
	defer resp.Body.Close()
	if resp.StatusCode == 401 || resp.StatusCode == 403 {
		return nil, fmt.Errorf("Your service said the login isn't right (code %d) — check your username and password.", resp.StatusCode)
	}
	if resp.StatusCode != 200 {
		return nil, fmt.Errorf("Your service answered with an error (code %d) — check the address and try again.", resp.StatusCode)
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, 128<<20))
	if err != nil {
		return nil, fmt.Errorf("The answer stopped downloading halfway — try again.")
	}
	return body, nil
}

// fetchPlaylist loads the LIVE channel list for the chosen service
// type. Xtream services are asked through the player_api, which only
// lists live TV (see xtream.go); a playlist link is parsed as M3U with
// the movies and shows filtered out (see m3u.go).
func fetchPlaylist(s *Settings) (*Playlist, error) {
	if s.ServiceType == "m3u" {
		return fetchM3UPlaylist(s)
	}
	return fetchXtreamLive(s)
}

func fetchM3UPlaylist(s *Settings) (*Playlist, error) {
	target := strings.TrimSpace(s.M3UUrl)
	if target == "" {
		return nil, fmt.Errorf("Type your playlist link first.")
	}
	body, err := httpGet(target)
	if err != nil {
		return nil, err
	}
	pl := parseM3U(string(body))
	if len(pl.Channels) == 0 {
		if pl.Skipped > 0 {
			return nil, fmt.Errorf("That playlist only had movies and shows in it — no live channels. Check the link and try again.")
		}
		return nil, fmt.Errorf("That playlist didn't have any channels in it — check the address and your login.")
	}
	return pl, nil
}

// plural renders "1 channel" / "7 channels" (pass the plural form when
// it isn't just the singular + "s", e.g. "category" / "categories").
func plural(n int, one string, many ...string) string {
	word := one
	if n != 1 {
		if len(many) > 0 {
			word = many[0]
		} else {
			word = one + "s"
		}
	}
	return fmt.Sprintf("%d %s", n, word)
}

// loadSummary is the plain-word status line shown after a load: live
// counts only, and in playlist-link mode it says how many movies and
// shows were left out.
func loadSummary(s *Settings, pl *Playlist) string {
	cats := plural(len(pl.Categories()), "category", "categories")
	if s.ServiceType == "m3u" {
		msg := fmt.Sprintf("Loaded %s in %s.", plural(len(pl.Channels), "channel"), cats)
		if pl.Skipped > 0 {
			msg = fmt.Sprintf("Loaded %s in %s — left out %s.",
				plural(len(pl.Channels), "channel"), cats,
				plural(pl.Skipped, "movie and show", "movies and shows"))
		}
		return msg
	}
	return fmt.Sprintf("Loaded %s in %s.", plural(len(pl.Channels), "live channel"), cats)
}
