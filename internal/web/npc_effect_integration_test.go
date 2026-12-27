package web

import (
	"bytes"
	"context"
	"dndshare/internal/store"
	"encoding/json"
	"net/http/httptest"
	"strconv"
	"testing"
)

// The shared client uses one stable ID across the natural die, scene and chronicle.
func testNpcEffectSave(t *testing.T, st *store.Store, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	const root = "/api/sessions/" + documentTestSession
	const id = "73000000-0000-4000-8000-000000000044"
	ctx := context.Background()
	read := func() ([]map[string]any, int64) {
		t.Helper()
		data, v, err := st.EncounterDocument(ctx, 10)
		var scene struct {
			Rows []map[string]any `json:"combatants"`
		}
		if err != nil || json.Unmarshal(data, &scene) != nil || len(scene.Rows) == 0 {
			t.Fatal(err, string(data))
		}
		return scene.Rows, v
	}
	write := func(token string, rows []map[string]any, base int64) {
		t.Helper()
		body, err := json.Marshal(map[string]any{"baseVersion": base, "mutationId": token, "patches": []any{
			map[string]any{"op": "set", "path": []string{"combatants"}, "value": rows},
		}})
		if err != nil {
			t.Fatal(err)
		}
		if w := request(1, "PATCH", root+"/encounter", string(body)); w.Code != 403 {
			t.Fatal("player", w.Code)
		}
		for range 2 {
			if w := request(2, "PATCH", root+"/encounter", string(body)); w.Code != 200 {
				t.Fatal(w.Code, w.Body.String())
			}
		}
	}
	rows, base := read()
	first := map[string]any{"uid": "ice", "effect_id": 4, "params": map[string]any{"damage_phase": "initial_save", "damage_dice": 2}}
	other := map[string]any{"uid": "other", "effect_id": 4}
	for _, row := range rows {
		if row["uid"] == "wolf" {
			row["effectInstances"] = []any{first, other}
		}
	}
	write("73000000-0000-4000-8000-000000000043", rows, base)
	roll := `{"requestId":"` + id + `","npcUid":"wolf","kind":"saving_throw","mode":"normal"}`
	die := request(2, "POST", root+"/d20", roll)
	retry := request(2, "POST", root+"/d20", roll)
	var result store.SessionD20Result
	if die.Code != 200 || retry.Code != 200 || !bytes.Equal(die.Body.Bytes(), retry.Body.Bytes()) || json.Unmarshal(die.Body.Bytes(), &result) != nil || len(result.Rolls) != 1 {
		t.Fatal("roll", die.Body.String())
	}
	rows, version := read()
	if version != base+1 {
		t.Fatal(version)
	}
	for _, row := range rows {
		if row["uid"] == "wolf" {
			row["effectInstances"] = []any{other}
		}
	}
	write(id, rows, version)
	event := `{"clientActionId":"` + id + `","type":"dice_roll","actorName":"Wolf","action":"Холод","visibility":"public","data":{"kind":"saving_throw","npcActor":{"uid":"wolf","name":"Wolf"},"source":{"itemId":4,"instanceUid":"ice"},"result":{"total":` + strconv.Itoa(result.Rolls[0]) + `}}}`
	var saved int64
	for range 2 {
		w := request(2, "POST", root+"/events", event)
		var reply struct{ Event struct{ ID int64 } }
		if w.Code != 201 || json.Unmarshal(w.Body.Bytes(), &reply) != nil || reply.Event.ID < 1 || saved != 0 && saved != reply.Event.ID {
			t.Fatal("event", w.Code, w.Body.String())
		}
		saved = reply.Event.ID
	}
	rows, version = read()
	if version != base+2 {
		t.Fatal(version)
	}
	for _, row := range rows {
		if row["uid"] == "wolf" {
			got, _ := json.Marshal(row["effectInstances"])
			want, _ := json.Marshal([]any{other})
			if !bytes.Equal(got, want) {
				t.Fatal(string(got))
			}
			return
		}
	}
	t.Fatal("missing wolf")
}
