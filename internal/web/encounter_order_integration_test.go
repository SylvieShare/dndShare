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
	manual := strings.NewReplacer("000000000002", "000000000003",
		`"baseVersion":`+strconv.FormatInt(version+1, 10), `"baseVersion":`+strconv.FormatInt(version+2, 10),
		`"turnIndex"],"value":2`, `"turnIndex"],"value":1`,
		`"hpCurrent":8,"initiative":12`, `"hpCurrent":8,"initiative":-4`).Replace(swapped)
	check(manual, "a")
}

func testPublicDndTurns(t *testing.T, request func(int64, string, string, string) *httptest.ResponseRecorder, exec func(string)) {
	t.Helper()
	const board = "/api/sessions/61000000-0000-4000-8000-000000000036/encounter"
	const sheet = "/api/char/61000000-0000-4000-8000-000000000037/data"
	exec(`INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code,display_code) VALUES(36,'61000000-0000-4000-8000-000000000036',2,'Conditions',1,1,'STATE-TEST','DND-321');
 INSERT INTO dndshare."char"(id,uuid,user_id,template_id,source_version_id,data) VALUES(37,'61000000-0000-4000-8000-000000000037',1,1,1,'{"values":{"name":"Mira","hp":{"current":7,"max":20},"states":[{"uid":"first","effect_id":4,"concentration":true,"duration":{"value":7},"source":{"label":"secret"}},{"uid":"second","effect_id":4,"duration":{"value":3}}]}}');
 INSERT INTO dndshare.session_participant(id,session_id,char_id,user_id,sort_order) VALUES(37,36,37,1,1);
 INSERT INTO dndshare.session_encounter(session_id,status,round,data) VALUES(36,'active',2,'{"active":true,"round":2,"turnIndex":0,"combatants":[{"uid":"hero","charId":37,"type":"player","position":"combat","initiative":14},{"uid":"wolf","type":"npc","position":"combat","initiative":10,"hpCurrent":8,"states":[4],"effectInstances":[{"uid":"npc","effect_id":4}]}]}');`)
	assertScreen := func(actor string, round, count int) {
		t.Helper()
		res := request(0, "GET", "/api/public/sessions/DND-321/encounter", "")
		var state publicEncounterResponse
		if res.Code != 200 || json.Unmarshal(res.Body.Bytes(), &state) != nil || len(state.Combatants) != 2 || state.CurrentUID == nil || *state.CurrentUID != actor || state.Round != round || len(state.Combatants[0].States) != count || len(state.Combatants[1].States) != 1 || state.Combatants[1].States[0].Name != "Холод" {
			t.Fatal(res.Code, res.Body.String())
		}
		for _, hidden := range []string{"concentration", "duration", "source", "secret", "effect_id", "initiative"} {
			if strings.Contains(res.Body.String(), hidden) {
				t.Fatal(hidden, res.Body.String())
			}
		}
	}
	patch := func(user int64, path, body string) {
		t.Helper()
		if w := request(user, "PATCH", path, body); w.Code != 200 {
			t.Fatal(w.Code, w.Body.String())
		}
	}
	assertScreen("hero", 2, 1)
	patch(2, board, `{"baseVersion":1,"mutationId":"61000000-0000-4000-8000-000000000038","patches":[{"op":"set","path":["turnIndex"],"value":1}]}`)
	assertScreen("wolf", 2, 1)
	exec(`DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM dndshare."char" WHERE id=37 AND version=1 AND data#>>'{values,states,0,concentration}'='true' AND data#>>'{values,states,0,duration,value}'='7') THEN RAISE EXCEPTION 'turn changed player sheet'; END IF; END $$;`)
	patch(1, sheet, `{"baseVersion":1,"mutationId":"61000000-0000-4000-8000-000000000039","patches":[{"op":"remove","path":["values","states",{"idField":"uid","id":"second"}]}]}`)
	assertScreen("wolf", 2, 1)
	patch(2, board, `{"baseVersion":2,"mutationId":"61000000-0000-4000-8000-000000000040","patches":[{"op":"set","path":["turnIndex"],"value":0},{"op":"set","path":["round"],"value":3}]}`)
	assertScreen("hero", 3, 1)
	patch(1, sheet, `{"baseVersion":2,"mutationId":"61000000-0000-4000-8000-000000000041","patches":[{"op":"remove","path":["values","states",{"idField":"uid","id":"first"}]}]}`)
	assertScreen("hero", 3, 0)
}
