package web

import (
	"io"
	"log"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"dndshare/internal/config"
)

func TestSessionCookiesPersistForThirtyDays(t *testing.T) {
	s := New(config.Config{SecureCookie: "false"}, nil, nil)
	recorder := httptest.NewRecorder()
	request := httptest.NewRequest("POST", "/api/user/auth", nil)

	s.setSessionCookies(recorder, request, 42, "00000000-0000-4000-8000-000000000000")

	cookies := recorder.Result().Cookies()
	if len(cookies) != 2 {
		t.Fatalf("want 2 session cookies, got %d", len(cookies))
	}
	for _, cookie := range cookies {
		if cookie.MaxAge != sessionCookieMaxAge {
			t.Errorf("cookie %q MaxAge: want %d, got %d", cookie.Name, sessionCookieMaxAge, cookie.MaxAge)
		}
		if !cookie.HttpOnly {
			t.Errorf("cookie %q must remain HttpOnly", cookie.Name)
		}
	}
}

func TestRecovererDoesNotExposePanicDetails(t *testing.T) {
	originalLog := log.Writer()
	log.SetOutput(io.Discard)
	defer log.SetOutput(originalLog)
	server := &Server{}
	handler := server.recoverer(http.HandlerFunc(func(http.ResponseWriter, *http.Request) {
		panic("database password is secret")
	}))
	recorder := httptest.NewRecorder()
	handler.ServeHTTP(recorder, httptest.NewRequest("GET", "/api/test", nil))

	if recorder.Code != http.StatusInternalServerError {
		t.Fatalf("want 500, got %d", recorder.Code)
	}
	if strings.Contains(recorder.Body.String(), "database password") {
		t.Fatalf("panic details leaked to the response: %s", recorder.Body.String())
	}
}

func TestClearedSessionCookiesExpireImmediately(t *testing.T) {
	s := New(config.Config{SecureCookie: "true"}, nil, nil)
	recorder := httptest.NewRecorder()
	request := httptest.NewRequest("POST", "/api/user/logout", nil)

	s.clearSessionCookies(recorder, request)

	cookies := recorder.Result().Cookies()
	if len(cookies) != 2 {
		t.Fatalf("want two deletion cookies, got %d", len(cookies))
	}
	for i, name := range []string{cookieSessionID, cookieSessionUUID} {
		cookie := cookies[i]
		if cookie.Name != name || cookie.Value != "" || cookie.MaxAge != -1 || !cookie.Expires.Equal(time.Unix(0, 0)) {
			t.Errorf("cookie %q must have an empty value and immediate expiry", name)
		}
		if cookie.Path != "/" || !cookie.Secure || !cookie.HttpOnly || cookie.SameSite != http.SameSiteLaxMode {
			t.Errorf("cookie %q must retain the session attributes on deletion", name)
		}
	}
}
