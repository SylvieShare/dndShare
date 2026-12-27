package web

import (
	"bytes"
	"context"
	"dndshare/internal/store"
	"encoding/json"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
)

// Use the same ID for the die receipt and its timeline entry, as the shared client does.
func testEncounterChallenge(t *testing.T, st *store.Store, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	root := "/api/sessions/" + documentTestSession
	ctx := context.Background()
	before, base, err := st.EncounterDocument(ctx, 10)
	if err != nil {
		t.Fatal(err)
	}
	const token = "70000000-0000-4000-8000-000000000001"
	roll := `{"requestId":"` + token + `","npcUid":"wolf","kind":"saving_throw","mode":"normal"}`
	first := request(2, "POST", root+"/d20", roll)
	again := request(2, "POST", root+"/d20", roll)
	var result store.SessionD20Result
	if first.Code != 200 || again.Code != 200 || !bytes.Equal(first.Body.Bytes(), again.Body.Bytes()) || json.Unmarshal(first.Body.Bytes(), &result) != nil || len(result.Rolls) != 1 {
		t.Fatal("D20 receipt", first.Code, first.Body.String(), again.Body.String())
	}
	value := strconv.Itoa(result.Rolls[0])
	extra := `{"requestId":"70000000-0000-4000-8000-000000000002","npcUid":"wolf","kind":"saving_throw","mode":"advantage","previous":` + value + `}`
	w := request(2, "POST", root+"/d20", extra)
	if w.Code != 200 || json.Unmarshal(w.Body.Bytes(), &result) != nil || len(result.Rolls) != 1 {
		t.Fatal("extra die", w.Code, w.Body.String())
	}
	event := `{"clientActionId":"` + token + `","type":"dice_roll","actorName":"Wolf","action":"Ловкость, спасбросок","visibility":"public","data":{"kind":"saving_throw","npcActor":{"uid":"wolf","name":"Wolf"},"result":{"total":` + value + `}}}`
	var last int64
	for range 2 {
		w = request(2, "POST", root+"/events", event)
		var response struct {
			Event struct {
				ID             int64  `json:"id"`
				ClientActionID string `json:"clientActionId"`
			} `json:"event"`
		}
		if w.Code != 201 || json.Unmarshal(w.Body.Bytes(), &response) != nil || response.Event.ID < 1 || response.Event.ClientActionID != token || (last != 0 && response.Event.ID != last) {
			t.Fatal("challenge timeline", w.Code, w.Body.String())
		}
		last = response.Event.ID
	}
	path := root + "/encounter"
	set := `{"baseVersion":` + strconv.FormatInt(base, 10) + `,"mutationId":"70000000-0000-4000-8000-000000000003","patches":[{"op":"set","path":["challenge"],"value":{"ability":"DEX","savingThrow":true,"results":{"wolf":{"roll":` + value + `,"bonus":0,"total":` + value + `}}}}]}`
	if w = request(2, "PATCH", path, set); w.Code != 200 {
		t.Fatal("challenge patch", w.Code, w.Body.String())
	}
	saved, version, err := st.EncounterDocument(ctx, 10)
	if err != nil || !strings.Contains(string(saved), `"challenge"`) || version != base+1 {
		t.Fatal("challenge read", version, err)
	}
	clear := `{"baseVersion":` + strconv.FormatInt(version, 10) + `,"mutationId":"70000000-0000-4000-8000-000000000004","patches":[{"op":"remove","path":["challenge"]}]}`
	if w = request(2, "PATCH", path, clear); w.Code != 200 {
		t.Fatal("clear", w.Code, w.Body.String())
	}
	clean, _, err := st.EncounterDocument(ctx, 10)
	if err != nil || !bytes.Equal(clean, before) {
		t.Fatal("clear changed roster", string(clean), err)
	}
}
