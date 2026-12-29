package main

import (
	"bytes"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"
)

// tvPort is the port the TV's setup screen listens on (CONFIG.md).
const tvPort = 8848

type pingReply struct {
	OK            bool   `json:"ok"`
	App           string `json:"app"`
	Version       string `json:"version"`
	ConfigApplied bool   `json:"config_applied"`
	LastSendID    string `json:"last_send_id"`
}

// fetchPing reads the TV's /ping reply. The error is the raw
// transport/parse error; callers word it for the user.
func fetchPing(ip string, port int, client *http.Client) (*pingReply, error) {
	resp, err := client.Get(fmt.Sprintf("http://%s:%d/ping", ip, port))
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
	var pr pingReply
	if resp.StatusCode != 200 || json.Unmarshal(body, &pr) != nil || !pr.OK || pr.App != "kelly-vision" {
		return nil, fmt.Errorf("unexpected /ping reply (status %d)", resp.StatusCode)
	}
	return &pr, nil
}

// pingTV confirms a Kelly Vision TV is listening at ip:port.
func pingTV(ip string, port int, client *http.Client) error {
	if _, err := fetchPing(ip, port, client); err != nil {
		return fmt.Errorf("Couldn't find Kelly Vision on that TV — check the address, and make sure the TV is showing its setup screen (long-press the ⓘ button on its remote).")
	}
	return nil
}

// newSendID tags one send so the TV can later confirm it landed
// (it echoes the tag back in /ping as last_send_id).
func newSendID() string {
	var b [8]byte
	if _, err := rand.Read(b[:]); err != nil {
		return fmt.Sprintf("%016x", time.Now().UnixNano())
	}
	return hex.EncodeToString(b[:])
}

// confirmApplied asks the TV (a few times, over ~3 seconds) whether
// it accepted the send tagged sendID. Used when the POST connection
// dropped before the reply came back: the setup may well have landed
// anyway, and the TV's word on it beats guessing.
func confirmApplied(ip string, port int, sendID string) bool {
	client := &http.Client{Timeout: 2 * time.Second}
	for i := 0; i < 5; i++ {
		if i > 0 {
			time.Sleep(600 * time.Millisecond)
		}
		pr, err := fetchPing(ip, port, client)
		if err == nil && pr.LastSendID != "" && pr.LastSendID == sendID {
			return true
		}
	}
	return false
}

// pushToTV sends the pairing envelope {"pairing_code": ..., "send_id":
// ..., "config": ...} exactly as CONFIG.md specifies. code may be
// typed with a space ("482 910"); it is sent unspaced. Errors are
// plain-word messages.
//
// The confirmed result is true when the POST's reply was lost (the
// connection dropped mid-answer) but the TV confirmed via /ping that
// it holds this exact send — a success the caller words differently
// from a clean send.
func pushToTV(ip string, port int, code string, cfg *Config) (confirmed bool, err error) {
	ip = strings.TrimSpace(ip)
	if ip == "" {
		return false, fmt.Errorf("That TV doesn't have an address yet — type the address the TV shows on its setup screen.")
	}
	code = strings.ReplaceAll(strings.TrimSpace(code), " ", "")
	if len(code) != 6 {
		return false, fmt.Errorf("The code should be 6 numbers — check the code on the TV screen and try again.")
	}
	for _, r := range code {
		if r < '0' || r > '9' {
			return false, fmt.Errorf("The code should be 6 numbers — check the code on the TV screen and try again.")
		}
	}
	client := &http.Client{Timeout: 5 * time.Second}
	if err := pingTV(ip, port, client); err != nil {
		return false, err
	}
	sendID := newSendID()
	envelope := map[string]any{
		"pairing_code": code,
		"send_id":      sendID,
		"config":       cfg,
	}
	data, err := json.Marshal(envelope)
	if err != nil {
		return false, fmt.Errorf("Something went wrong getting the setup ready — try again.")
	}
	postClient := &http.Client{Timeout: 15 * time.Second}
	resp, err := postClient.Post(fmt.Sprintf("http://%s:%d/config", ip, port),
		"application/json", bytes.NewReader(data))
	if err != nil {
		// The connection dropped before (or while) the TV answered.
		// The TV applies a setup after replying, but a lost reply
		// doesn't prove a lost setup — ask the TV before failing.
		if confirmApplied(ip, port, sendID) {
			return true, nil
		}
		return false, fmt.Errorf("The TV stopped answering while the setup was being sent — check that its setup screen is still open and try again.")
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
	if resp.StatusCode == 403 {
		return false, fmt.Errorf("The TV said that code doesn't match — check the code on the TV screen and try again.")
	}
	var reply struct {
		OK bool `json:"ok"`
	}
	if resp.StatusCode != 200 || json.Unmarshal(body, &reply) != nil || !reply.OK {
		return false, fmt.Errorf("The TV didn't accept the setup (code %d) — try again.", resp.StatusCode)
	}
	return false, nil
}

// PushConfig is pushToTV on the standard Kelly Vision port.
func PushConfig(ip, code string, cfg *Config) (bool, error) {
	return pushToTV(ip, tvPort, code, cfg)
}
