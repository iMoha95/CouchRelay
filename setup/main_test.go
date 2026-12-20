package main

import (
	"encoding/json"
	"net/http/httptest"
	"os"
	"regexp"
	"strconv"
	"strings"
	"testing"
)

func TestLocalInstall(t *testing.T) {
	const path = "/fake/manifest.json"
	for _, v := range []struct {
		method, host, path string
		status             int
	}{
		{"GET", host, path, 200}, {"HEAD", host, path, 200}, {"OPTIONS", host, path, 204}, {"POST", host, path, 405},
		{"GET", "invalid", path, 404}, {"GET", host, "/other/manifest.json", 404}, {"GET", host, path + "?a", 404}, {"GET", host, "/status", 404}} {
		r := httptest.NewRequest(v.method, "http://"+v.host+v.path, nil)
		w := httptest.NewRecorder()
		handler(path).ServeHTTP(w, r)
		if w.Code != v.status {
			t.Fatal(v, w.Code)
		}
		if v.status == 200 && w.Body.String() != manifest {
			t.Fatal("metadata mismatch")
		}
	}
	var data struct {
		ID      string
		Version string
	}
	if json.Unmarshal([]byte(manifest), &data) != nil || data.ID != "tv.couchrelay.local" {
		t.Fatal("unexpected id")
	}
	src, err := os.ReadFile("../src/Server.java")
	if err != nil {
		t.Fatal(err)
	}
	// The Java formatter may wrap the JSON into several adjacent string literals.
	declaration := regexp.MustCompile("(?s)String MANIFEST\\s*=([^;]+);").FindSubmatch(src)
	if declaration == nil {
		t.Fatal("missing TV manifest")
	}
	var assembled strings.Builder
	for _, part := range strings.Split(string(declaration[1]), "+") {
		decoded, err := strconv.Unquote(strings.TrimSpace(part))
		if err != nil {
			t.Fatal(err)
		}
		assembled.WriteString(decoded)
	}
	if assembled.String() != manifest {
		t.Fatal("TV and desktop manifest mismatch")
	}
	xml, err := os.ReadFile("../AndroidManifest.xml")
	if err != nil || !strings.Contains(string(xml), "android:versionName="+strconv.Quote(data.Version)) {
		t.Fatal("APK version mismatch")
	}
}
