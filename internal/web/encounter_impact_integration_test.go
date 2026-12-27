package web

import (
	"context"
	"dndshare/internal/store"
	"encoding/json"
	"net/http/httptest"
	"testing"
)

func testEncounterImpactHTTP(t *testing.T, st *store.Store, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	root := "/api/sessions/" + documentTestSession
	w := request(2, "GET", root+"/save-targets", "")
	var targets struct {
		Targets []store.ApplicationTarget `json:"targets"`
	}
	if w.Code != 200 || json.Unmarshal(w.Body.Bytes(), &targets) != nil {
		t.Fatal("targets", w.Code, w.Body.String())
	}
	var selected []store.SessionImpactTarget
	for _, target := range targets.Targets {
		if target.NPCUID == "wolf" || target.CharUUID == documentTestCharacter {
			selected = append(selected, store.SessionImpactTarget{Target: store.ApplicationTarget{
				Kind: target.Kind, CharUUID: target.CharUUID, NPCUID: target.NPCUID, EncounterID: target.EncounterID,
			}})
		}
	}
	if len(selected) != 2 {
		t.Fatal("missing targets", w.Body.String())
	}
	const id = "73000000-0000-4000-8000-000000000033"
	raw, err := json.Marshal(map[string]any{"clientActionId": id, "amount": 2, "targets": selected})
	if err != nil {
		t.Fatal(err)
	}
	if denied := request(1, "POST", root+"/impacts", string(raw)); denied.Code != 403 {
		t.Fatal("player damage", denied.Code)
	}
	var first int64
	for range 2 {
		w = request(2, "POST", root+"/impacts", string(raw))
		var reply struct {
			Event struct {
				ID       int64  `json:"id"`
				Type     string `json:"type"`
				ActionID string `json:"clientActionId"`
				Data     struct {
					Impacts []store.ImpactResult `json:"impacts"`
				} `json:"data"`
			} `json:"event"`
		}
		if w.Code != 200 || json.Unmarshal(w.Body.Bytes(), &reply) != nil || reply.Event.Type != "damage_applied" || reply.Event.ActionID != id ||
			len(reply.Event.Data.Impacts) != 2 || reply.Event.ID < 1 || (first != 0 && first != reply.Event.ID) {
			t.Fatal("impact receipt", w.Code, w.Body.String())
		}
		first = reply.Event.ID
		for _, r := range reply.Event.Data.Impacts {
			if r.Key == "" || r.Target.Kind == "" || r.Before.Current-r.After.Current != 2 {
				t.Fatal("invalid impact", r)
			}
		}
	}
	doc, _, err := st.EncounterDocument(context.Background(), 10)
	var scene struct {
		Combatants []struct {
			UID     string               `json:"uid"`
			HP      int                  `json:"hpCurrent"`
			History []store.ImpactResult `json:"impactHistory"`
		} `json:"combatants"`
	}
	if err != nil || json.Unmarshal(doc, &scene) != nil {
		t.Fatal(err)
	}
	for _, row := range scene.Combatants {
		if row.UID != "wolf" {
			continue
		}
		count := 0
		for _, entry := range row.History {
			if entry.EventID == first {
				count++
			}
		}
		if row.HP != 3 || count != 1 {
			t.Fatal("repeated damage", row.HP, count)
		}
		return
	}
	t.Fatal("missing wolf")
}
