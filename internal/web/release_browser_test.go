package web

import (
	"fmt"
	"io"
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
	retained := os.DirFS(filepath.Join(root, "retained"))
	handlers := map[string]http.Handler{}
	for _, name := range []string{"vue", "split", "primary", "standalone"} {
		site := os.DirFS(filepath.Join(root, name))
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
