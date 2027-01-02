package web

import (
	"bytes"
	"io/fs"
	"net/http"
	"net/http/httptest"
	"os"
	"path"
	"strings"
	"testing"
)

// Separate top-level names prevent development runs satisfying release checks.
func TestDevComposeCreationPostgres(t *testing.T)  { TestComposeCreationPostgres(t) }
func TestDevComposeSharedPostgres(t *testing.T)    { TestComposeSharedPostgres(t) }
func TestDevComposeNpcImpactPostgres(t *testing.T) { TestComposeNpcImpactPostgres(t) }
func TestDevComposeExchangePostgres(t *testing.T)  { TestComposeExchangePostgres(t) }
func TestDevComposeMapScreenPostgres(t *testing.T) { TestComposeMapScreenPostgres(t) }
func TestDevComposeDisplayPostgres(t *testing.T)   { TestComposeDisplayPostgres(t) }
func TestDevComposeStockPostgres(t *testing.T)     { TestComposeStockPostgres(t) }
func TestDevComposeCastPostgres(t *testing.T)      { TestComposeCastPostgres(t) }

func TestDevComposeRedAmmoPostgres(t *testing.T)   { TestComposeRedAmmoPostgres(t) }
func TestDevComposeRedWeaponPostgres(t *testing.T) { TestComposeRedWeaponPostgres(t) }
func TestDevComposeRedImpactPostgres(t *testing.T) { TestComposeRedImpactPostgres(t) }

func TestDevComposeAtlasPostgres(t *testing.T) { TestComposeAtlasPostgres(t) }

func TestDevComposeReplacementPostgres(t *testing.T) {
	TestComposeReplacementPostgres(t)
}

func TestDevComposeManualActionPostgres(t *testing.T) {
	TestComposeManualActionPostgres(t)
}

func TestDevComposeWeaponInventoryPostgres(t *testing.T) {
	TestComposeWeaponInventoryPostgres(t)
}

func TestDevComposeInventoryInstancePostgres(t *testing.T) {
	TestComposeInventoryInstancePostgres(t)
}

func TestDevComposeRosterVitalsPostgres(t *testing.T) {
	TestComposeRosterVitalsPostgres(t)
}

func TestDevComposeDndConditionsPostgres(t *testing.T) {
	TestComposeDndConditionsPostgres(t)
}

func TestDevComposeDisplayMaterialsPostgres(t *testing.T) {
	TestComposeDisplayMaterialsPostgres(t)
}

func TestDevComposeDisplayControlsPostgres(t *testing.T) {
	TestComposeDisplayControlsPostgres(t)
}

func TestDevComposeDisplayLinksPostgres(t *testing.T) {
	TestComposeDisplayLinksPostgres(t)
}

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
	return developmentHandler(assets, doc)
}

func developmentHandler(assets fs.FS, doc []byte) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		name := strings.TrimPrefix(path.Clean(r.URL.Path), "/")
		if name != "" && name != "index.html" && fileExists(assets, name) {
			serveAsset(w, r, assets, name)
			return
		}
		if name != "" && name != "index.html" && strings.Contains(path.Base(name), ".") {
			http.NotFound(w, r)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		_, _ = w.Write(doc)
	})
}

func TestDevelopmentWizardReload(t *testing.T) {
	// After navigating to /#/char/:id the browser sends only "/" on reload.
	handler := developmentHandler(os.DirFS(t.TempDir()), []byte("app"))
	for _, route := range []string{"/", "/index.html", "/chars/new", "/char/test"} {
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, httptest.NewRequest(http.MethodGet, route, nil))
		if response.Code != http.StatusOK || response.Body.String() != "app" {
			t.Errorf("reload %s returned %d %q", route, response.Code, response.Body.String())
		}
	}
	missing := httptest.NewRecorder()
	handler.ServeHTTP(missing, httptest.NewRequest(http.MethodGet, "/missing.wasm", nil))
	if missing.Code != http.StatusNotFound {
		t.Errorf("missing asset returned %d", missing.Code)
	}
}
