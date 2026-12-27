package web

import (
	"context"
	"dndshare/internal/store"
	"encoding/json"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
)

func testPublicTurnOrder(t *testing.T, st *store.Store, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	const path = "/api/sessions/" + documentTestSession + "/encounter"
	const public = "/api/public/sessions/ORD-123/encounter"
	ctx := context.Background()
	_, version, err := st.EncounterDocument(ctx, 10)
	if err != nil {
		t.Fatal(err)
	}
	// A defeated actor retained on stage and private reserves must not enter the public rotation.
	packet := `{"baseVersion":` + strconv.FormatInt(version, 10) + `,"mutationId":"87000000-0000-4000-8000-000000000001","patches":[
        {"op":"set","path":["round"],"value":3},{"op":"set","path":["turnIndex"],"value":1},
        {"op":"set","path":["combatants"],"value":[
            {"type":"npc","uid":"chief","position":"combat","hpCurrent":10,"initiative":19,"override":{"name":"Грифон","hp":18}},
            {"type":"npc","uid":"a","position":"combat","hpCurrent":10,"initiative":12,"tieBreak":0,"note":"secret-note","override":{"name":"Волк","hp":18}},
            {"type":"npc","uid":"b","position":"combat","hpCurrent":8,"initiative":12,"tieBreak":1,"override":{"name":"Лиса","hp":18}},
            {"type":"npc","uid":"reserve","position":"reserve","initiative":18,"override":{"name":"secret-member","hp":10}},
            {"type":"npc","uid":"retired","position":"dead","defeatedOnScene":true,"initiative":16,"hpCurrent":0}]}]}`
	check := func(command string, second string) {
		t.Helper()
		w := request(2, "PATCH", path, command)
		if w.Code != 200 {
			t.Fatal("master write", w.Code, w.Body.String())
		}
		result := request(0, "GET", public, "")
		var state publicEncounterResponse
		if result.Code != 200 || json.Unmarshal(result.Body.Bytes(), &state) != nil || state.CurrentUID == nil ||
			*state.CurrentUID != "a" || len(state.Combatants) != 3 || state.Combatants[1].UID != second || state.Round != 3 {
			t.Fatal("wrong public turn", result.Code, result.Body.String())
		}
		for _, field := range []string{"secret-note", "secret-member", "initiative", "tieBreak", "impactHistory", "reserveTabId"} {
			if strings.Contains(result.Body.String(), field) {
				t.Fatal("private field", field)
			}
		}
	}
	check(packet, "a")
	swapped := strings.NewReplacer("000000000001", "000000000002", `"baseVersion":`+strconv.FormatInt(version, 10), `"baseVersion":`+strconv.FormatInt(version+1, 10),
		`"turnIndex"],"value":1`, `"turnIndex"],"value":2`, `"tieBreak":0`, `"tieBreak":1`, `"tieBreak":1`, `"tieBreak":0`).Replace(packet)
	check(swapped, "b")
}
