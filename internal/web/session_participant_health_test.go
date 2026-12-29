package web

import (
	"encoding/json"
	"net/http"
	"testing"

	"dndshare/internal/store"
)

func TestPublicPlayerHealthFromStructuredMaximum(t *testing.T) {
	for _, test := range []struct {
		name, hp, kind   string
		current, maximum float64
	}{
		{"legacy numeric", `{"current":7,"max":20}`, "wounded", 7, 20},
		{"bonuses", `{"current":12,"max":{"base":20,"bonuses":[{"value":8},{"value":-4}]}}`, "wounded", 12, 24},
		{"down", `{"current":0,"max":{"base":20}}`, "down", 0, 20},
		{"numeric strings", `{"current":"12","max":{"base":"20","bonuses":[{"value":"4"}]}}`, "wounded", 12, 24},
		{"integer bonuses", `{"current":12,"max":{"base":20.9,"bonuses":[{"value":4.8}]}}`, "wounded", 12, 24},
		{"clamped maximum", `{"current":12,"max":{"base":20,"bonuses":[{"value":-40}]}}`, "unknown", 12, 0},
		{"missing", `{}`, "unknown", 0, 0},
	} {
		t.Run(test.name, func(t *testing.T) {
			var hp map[string]any
			if err := json.Unmarshal([]byte(test.hp), &hp); err != nil {
				t.Fatal(err)
			}
			participant := store.SessionParticipantData{TemplateName: "DND5", Data: map[string]any{
				"values": map[string]any{"hp": hp},
			}}
			for _, numbers := range []bool{false, true} {
				combatant := buildPublicCombatant(rawPublicCombatant{UID: "player", Type: "player"}, participant, nil, nil, 1, numbers)
				health := combatant.Health
				if health.Kind != test.kind {
					t.Fatalf("health = %#v, want %s", health, test.kind)
				}
				if numbers && test.maximum > 0 {
					if health.Current == nil || health.Maximum == nil || *health.Current != test.current || *health.Maximum != test.maximum {
						t.Fatalf("numeric health = %#v", health)
					}
				} else if health.Current != nil || health.Maximum != nil {
					t.Fatal("unexpected public HP numbers")
				}
			}
		})
	}
}

func TestSessionMaximumProjectionPostgres(t *testing.T) {
	f := newAuthHTTPFixture(t)
	clients := map[string]*http.Client{}
	for _, name := range []string{"master", "hero", "peer"} {
		clients[name] = authClient(t)
		f.request(clients[name], "POST", "/api/user/registration", `{"login":"`+name+`","password":"test-hero-pass"}`, 200)
	}
	ctx := t.Context()
	_, err := f.pool.Exec(ctx, `
INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES(1,'DND5');
INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(3,'Ability',1,'[]');
INSERT INTO dndshare.item(id,type_id,name,data) VALUES(81,3,'Private title','{"hp_bonuses":[{"per_level":1}]}');
INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(81,1,'native');
INSERT INTO dndshare."char"(id,uuid,user_id,template_id,source_version_id,data) VALUES
(1,'61000000-0000-4000-8000-000000000001',(SELECT id FROM dndshare.users WHERE login='hero'),1,1,
'{"values":{"name":"Hero","lvl":{"level":2},"abilities_race":[{"id":81}],"hp":{"current":10,"max":{"base":10,"bonuses":[{"value":1}]}}}}'),
(2,'61000000-0000-4000-8000-000000000002',(SELECT id FROM dndshare.users WHERE login='peer'),1,1,'{"values":{"name":"Ally"}}');
INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code,settings)
VALUES(10,'61000000-0000-4000-8000-000000000010',(SELECT id FROM dndshare.users WHERE login='master'),'Test',1,1,'HP-TEST','{"players":{"seeHp":false}}');
INSERT INTO dndshare.session_participant(session_id,char_id,user_id,sort_order)
SELECT 10,id,user_id,id FROM dndshare."char";`)
	if err != nil {
		t.Fatal(err)
	}
	read := func(name string) map[string]any {
		t.Helper()
		data, _ := f.request(clients[name], "GET", "/api/sessions/"+documentTestSession, "", 200)
		for _, raw := range data["participants"].([]any) {
			row := raw.(map[string]any)
			if row["charUuid"] == documentTestCharacter {
				return row
			}
		}
		t.Fatal("missing actor")
		return nil
	}
	for _, name := range []string{"hero", "master"} {
		row := read(name)
		if row["hpMaximum"] != float64(13) {
			t.Fatalf("%s missing effective maximum: %v", name, row)
		}
		hp := objectValue(objectValue(objectValue(row, "data"), "values"), "hp")
		if hp["current"] != float64(10) || objectValue(hp, "max")["base"] != float64(10) {
			t.Fatal("read modified original HP")
		}
	}
	hidden := read("peer")
	if _, ok := hidden["hpMaximum"]; ok || objectValue(objectValue(hidden, "data"), "values")["hp"] != nil {
		t.Fatal("HP leaked to peer")
	}
	if _, err = f.pool.Exec(ctx, `UPDATE dndshare.session SET settings='{"players":{"seeHp":true}}' WHERE id=10`); err != nil {
		t.Fatal(err)
	}
	peer := read("peer")
	if peer["hpMaximum"] != float64(13) || objectValue(objectValue(peer, "data"), "values")["abilities_race"] != nil {
		t.Fatalf("bad health projection: %v", peer)
	}
	players, err := f.store.GetSessionParticipants(ctx, 10)
	if err != nil {
		t.Fatal(err)
	}
	for _, player := range players {
		if player.CharID != 1 {
			continue
		}
		public := buildPublicCombatant(rawPublicCombatant{Type: "player", CharID: 1}, player, nil, nil, 1, false)
		if public.Health.Maximum != nil || public.Health.Current != nil {
			t.Fatal("public numbers leaked")
		}
		shown := buildPublicCombatant(rawPublicCombatant{Type: "player", CharID: 1}, player, nil, nil, 1, true)
		if shown.Health.Maximum == nil || *shown.Health.Maximum != 13 {
			t.Fatal("incorrect public maximum")
		}
	}
}
