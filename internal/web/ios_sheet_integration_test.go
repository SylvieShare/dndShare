package web

import (
	"crypto/tls"
	"fmt"
	"net"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"sync"
	"testing"

	"dndshare/internal/config"
)

func TestIOSSheetPostgres(t *testing.T) {
	device := os.Getenv("DND_IOS_SIMULATOR")
	if device == "" {
		t.Skip("requires an isolated iOS simulator")
	}
	derived := os.Getenv("DND_IOS_DERIVED_DATA")
	output := os.Getenv("DND_IOS_PROOF")
	if !filepath.IsAbs(derived) || !filepath.IsAbs(output) {
		t.Fatal("expected absolute Xcode build and proof directories")
	}
	cert, err := tls.LoadX509KeyPair(os.Getenv("DND_IOS_TLS_CERT"), os.Getenv("DND_IOS_TLS_KEY"))
	if err != nil {
		t.Fatal(err)
	}
	listener, err := net.Listen("tcp4", "127.0.0.1:18645")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = listener.Close() })

	sheet := dndReleaseSheet
	sheet.document = `{"values":{"name":"Аделина","hp":{"current":21,"max":29},"person_origin":"Harbor"}}`
	f := seedComposeSheetFixture(t, sheet)
	var characterID, initialVersion int64
	if err = f.pool.QueryRow(t.Context(), `SELECT id,version FROM dndshare."char" WHERE uuid=$1`,
		documentTestCharacter).Scan(&characterID, &initialVersion); err != nil {
		t.Fatal(err)
	}
	actor := "/api/char/" + documentTestCharacter
	owner, master := authClient(t), authClient(t)
	f.request(master, "POST", "/api/user/auth", `{"login":"release-guest","password":"local-guest-pass"}`, 200)
	f.request(master, "GET", actor, "", 401)
	room, _ := f.request(master, "POST", "/api/sessions", `{"name":"Контрольная партия iOS","systemId":1,"sourceVersionId":1}`, 200)
	session, ok := room["uuid"].(string)
	if !ok || session == "" {
		t.Fatal("missing fixture session")
	}
	f.request(owner, "POST", "/api/user/auth", `{"login":"release-owner","password":"local-owner-pass"}`, 200)
	f.request(owner, "POST", "/api/sessions/"+session+"/join", fmt.Sprintf(`{"charId":%d}`, characterID), 204)

	api := New(config.Config{SecureCookie: "true"}, f.store, nil).Handler()
	mux := http.NewServeMux()
	mux.HandleFunc("GET /fixture/ready", func(w http.ResponseWriter, _ *http.Request) {
		writeJSON(w, http.StatusOK, map[string]string{"sheet": documentTestCharacter})
	})
	type sessionCookies struct {
		user, session bool
	}
	var observations sync.Mutex
	postLogoutReads := make(map[string]sessionCookies)
	var loggedOutSession string
	waitingForNewLogin := false
	mux.HandleFunc("/api/", func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/api/user/auth", "/api/user/checkAuth", "/api/user/logout", "/api/chars", actor:
			_, userErr := r.Cookie(cookieSessionID)
			sessionCookie, sessionErr := r.Cookie(cookieSessionUUID)
			cookies := sessionCookies{user: userErr == nil, session: sessionErr == nil}
			t.Logf("iOS fixture %s %s, user cookie: %t, session cookie: %t", r.Method, r.URL.Path, cookies.user, cookies.session)
			observations.Lock()
			switch r.URL.Path {
			case "/api/user/logout":
				if cookies.user && cookies.session {
					loggedOutSession = sessionCookie.Value
					waitingForNewLogin = true
				}
			case "/api/user/checkAuth", actor, "/api/user/auth":
				if waitingForNewLogin {
					postLogoutReads[r.URL.Path] = cookies
					if r.URL.Path == "/api/user/auth" {
						waitingForNewLogin = false
					}
				}
			}
			observations.Unlock()
		}
		api.ServeHTTP(w, r)
	})
	server := &http.Server{Handler: mux}
	t.Cleanup(func() { _ = server.Close() })
	go func() {
		if err := server.Serve(tls.NewListener(listener, &tls.Config{
			Certificates: []tls.Certificate{cert},
			MinVersion:   tls.VersionTLS12,
		})); err != nil && err != http.ErrServerClosed {
			t.Errorf("iOS fixture server: %v", err)
		}
	}()

	cmd := exec.CommandContext(t.Context(), "xcodebuild", "-project", "ios/DndShare.xcodeproj",
		"-scheme", "DndShare-SimulatorSmoke", "-destination", "id="+device, "-derivedDataPath", derived,
		"-parallel-testing-enabled", "NO", "-resultBundlePath", filepath.Join(output, "Sheet.xcresult"),
		"-only-testing:DndShareUITests/AuthenticatedSheetSmokeTests", "CODE_SIGNING_ALLOWED=NO",
		"ARCHS=arm64", "ONLY_ACTIVE_ARCH=NO", "test-without-building")
	cmd.Dir = "../../compose"
	cmd.Env = append(os.Environ(), "DNDSHARE_TEST_DSN=", "DATABASE_URL=", "DND_IOS_TLS_KEY=")
	cmd.Stdout, cmd.Stderr = os.Stdout, os.Stderr
	if err = cmd.Run(); err != nil {
		t.Fatalf("native iOS UI test: %v", err)
	}

	observations.Lock()
	for _, path := range []string{"/api/user/checkAuth", actor, "/api/user/auth"} {
		if cookies, ok := postLogoutReads[path]; !ok || cookies.user || cookies.session {
			t.Errorf("expected a request without session cookies after logout at %s: seen=%t, user=%t, session=%t",
				path, ok, cookies.user, cookies.session)
		}
	}
	revoked := loggedOutSession
	observations.Unlock()
	if revoked == "" {
		t.Fatal("expected logout from the authenticated iOS process")
	}
	ownerUser, err := f.store.FindUserByLogin(t.Context(), "release-owner")
	if err != nil {
		t.Fatal(err)
	}
	if active, err := f.store.CheckSession(t.Context(), ownerUser.ID, revoked); err != nil || active {
		t.Fatalf("the iOS session must be revoked: active=%t, err=%v", active, err)
	}

	var origin string
	var version int64
	var changes, authors int
	err = f.pool.QueryRow(t.Context(), `SELECT c.data#>>'{values,person_origin}',c.version,
 (SELECT count(*) FROM dndshare.character_change WHERE char_id=c.id),
 (SELECT count(DISTINCT author_user_id) FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE c.uuid=$1`, documentTestCharacter).Scan(&origin, &version, &changes, &authors)
	if err != nil || origin != "From the GM" || version != initialVersion+2 || changes != 2 || authors != 2 {
		t.Fatalf("expected one owner edit and one master edit: origin=%q version=%d changes=%d authors=%d err=%v",
			origin, version, changes, authors, err)
	}
}
