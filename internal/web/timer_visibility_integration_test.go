package web

import (
	"encoding/json"
	"fmt"
	"net/http/httptest"
	"testing"
)

func checkTimerVisibility(t *testing.T, request func(int64, string, string, string) *httptest.ResponseRecorder, exec func(string)) {
	const path = "/api/sessions/" + documentTestSession + "/timers"
	call := func(user int64, method, url, body string, status int) []byte {
		t.Helper()
		r := request(user, method, url, body)
		if r.Code != status {
			t.Fatalf("%s %s: got %d expected %d: %s", method, url, r.Code, status, r.Body.String())
		}
		return r.Body.Bytes()
	}
	var state struct {
		Code string `json:"displayCode"`
	}
	if err := json.Unmarshal(call(2, "GET", "/api/sessions/"+documentTestSession+"/presentation", "", 200), &state); err != nil || state.Code == "" {
		t.Fatal(err, state)
	}
	display := "/api/public/sessions/" + state.Code + "/presentation"
	read := func(public bool) []sessionTimerResponse {
		t.Helper()
		user, url := int64(2), path
		if public {
			user, url = 0, display
		}
		var result sessionTimersResponse
		if err := json.Unmarshal(call(user, "GET", url, "", 200), &result); err != nil || result.ServerTime <= 0 {
			t.Fatal(err, result)
		}
		for _, timer := range result.Timers {
			if timer.EndsAt != nil && timer.RemainingMS != max(0, *timer.EndsAt-result.ServerTime) {
				t.Fatal("deadline differs from countdown", timer, result.ServerTime)
			}
		}
		return result.Timers
	}
	write := func(method, url, body string) sessionTimerResponse {
		t.Helper()
		var result sessionTimerMutationResponse
		if err := json.Unmarshal(call(2, method, url, body, 200), &result); err != nil || result.Timer.ID <= 0 {
			t.Fatal(err, result)
		}
		if result.Timer.EndsAt != nil && result.Timer.RemainingMS != max(0, *result.Timer.EndsAt-result.ServerTime) {
			t.Fatal("write clock differs", result)
		}
		return result.Timer
	}
	const broadcast = `{"description":"Watch","broadcast":true,"durationMs":62000}`
	call(0, "GET", path, "", 401)
	call(1, "GET", path, "", 403)
	call(1, "POST", path, broadcast, 403)
	call(2, "POST", path, `{"description":"Short","durationMs":4999}`, 400)
	call(2, "POST", path, `{"description":"Long","durationMs":86400001}`, 400)
	first := write("POST", path, broadcast)
	if first.RemainingMS <= 0 || first.RemainingMS > first.DurationMS {
		t.Fatal("invalid initial countdown", first)
	}
	second := write("POST", path, `{"description":"Secret","durationMs":86400000,"broadcast":false}`)
	if len(read(false)) != 2 || second.Broadcast || second.RemainingMS > second.DurationMS {
		t.Fatal("master timers missing")
	}
	shared := read(true)
	if len(shared) != 1 || shared[0].ID != first.ID || !shared[0].Broadcast || shared[0].Description != "Watch" {
		t.Fatal(shared)
	}
	link := fmt.Sprintf("%s/%d", path, first.ID)
	call(1, "DELETE", link, "", 403)
	call(1, "PATCH", link, `{"action":"pause"}`, 403)
	paused := write("PATCH", link, `{"action":"pause"}`)
	if !paused.Paused || paused.RemainingMS <= 0 || read(true)[0].RemainingMS != paused.RemainingMS {
		t.Fatal(paused)
	}
	added := write("PATCH", link, `{"action":"add","amountMs":300000}`)
	if !added.Paused || added.RemainingMS != paused.RemainingMS+300000 {
		t.Fatal(added)
	}
	trimmed := write("PATCH", link+"/subtract", `{"amountMs":300000}`)
	if !trimmed.Paused || trimmed.RemainingMS != paused.RemainingMS {
		t.Fatal(trimmed)
	}
	running := write("PATCH", link, `{"action":"resume"}`)
	if running.Paused || running.EndsAt == nil {
		t.Fatal(running)
	}
	exec(fmt.Sprintf(`UPDATE dndshare.session_timer SET ends_at=clock_timestamp()-interval '10 minutes' WHERE session_id=10 AND id=%d`, first.ID))
	expired := read(true)
	if len(expired) != 1 || !expired[0].Completed || expired[0].RemainingMS != 0 {
		t.Fatal(expired)
	}
	restarted := write("PATCH", link, `{"action":"add","amountMs":60000}`)
	// EndsAt and ChangedAt are both produced by PostgreSQL. The API clock
	// can differ from the database clock, notably on a sleeping WSL host.
	if restarted.Paused || restarted.Completed || restarted.EndsAt == nil || restarted.RemainingMS <= 0 || restarted.RemainingMS > 60000 {
		t.Fatal(restarted)
	}
	t.Logf("restart deadline minus DB update = %d ms, API remaining = %d ms", *restarted.EndsAt-restarted.ChangedAt, restarted.RemainingMS)
	if span := *restarted.EndsAt - restarted.ChangedAt; span < 59980 || span > 60000 {
		t.Fatal(restarted)
	}
	call(2, "DELETE", link, "", 204)
	if len(read(true)) != 0 || len(read(false)) != 1 {
		t.Fatal("unexpected visibility after removal")
	}
	call(2, "DELETE", fmt.Sprintf("%s/%d", path, second.ID), "", 204)
}
