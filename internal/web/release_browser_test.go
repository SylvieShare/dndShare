package web

import (
	"fmt"
	"io"
	"io/fs"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
)

// TestBrowserReleaseHarness runs only in the isolated process started by
// web-switch-smoke.mjs. The parent owns the API fixture and the test clock.
func TestBrowserReleaseHarness(t *testing.T) {
	root := os.Getenv("DND_TEST_RELEASE_ROOT")
	if root == "" {
		t.Skip("started by web-switch-smoke.mjs")
	}
	if !filepath.IsAbs(root) || filepath.Base(filepath.Dir(root)) != "web-switch" {
		t.Fatal("expected an isolated web-switch directory")
	}
	var retained fs.FS
	modes := []string{"vue", "split", "primary", "standalone"}
	switch os.Getenv("DND_TEST_RELEASE_SCOPE") {
	case "":
		retained = os.DirFS(filepath.Join(root, "retained"))
	case "standalone":
		modes = []string{"standalone"}
	default:
		t.Fatal("unknown browser fixture mode")
	}
	handlers := map[string]http.Handler{}
	for _, name := range modes {
		site := os.DirFS(filepath.Join(root, name))
		if name == "standalone" && (fileExists(site, "index.html") || fileExists(site, "legacy.html") || !fileExists(site, "dnd-worker.js")) {
			t.Fatal("expected standalone Compose assets without Vue")
		}
		entry := "index.html"
		if name == "primary" || name == "standalone" {
			entry = "compose.html"
		}
		if !fileExists(site, entry) {
			t.Fatal("missing staged web client", name)
		}
		handlers[name] = newSPAHandler(site, retained)
	}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		handler := handlers[r.Header.Get("X-Release-Fixture")]
		if handler == nil {
			http.NotFound(w, r)
			return
		}
		handler.ServeHTTP(w, r)
	}))
	defer server.Close()
	fmt.Println(server.URL)
	// Parent exit closes stdin, including after a failed browser assertion.
	if _, err := io.Copy(io.Discard, os.Stdin); err != nil {
		t.Fatal(err)
	}
}
