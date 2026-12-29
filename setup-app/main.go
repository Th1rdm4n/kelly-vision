package main

import (
	_ "embed"
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"os/exec"
	"runtime"
	"sync"
)

//go:embed index.html
var page []byte

var (
	mu           sync.Mutex
	settings     *Settings
	settingsPath string
)

func main() {
	settingsPath = findSettingsPath()
	settings = loadSettings(settingsPath)

	mux := http.NewServeMux()
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/" {
			http.NotFound(w, r)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Write(page)
	})
	mux.HandleFunc("/api/state", handleState)
	mux.HandleFunc("/api/load", handleLoad)
	mux.HandleFunc("/api/push", handlePush)
	mux.HandleFunc("/api/config", handleConfig)

	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		fmt.Println("Could not start:", err)
		fmt.Scanln()
		return
	}
	addr := "http://" + ln.Addr().String() + "/"
	fmt.Println("Kelly Vision Setup running at", addr)
	fmt.Println("Your setup is saved in:", settingsPath)
	fmt.Println("Close this window to quit.")
	if runtime.GOOS == "windows" {
		exec.Command("rundll32", "url.dll,FileProtocolHandler", addr).Start()
	}
	http.Serve(ln, mux)
}

func writeJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json")
	json.NewEncoder(w).Encode(v)
}

func jsonErr(w http.ResponseWriter, msg string) {
	writeJSON(w, map[string]string{"error": msg})
}

// handleState returns the saved settings on GET and replaces + saves
// them on POST (the page auto-saves after every change).
func handleState(w http.ResponseWriter, r *http.Request) {
	mu.Lock()
	defer mu.Unlock()
	switch r.Method {
	case http.MethodGet:
		writeJSON(w, settings)
	case http.MethodPost:
		var in Settings
		if err := json.NewDecoder(r.Body).Decode(&in); err != nil {
			jsonErr(w, "That save didn't work — try again.")
			return
		}
		in.normalize()
		settings = &in
		if err := saveSettings(settingsPath, settings); err != nil {
			jsonErr(w, "Couldn't save your setup to this PC — changes will last until you close the app.")
			return
		}
		writeJSON(w, map[string]bool{"ok": true})
	default:
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
	}
}

// handleLoad fetches the playlist for the service details in the saved
// settings, refreshes the catalog, and returns a summary.
func handleLoad(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	mu.Lock()
	defer mu.Unlock()
	pl, err := fetchPlaylist(settings)
	if err != nil {
		jsonErr(w, err.Error())
		return
	}
	settings.Catalog = pl.Channels
	cats := pl.Categories()
	// An old settings file that was waiting for a catalog migrates
	// now; picks for channels the new playlist no longer has drop out.
	settings.migrateLegacy()
	settings.migrate247()
	settings.prunePicks()
	settings.prune247Picks()
	settings.sort247Picks()
	saveSettings(settingsPath, settings)
	writeJSON(w, map[string]any{
		"ok":         true,
		"channels":   len(pl.Channels),
		"categories": len(cats),
		"skipped":    pl.Skipped,
		"summary":    loadSummary(settings, pl),
		"settings":   settings,
	})
}

// handlePush builds the config from the saved settings and pushes it to
// one TV. Body: {"ip": "...", "code": "123456"}.
func handlePush(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var in struct {
		IP   string `json:"ip"`
		Code string `json:"code"`
	}
	if err := json.NewDecoder(r.Body).Decode(&in); err != nil {
		jsonErr(w, "That send didn't work — try again.")
		return
	}
	mu.Lock()
	cfg, err := BuildConfig(settings)
	mu.Unlock()
	if err != nil {
		jsonErr(w, err.Error())
		return
	}
	confirmed, err := PushConfig(in.IP, in.Code, cfg)
	if err != nil {
		jsonErr(w, err.Error())
		return
	}
	if confirmed {
		// The reply was lost in transit but the TV confirmed it
		// holds this setup — word it so Matthew knows it landed.
		writeJSON(w, map[string]any{"ok": true,
			"note": "Sent — the TV confirmed it has the setup"})
		return
	}
	writeJSON(w, map[string]bool{"ok": true})
}

// handleConfig returns the config that would be sent, for inspection.
func handleConfig(w http.ResponseWriter, r *http.Request) {
	mu.Lock()
	defer mu.Unlock()
	cfg, err := BuildConfig(settings)
	if err != nil {
		jsonErr(w, err.Error())
		return
	}
	writeJSON(w, cfg)
}
