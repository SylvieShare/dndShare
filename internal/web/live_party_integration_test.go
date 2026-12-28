package web

import (
	"bufio"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

// Two independent HTTP connections share one PostgreSQL-backed room. Only identity is injected.
func testLiveParty(t *testing.T, server *Server) {
	t.Helper()
	const base = "/api/sessions/61000000-0000-4000-8000-000000000012"
	mux := http.NewServeMux()
	server.routesSessions(mux)
	as := func(id int64) *httptest.Server {
		svc := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			mux.ServeHTTP(w, r.WithContext(context.WithValue(r.Context(), userIDKey, id)))
		}))
		t.Cleanup(svc.Close)
		return svc
	}
	gm, player := as(2), as(1)
	ctx, cancel := context.WithTimeout(t.Context(), 12*time.Second)
	t.Cleanup(cancel)
	send := func(svc *httptest.Server, method, suffix, body string, status int) *http.Response {
		t.Helper()
		req, err := http.NewRequestWithContext(ctx, method, svc.URL+base+suffix, strings.NewReader(body))
		if err != nil {
			t.Fatal(err)
		}
		res, err := svc.Client().Do(req)
		if err != nil {
			t.Fatal(err)
		}
		t.Cleanup(func() { res.Body.Close() })
		if res.StatusCode != status {
			t.Fatal(method, suffix, res.StatusCode, status)
		}
		return res
	}
	stream := func(svc *httptest.Server) *bufio.Scanner {
		res := send(svc, "GET", "/live", "", 200)
		return bufio.NewScanner(res.Body)
	}
	frame := func(scanner *bufio.Scanner, sequence int) string {
		t.Helper()
		for scanner.Scan() {
			raw := scanner.Text()
			if !strings.HasPrefix(raw, "data: ") {
				continue
			}
			var data sessionLiveUpdate
			if err := json.Unmarshal([]byte(strings.TrimPrefix(raw, "data: ")), &data); err != nil || data.Roster == nil ||
				data.Roster.Sequence != uint64(sequence) || data.Roster.FromSequence != uint64(sequence-1) {
				t.Fatal(raw, err)
			}
			return raw
		}
		t.Fatal("missing roster", sequence, scanner.Err())
		return ""
	}
	master, member := stream(gm), stream(player)
	if !strings.Contains(frame(master, 1), "secret-peer-notes") {
		t.Fatal("missing master projection")
	}
	first := frame(member, 1)
	if strings.Contains(first, "secret-peer-notes") || !strings.Contains(first, "private-owner-notes") {
		t.Fatal("player projection", first)
	}
	send(player, "PATCH", "/participants-order", `{"ids":[12,11]}`, 403)
	send(player, "PATCH", "/participants/12/color", `{"color":"#abcd00"}`, 403)
	send(player, "DELETE", "/participants/12", "", 403)
	send(gm, "PATCH", "/participants-order", `{"ids":[12,11]}`, 204)
	frame(master, 2)
	if strings.Contains(frame(member, 2), "secret-peer-notes") {
		t.Fatal("private data after reorder")
	}
	send(gm, "PATCH", "/participants/12/color", `{"color":"#AbCd00"}`, 204)
	for _, scanner := range []*bufio.Scanner{master, member} {
		if !strings.Contains(frame(scanner, 3), "#abcd00") {
			t.Fatal("missing participant color")
		}
	}
	send(gm, "DELETE", "/participants/11", "", 204)
	frame(master, 4)
	for member.Scan() {
		if strings.HasPrefix(member.Text(), "data:") {
			t.Fatal("event sent after removal")
		}
	}
	if member.Err() != nil {
		t.Fatal("stream did not end cleanly", member.Err())
	}
	send(player, "GET", "", "", 403)
	send(player, "GET", "/live", "", 403)
	roster, err := io.ReadAll(send(gm, "GET", "", "", 200).Body)
	if err != nil || strings.Contains(string(roster), "private-owner-notes") || !strings.Contains(string(roster), "secret-peer-notes") {
		t.Fatal(err, string(roster))
	}
}
