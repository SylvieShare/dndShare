package web

import (
	"bytes"
	"io/fs"
	"net/http"
	"os"
	"path"
	"strings"
	"testing"
)

// Separate top-level names prevent development runs satisfying release checks.
func TestDevComposeNpcImpactPostgres(t *testing.T) { TestComposeNpcImpactPostgres(t) }
func TestDevComposeExchangePostgres(t *testing.T)  { TestComposeExchangePostgres(t) }
func TestDevComposeStockPostgres(t *testing.T)     { TestComposeStockPostgres(t) }
func TestDevComposeCastPostgres(t *testing.T)      { TestComposeCastPostgres(t) }

func isComposeDevelopmentTest(t *testing.T) bool {
	return strings.HasPrefix(t.Name(), "TestDevCompose")
}

func composeDevelopmentSite(t *testing.T) http.Handler {
	t.Helper()
	if os.Getenv("DND_COMPOSE_UI_DEV") != "1" {
		t.Skip("requires explicit compose-db --dev")
	}
	if os.Getenv("DND_COMPOSE_RELEASE") != "" {
		t.Fatal("cannot mix a staged release and uiDev")
	}
	assets := os.DirFS("../../compose/build/ui-dev")
	doc, err := fs.ReadFile(assets, "index.html")
	if err != nil || !bytes.Contains(doc, []byte("<head>")) || !fileExists(assets, "dndshare.js") || fileExists(assets, "worker.js") {
		t.Fatal("expected :shared:uiDev output without a service worker")
	}
	doc = bytes.Replace(doc, []byte("<head>"), []byte(`<head><base href="/">`), 1)
	t.Log("development UI with isolated API, no release validation")
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		name := strings.TrimPrefix(path.Clean(r.URL.Path), "/")
		if name != "" && name != "index.html" && fileExists(assets, name) {
			serveAsset(w, r, assets, name)
			return
		}
		if name != "index.html" && strings.Contains(path.Base(name), ".") {
			http.NotFound(w, r)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		_, _ = w.Write(doc)
	})
}
