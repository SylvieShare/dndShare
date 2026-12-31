package store

import (
	"context"
	"encoding/json"
	"github.com/jackc/pgx/v5/pgxpool"
	"testing"
)

func testSessionSequences(t *testing.T, s *Store, pool *pgxpool.Pool) {
	ctx := context.Background()
	_, err := pool.Exec(ctx, `INSERT INTO dndshare."session"(id,owner_user_id) VALUES(994,3);
 INSERT INTO dndshare."char"(id,user_id,data) VALUES(9941,1,'{"values":{"name":"Цель","hp":{"current":40,"max":{"base":40}}}}');
 INSERT INTO dndshare.session_participant VALUES(994,9941,1);`)
	if err != nil {
		t.Fatal(err)
	}
	targets, err := s.sessionChronicleTargets(ctx, 3, 994)
	if err != nil || len(targets) != 1 {
		t.Fatal(targets, err)
	}
	seq := sequenceFixture(t, "damage", "matching_damage")
	data, _ := json.Marshal(map[string]any{"attackRoll": true, "result": object(array(seq["hits"])[0])["attack"], "sequence": seq})
	event, err := s.CreateSessionEvent(ctx, 994, 1, nil, nil, nil, "dice_roll", "Цепочка", data, "public", nil)
	if err != nil {
		t.Fatal(err)
	}
	cmd := SequenceCommand{Action: "target", Target: targets[0], ClientActionID: "99400000-0000-4000-8000-000000000001"}
	if _, err := s.AdvanceSessionSequence(ctx, 2, 994, event.ID, cmd); err == nil {
		t.Fatal("outsider changed cast")
	}
	if _, err := s.AdvanceSessionSequence(ctx, 3, 994, event.ID, cmd); err != nil {
		t.Fatal(err)
	}
	if _, err := s.AdvanceSessionSequence(ctx, 3, 994, event.ID, cmd); err != nil {
		t.Fatal("retry failed", err)
	}
	cmd.ClientActionID = "99400000-0000-4000-8000-000000000002"
	if _, err := s.AdvanceSessionSequence(ctx, 3, 994, event.ID, cmd); err == nil {
		t.Fatal("stale revision accepted")
	}
	// Freeze a known ready result; impact application must read this hit, not the root attack.
	var raw json.RawMessage
	if err := pool.QueryRow(ctx, `SELECT data FROM dndshare.session_event WHERE id=$1`, event.ID).Scan(&raw); err != nil {
		t.Fatal(err)
	}
	var root map[string]any
	_ = json.Unmarshal(raw, &root)
	hit := object(array(object(root["sequence"])["hits"])[0])
	hit["status"], hit["damageRoll"] = "ready", true
	hit["result"] = map[string]any{"total": 7, "byType": []any{map[string]any{"value": 7}}}
	raw, _ = json.Marshal(root)
	if _, err := pool.Exec(ctx, `UPDATE dndshare.session_event SET data=$2::jsonb WHERE id=$1`, event.ID, raw); err != nil {
		t.Fatal(err)
	}
	index := 0
	req := SessionImpactRequest{EventID: event.ID, SequenceIndex: &index, ClientActionID: "99400000-0000-4000-8000-000000000003", Targets: []SessionImpactTarget{{Target: targets[0]}}}
	for range 2 {
		if _, err := s.ApplySessionImpact(ctx, 3, 994, req); err != nil {
			t.Fatal(err)
		}
	}
	var hp int
	if err := pool.QueryRow(ctx, `SELECT (data#>>'{values,hp,current}')::int FROM dndshare."char" WHERE id=9941`).Scan(&hp); err != nil || hp != 33 {
		t.Fatalf("HP=%d err=%v", hp, err)
	}
	if err := pool.QueryRow(ctx, `SELECT data FROM dndshare.session_event WHERE id=$1`, event.ID).Scan(&raw); err != nil {
		t.Fatal(err)
	}
	_ = json.Unmarshal(raw, &root)
	if root["sequence"] == nil || len(array(object(array(object(root["sequence"])["hits"])[0])["impacts"])) != 1 {
		t.Fatal(string(raw))
	}
	// A fresh continuation uses the original caster's scale and commits it with
	// the event. The acting DM's scale and damage rolls must not enter that history.
	seq = sequenceFixture(t, "damage", "matching_damage")
	delete(object(array(seq["hits"])[0]), "attack")
	delete(seq, "table")
	var casterUUID string
	if err = pool.QueryRow(ctx, `SELECT uuid::text FROM dndshare."char" WHERE id=9941`).Scan(&casterUUID); err != nil {
		t.Fatal(err)
	}
	if _, err = pool.Exec(ctx, `UPDATE dndshare."session" SET settings=jsonb_set(settings,'{karmicDice}','{"enabled":true,"separate":true}') WHERE id=994;
 INSERT INTO dndshare.session_karmic_scale VALUES(994,$1,'Заклинатель',6)`, "char:"+casterUUID); err != nil {
		t.Fatal(err)
	}
	data, _ = json.Marshal(map[string]any{"sequence": seq})
	actorID := int64(9941)
	event, err = s.CreateSessionEvent(ctx, 994, 1, &actorID, nil, nil, "dice_roll", "Продолжение", data, "public", nil)
	if err != nil {
		t.Fatal(err)
	}
	cmd = SequenceCommand{Action: "target", Target: targets[0], Mode: "normal", ClientActionID: "99400000-0000-4000-8000-000000000004"}
	expectedBalance := 0.0
	for range 2 {
		advanced, err := s.AdvanceSessionSequence(ctx, 3, 994, event.ID, cmd)
		if err != nil {
			t.Fatal(err)
		}
		var payload map[string]any
		if err = json.Unmarshal(advanced.Data, &payload); err != nil {
			t.Fatal(err)
		}
		attack := object(object(array(object(payload["sequence"])["hits"])[0])["attack"])
		if sequenceNatural(attack) < 1 || sequenceNatural(attack) > 20 || number(object(attack["karmicDice"])["before"]) != 6 {
			t.Fatal("continuation ignored caster scale", attack)
		}
		expectedBalance = karmicNextBalance(6, sequenceNatural(attack), "normal")
	}
	cmd = SequenceCommand{Action: "hit", Revision: 1, ClientActionID: "99400000-0000-4000-8000-000000000005"}
	if _, err = s.AdvanceSessionSequence(ctx, 3, 994, event.ID, cmd); err != nil {
		t.Fatal(err)
	}
	var balance float64
	if err = pool.QueryRow(ctx, `SELECT balance FROM dndshare.session_karmic_scale WHERE session_id=994 AND actor_key=$1`, "char:"+casterUUID).Scan(&balance); err != nil || balance != expectedBalance {
		t.Fatal("retry or damage changed the scale", balance, err)
	}

	// Ordinary rolls, private events and casts of another character stay hidden.
	data = json.RawMessage(`{"attackRoll":true,"sequence":{"table":{},"hits":[{"status":"choice","target":{"name":"Скрытая цель"},"choices":[{"id":2}]}]}}`)
	for _, v := range []struct {
		author     int64
		visibility string
	}{{1, "gm"}, {2, "public"}, {1, "public"}} {
		event, err = s.CreateSessionEvent(ctx, 994, v.author, &actorID, nil, nil, "dice_roll", "Выбор", data, v.visibility, nil)
		if err != nil {
			t.Fatal(err)
		}
	}
	check := func(expected int) {
		t.Helper()
		pages, err := s.GetSessionEvents(ctx, 994, 1, 0, 100)
		if err != nil {
			t.Fatal(err)
		}
		recent, err := s.RecentSessionEvents(ctx, 994, 1)
		if err != nil {
			t.Fatal(err)
		}
		updates, err := s.SessionMutableEventUpdates(ctx, 994, 1, event.ID)
		if err != nil {
			t.Fatal(err)
		}
		for _, list := range [][]SessionEvent{pages, recent, updates} {
			if len(list) != expected || (expected > 0 && list[0].ID != event.ID) {
				t.Fatalf("expected %d author events, got %+v", expected, list)
			}
		}
	}
	check(1)
	if _, err = pool.Exec(ctx, `DELETE FROM dndshare.session_participant WHERE session_id=994 AND char_id=9941`); err != nil {
		t.Fatal(err)
	}
	check(0)
	if _, err = s.AdvanceSessionSequence(ctx, 1, 994, event.ID, SequenceCommand{Action: "type", TypeID: 2, ClientActionID: "99400000-0000-4000-8000-000000000006"}); err != ErrNotFound {
		t.Fatal("former participant could access choice", err)
	}
}
