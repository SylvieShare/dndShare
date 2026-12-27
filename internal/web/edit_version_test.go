package web

import (
	"dndshare/internal/store"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestConditionalEditVersion(t *testing.T) {
	for _, tc := range []struct {
		query         string
		valid, legacy bool
	}{
		{"", true, true}, {"?expectedVersion=2026-01-03T02%3A04%3A00.123456Z", true, false},
		{"?expectedVersion=", false, false}, {"?expectedVersion=wrong", false, false},
		{"?expectedVersion=2026-01-03T02:04:00Z&expectedVersion=", false, false},
		{"?expectedVersion=%xx", false, false},
	} {
		req := httptest.NewRequest("PUT", "/api/items/1"+tc.query, nil)
		w := httptest.NewRecorder()
		stamp, ok := itemEditVersion(w, req)
		if ok != tc.valid || ok && (stamp == nil) != tc.legacy || !ok && w.Code != 400 {
			t.Fatalf("%q: %v %v %d", tc.query, stamp, ok, w.Code)
		}
	}
	for _, write := range []func(http.ResponseWriter, error){writeSessionWorldStoreError, serverError} {
		w := httptest.NewRecorder()
		write(w, store.ErrEditConflict)
		if w.Code != 409 {
			t.Fatalf("%d: %s", w.Code, w.Body.String())
		}
	}
}
