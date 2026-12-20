package main

import (
	"bufio"
	"crypto/rand"
	"encoding/hex"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"os/exec"
	"runtime"
	"strings"
	"time"
)

// The desktop only serves Stremio's public metadata. Never ask for provider links or login details.
const host = "127.0.0.1:17641"
const manifest = `{"id":"tv.couchrelay.local","name":"CouchRelay 4x","version":"0.2.0","description":"On-device relay for Android TV","resources":["stream"],"types":["movie","series"],"catalogs":[],"idPrefixes":["tt"]}`

func handler(path string) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Host != host || r.URL.Path != path || r.URL.RawQuery != "" {
			http.NotFound(w, r)
			return
		}
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Cache-Control", "no-store")
		switch r.Method {
		case "OPTIONS":
			w.Header().Set("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
			w.Header().Set("Access-Control-Allow-Headers", "content-type, accept")
			w.Header().Set("Access-Control-Allow-Private-Network", "true")
			w.WriteHeader(http.StatusNoContent)
		case "GET", "HEAD":
			w.Header().Set("Content-Type", "application/json")
			io.WriteString(w, manifest)
		default:
			w.WriteHeader(http.StatusMethodNotAllowed)
		}
	})
}

func install(in *bufio.Scanner) error {
	var id [16]byte
	if _, err := rand.Read(id[:]); err != nil {
		return err
	}
	key := hex.EncodeToString(id[:])
	path := "/" + key + "/manifest.json"
	listener, err := net.Listen("tcp4", host)
	if err != nil {
		return fmt.Errorf("close any other CouchRelay setup or port forward on %s and try again", host)
	}
	server := &http.Server{Handler: handler(path), ReadHeaderTimeout: 4 * time.Second, WriteTimeout: 5 * time.Second, IdleTimeout: 10 * time.Second, MaxHeaderBytes: 8192}
	defer server.Close()
	finished := make(chan error, 1)
	go func() { finished <- server.Serve(listener) }()
	fmt.Printf("\nTV match code     %s\n\n", strings.ToUpper(key[:8]))
	fmt.Println("1   Confirm Install in Stremio. If it doesn't open, paste this into Add addon on this computer:")
	fmt.Printf("\n    http://%s%s\n\n", host, path)
	fmt.Println("2   On the TV, start Find add-on. Open a movie in Stremio and return to CouchRelay.")
	fmt.Println("3   Compare the code before saving your AIOStreams link on the TV.")
	fmt.Println("\nKeep this window open until installed. Press Enter to close. Expires in 15 minutes.")
	link := "stremio://" + host + path
	var command *exec.Cmd
	switch runtime.GOOS {
	case "windows":
		command = exec.Command("rundll32.exe", "url.dll,FileProtocolHandler", link)
	case "darwin":
		command = exec.Command("open", link)
	case "linux":
		command = exec.Command("xdg-open", link)
	}
	if command != nil {
		go command.Run()
	}
	done := make(chan struct{})
	go func() { in.Scan(); close(done) }()
	select {
	case <-time.After(15 * time.Minute):
		return nil
	case <-done:
		return nil
	case <-finished:
		return fmt.Errorf("local setup stopped unexpectedly")
	}
}
func main() {
	in := bufio.NewScanner(os.Stdin)
	fmt.Println("CouchRelay 4x     /     First TV only\n\nAlready see CouchRelay 4x in your Stremio account? Close this window.\nFor a new account, sign in to Stremio Desktop and press Enter to open the install prompt.")
	if !in.Scan() {
		return
	}
	if err := install(in); err != nil {
		fmt.Println(err, "\nPress Enter to quit.")
		in.Scan()
	}
}
