package web

import (
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"testing"

	"dndshare/internal/config"
)

// TestComposeReleasePostgres serves the staged release bytes and a real isolated API.
// Only static routing uses the preview hostname. Credentials stay on loopback.
func TestComposeReleasePostgres(t *testing.T) {
	runComposeFixture(t, "release-postgres.mjs", "Навигатор")
}

func TestComposePartyPostgres(t *testing.T) {
	runComposeFixture(t, "party-postgres.mjs", "Проводник")
}

func runComposeFixture(t *testing.T, script, expected string) {
	t.Helper()
	root := os.Getenv("DND_COMPOSE_RELEASE")
	if root == "" {
		t.Skip("requires a staged split web release")
	}
	if !filepath.IsAbs(root) || filepath.Base(root) != "split" ||
		filepath.Base(filepath.Dir(filepath.Dir(root))) != "web-switch" {
		t.Fatal("expected absolute build/web-switch/run-*/split path")
	}
	assets := os.DirFS(root)
	if !fileExists(assets, "compose.html") || !fileExists(assets, "index.html") {
		t.Fatal("missing split site")
	}
	f := newAuthHTTPFixture(t)
	owner := authClient(t)
	f.request(owner, "POST", "/api/user/registration", `{"login":"release-owner","password":"local-owner-pass"}`, 200)
	f.request(owner, "PUT", "/api/account/tutorials", `{"flowId":"character","sourceKey":"edition:1","device":"mobile","revision":59,"status":"completed"}`, 204)
	other := authClient(t)
	f.request(other, "POST", "/api/user/registration", `{"login":"release-guest","password":"local-guest-pass"}`, 200)
	f.request(other, "PUT", "/api/account/tutorials", `{"flowId":"character","sourceKey":"edition:1","device":"mobile","revision":59,"status":"completed"}`, 204)
	_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES (1,'DND5');
        INSERT INTO dndshare."char"(uuid,user_id,template_id,source_version_id,data,public_visible)
        SELECT '61000000-0000-4000-8000-000000000001',id,1,1,'{"values":{"name":"Аделина","hp":{"current":21,"max":29}}}',false
        FROM dndshare.users WHERE login='release-owner'`)
	if err != nil {
		t.Fatal(err)
	}
	api := New(config.Config{SecureCookie: "false"}, f.store, nil).Handler()
	site := newSPAHandler(assets, nil)
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if isAPIPath(r.URL.Path) {
			api.ServeHTTP(w, r)
			return
		}
		r.Host = "new.dndshare.ru"
		site.ServeHTTP(w, r)
	}))
	defer server.Close()
	cmd := exec.CommandContext(t.Context(), "node", filepath.Join("../../compose/scripts", script), server.URL, documentTestCharacter)
	// The browser needs the loopback origin, not the database connection.
	cmd.Env = append(os.Environ(), "DNDSHARE_TEST_DSN=", "DATABASE_URL=")
	if output, err := cmd.CombinedOutput(); err != nil {
		t.Fatalf("Compose / PostgreSQL: %v\n%s", err, output)
	} else {
		t.Log(string(output))
	}
	var origin string
	if err = f.pool.QueryRow(t.Context(), `SELECT data #>> '{values,person_origin}' FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter).Scan(&origin); err != nil || origin != expected {
		t.Fatalf("unexpected persisted origin %q: %v", origin, err)
	}
}
