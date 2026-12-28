package web

import (
	"context"
	"dndshare/internal/store"
	"encoding/json"
	"net/http/httptest"
	"testing"
)

func testEncounterRevival(t *testing.T, st *store.Store, request func(int64, string, string, string) *httptest.ResponseRecorder, exec func(string)) {
	t.Helper()
	const hero = "61000000-0000-4000-8000-000000000033"
	const path = "/api/sessions/61000000-0000-4000-8000-000000000034/encounter/revive"
	exec(`INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code) VALUES(34,'61000000-0000-4000-8000-000000000034',2,'Revive',1,1,'REV-TEST');
 INSERT INTO dndshare."char"(id,uuid,user_id,template_id,source_version_id,data) VALUES(33,'61000000-0000-4000-8000-000000000033',1,1,1,'{"values":{"name":"Revive","hp":{"current":0,"max":20,"temp":4,"ds_failure":3,"ds_success":1}}}');
 INSERT INTO dndshare.session_participant(id,session_id,char_id,user_id,sort_order) VALUES(33,34,33,1,1);
 INSERT INTO dndshare.session_encounter(session_id,status,round,data) VALUES(34,'active',3,'{"active":true,"round":3,"turnIndex":0,"combatants":[{"uid":"hero","charId":33,"type":"player","position":"dead","defeatedOnScene":true,"initiative":15,"note":"keep"},{"uid":"wolf","type":"npc","position":"combat","initiative":9,"hpCurrent":5}]}');`)
	packet := store.EncounterRevival{ClientActionID: "61000000-0000-4000-8000-000000000035", CharUUID: hero, UID: "hero", BaseVersion: 1, CharacterVersion: 1, HP: 7, TurnIndex: 1}
	send := func(user int64, code int) string {
		t.Helper()
		data, _ := json.Marshal(packet)
		w := request(user, "POST", path, string(data))
		if w.Code != code {
			t.Fatalf("revival expected %d, got %d: %s", code, w.Code, w.Body.String())
		}
		return w.Body.String()
	}
	send(1, 403)
	packet.HP = 21
	send(2, 400)
	packet.HP = 7
	packet.CharacterVersion++
	send(2, 409)
	packet.CharacterVersion--
	packet.BaseVersion++
	send(2, 409)
	packet.BaseVersion--
	packet.UID = "wolf"
	send(2, 409)
	packet.UID = "hero"
	// Force a failure after writing both documents. Neither change may escape.
	exec(`ALTER TABLE dndshare.session_event ADD CONSTRAINT reject_revive CHECK (session_id<>34)`)
	send(2, 500)
	exec(`ALTER TABLE dndshare.session_event DROP CONSTRAINT reject_revive`)
	first := send(2, 200)
	if second := send(2, 200); first != second {
		t.Fatal(first, second)
	}
	packet.HP = 8
	send(2, 409)
	scene, version, err := st.EncounterDocument(context.Background(), 34)
	var doc struct {
		TurnIndex, Round int
		Combatants       []struct {
			Position, Note  string
			Initiative      int
			DefeatedOnScene bool
		}
	}
	if err != nil || version != 2 || json.Unmarshal(scene, &doc) != nil || doc.Round != 3 || doc.TurnIndex != 1 || len(doc.Combatants) != 2 || doc.Combatants[0].Position != "combat" || doc.Combatants[0].Initiative != 15 || doc.Combatants[0].Note != "keep" || doc.Combatants[0].DefeatedOnScene {
		t.Fatal(err, version, string(scene))
	}
	exec(`DO $$ BEGIN
 IF NOT EXISTS(SELECT 1 FROM dndshare."char" WHERE id=33 AND version=2 AND data#>'{values,hp}'='{"current":7,"max":20,"temp":4,"ds_failure":0,"ds_success":0}'::jsonb)
 OR (SELECT count(*) FROM dndshare.session_event WHERE session_id=34)<>1
 OR (SELECT count(*) FROM dndshare.character_change WHERE char_id=33 AND author_user_id=2)<>1
 THEN RAISE EXCEPTION 'invalid revival history'; END IF; END $$;
 INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES (34,'CYBERPUNK_RED');
 UPDATE dndshare."char" SET template_id=34,data='{"system":"cyberpunk-red","schemaVersion":1,"values":{"skills":[],"roles":[{"uid":"solo","key":"solo","rank":4}],"stats":{"INT":6,"REF":8,"DEX":6,"TECH":6,"COOL":6,"WILL":6,"LUCK":5,"MOVE":6,"BODY":6,"EMP":6},"health":{"current":0,"dead":true,"deathSavePenalty":3,"injuries":[{"uid":"scar","key":"criticalinjury-broken-arm"}]},"humanity":{"current":60},"luck":{"current":5}}}' WHERE id=33;
 UPDATE dndshare.session_encounter SET data='{"combatants":[{"uid":"hero","charId":33,"type":"player","position":"dead","initiative":14}]}' WHERE session_id=34;`)
	packet.ClientActionID = "61000000-0000-4000-8000-000000000036"
	packet.HP, packet.TurnIndex, packet.BaseVersion, packet.CharacterVersion = 41, 0, 3, 2
	send(2, 400)
	packet.HP = 7
	send(2, 200)
	exec(`DO $$ BEGIN
 IF NOT EXISTS(SELECT 1 FROM dndshare."char" WHERE id=33 AND version=3 AND data#>'{values,health}'='{"current":7,"dead":false,"deathSavePenalty":0,"injuries":[{"uid":"scar","key":"criticalinjury-broken-arm"}]}'::jsonb)
 OR NOT EXISTS(SELECT 1 FROM dndshare.session_encounter WHERE session_id=34 AND revision=4 AND data#>>'{combatants,0,position}'='reserve' AND data#>>'{combatants,0,initiative}'='14')
 THEN RAISE EXCEPTION 'invalid RED revival'; END IF; END $$;
 UPDATE dndshare.session_encounter SET data=jsonb_set(data,'{combatants,0,position}','"dead"') WHERE session_id=34;`)
	packet.ClientActionID = "61000000-0000-4000-8000-000000000037"
	packet.BaseVersion, packet.CharacterVersion = 5, 3
	send(2, 409)
	packet.HP = 0
	send(2, 200)
	exec(`DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM dndshare."char" WHERE id=33 AND version=3 AND data#>>'{values,health,current}'='7') THEN RAISE EXCEPTION 'unexpected edit'; END IF; END $$;
 DELETE FROM dndshare.session_participant WHERE char_id=33;`)
	send(2, 404)
}
