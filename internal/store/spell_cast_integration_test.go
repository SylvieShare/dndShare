package store

import (
	"context"
	"encoding/json"
	"fmt"
	"github.com/jackc/pgx/v5/pgxpool"
	"testing"
)

func testSpellCast(t *testing.T, s *Store, pool *pgxpool.Pool, npc ApplicationTarget) {
	ctx := context.Background()
	exec := func(sql string) {
		t.Helper()
		if _, err := pool.Exec(ctx, sql); err != nil {
			t.Fatal(err)
		}
	}
	version := func() int64 {
		var v int64
		_ = pool.QueryRow(ctx, `SELECT version FROM dndshare."char" WHERE id=10`).Scan(&v)
		return v
	}
	var sessionUUID, recipientUUID string
	_ = pool.QueryRow(ctx, `SELECT uuid::text FROM dndshare."session" WHERE id=1`).Scan(&sessionUUID)
	_ = pool.QueryRow(ctx, `SELECT uuid::text FROM dndshare."char" WHERE id=11`).Scan(&recipientUUID)
	seq := 200
	id := func() string { seq++; return fmt.Sprintf("20000000-0000-4000-8000-%012d", seq) }
	exec(`UPDATE dndshare.item SET data=data||'{"lvl":1,"application_targets":{"count":3,"per_slot":1}}'::jsonb WHERE id=802;
 UPDATE dndshare.item SET data=data-'on_end_effect' WHERE id=801;
 UPDATE dndshare."char" SET data=jsonb_set(data,'{values,spells}','{"tabs":[{"casting_ability":4,"spells":[{"key":"spell","id":802}]}],"slot_pools":{"long_rest":[{"level":1,"total":1,"used":0},{"level":3,"total":2,"used":0}]}}') WHERE id=10;`)
	req := SpellCastRequest{SpellID: 802, EntryKey: "spell", OptionKey: "test", Version: version(), ClientActionID: id(), SessionUUID: sessionUUID, CastLevel: 1, Pool: "long_rest", SpendSlot: true, Targets: []string{"self", recipientUUID}, DMCount: 1}
	exec(`UPDATE dndshare.item SET data=jsonb_set(data,'{application_targets,self_only}','true') WHERE id=802`)
	if _, err := s.CastSpell(ctx, 1, 10, req); err == nil {
		t.Fatal("self-only spell accepted other targets")
	}
	exec(`UPDATE dndshare.item SET data=data #- '{application_targets,self_only}' WHERE id=802`)
	result, err := s.CastSpell(ctx, 1, 10, req)
	if err != nil {
		t.Fatal(err)
	}
	if result.Self == nil || len(result.Transfers) != 2 {
		t.Fatalf("targets: %+v", result)
	}
	var used int
	_ = pool.QueryRow(ctx, `SELECT (data#>>'{values,spells,slot_pools,long_rest,0,used}')::int FROM dndshare."char" WHERE id=10`).Scan(&used)
	if used != 1 {
		t.Fatalf("slot charged %d times", used)
	}
	again, err := s.CastSpell(ctx, 1, 10, req)
	if err != nil || len(again.Transfers) != 2 || again.Transfers[0].ID != result.Transfers[0].ID {
		t.Fatalf("repeat cast: %+v %v", again, err)
	}
	changed := req
	changed.DMCount = 0
	if _, err = s.CastSpell(ctx, 1, 10, changed); err == nil {
		t.Fatal("changed retry accepted")
	}
	for _, offer := range result.Transfers {
		if offer.AddressedToDM {
			if _, err = s.ResolveSessionApplication(ctx, 3, 1, offer.EventID, true, ApplicationTarget{Kind: "character", CharUUID: recipientUUID}); err == nil {
				t.Fatal("DM selected duplicate target")
			}
		}
	}
	for _, offer := range result.Transfers {
		if offer.AddressedToDM {
			_, err = s.ResolveSessionApplication(ctx, 3, 1, offer.EventID, true, npc)
		} else {
			_, err = s.ResolveItemTransfer(ctx, 2, 11, offer.ID, true)
		}
		if err != nil {
			t.Fatal(err)
		}
	}
	concentration, err := s.CharacterConcentration(ctx, 10)
	if err != nil || len(concentration.Effects) != 3 {
		t.Fatalf("shared concentration: %+v %v", concentration, err)
	}
	invalid := req
	invalid.Version = version()
	invalid.ClientActionID = id()
	invalid.CastLevel = 2
	if _, err = s.CastSpell(ctx, 1, 10, invalid); err == nil {
		t.Fatal("missing middle slot accepted")
	}
	invalid.CastLevel = 3
	invalid.Targets = []string{recipientUUID, recipientUUID}
	if _, err = s.CastSpell(ctx, 1, 10, invalid); err == nil {
		t.Fatal("duplicate target accepted")
	}
	invalid.Targets = []string{"self"}
	invalid.DMCount = 9
	if _, err = s.CastSpell(ctx, 1, 10, invalid); err == nil {
		t.Fatal("too many targets accepted")
	}
	invalid.DMCount = 1
	invalid.Targets = []string{"30000000-0000-4000-8000-000000000099"}
	if _, err = s.CastSpell(ctx, 1, 10, invalid); err == nil {
		t.Fatal("missing target accepted")
	}
	_ = pool.QueryRow(ctx, `SELECT (data#>>'{values,spells,slot_pools,long_rest,1,used}')::int FROM dndshare."char" WHERE id=10`).Scan(&used)
	if used != 0 {
		t.Fatal("failed cast spent a slot")
	}
	t.Run("one target declines while another accepts", func(t *testing.T) {
		exec(`UPDATE dndshare."char" SET data=jsonb_set(data,'{values,spells,slot_pools,long_rest,0,total}','2') WHERE id=10`)
		mixed := req
		mixed.Version, mixed.ClientActionID = version(), id()
		cast, err := s.CastSpell(ctx, 1, 10, mixed)
		if err != nil || len(cast.Transfers) != 2 || cast.Self == nil {
			t.Fatalf("group cast: %+v %v", cast, err)
		}
		var player, master ItemTransfer
		for _, row := range cast.Transfers {
			if row.AddressedToDM {
				master = row
			} else {
				player = row
			}
		}
		rejected, err := s.ResolveItemTransfer(ctx, 2, 11, player.ID, false)
		if err != nil || rejected.Status != "rejected" {
			t.Fatalf("decline: %+v %v", rejected, err)
		}
		if _, err := s.ResolveSessionApplication(ctx, 3, 1, master.EventID, true, npc); err != nil {
			t.Fatal(err)
		}
		casterEvents, err := s.SessionMutableEventUpdates(ctx, 1, 1, max(player.EventID, master.EventID))
		if err != nil {
			t.Fatal(err)
		}
		for _, event := range casterEvents {
			if event.ID == player.EventID || event.ID == master.EventID {
				t.Fatal("private recipient decision leaked to caster")
			}
		}
		pending, err := s.PendingItemTransfers(ctx, 10)
		if err != nil {
			t.Fatal(err)
		}
		for _, offer := range pending {
			if offer.ID == player.ID || offer.ID == master.ID {
				t.Fatal("resolved offer remains pending")
			}
		}
		changes, err := s.SessionMutableEventUpdates(ctx, 1, 3, max(player.EventID, master.EventID))
		if err != nil {
			t.Fatal(err)
		}
		expected := map[int64]string{player.EventID: "rejected", master.EventID: "accepted"}
		for _, event := range changes {
			status, ok := expected[event.ID]
			if !ok {
				continue
			}
			var data struct {
				Status  string
				Purpose string
			}
			if err = json.Unmarshal(event.Data, &data); err != nil || data.Purpose != "use" || data.Status != status ||
				event.ActorCharUUID == nil || *event.ActorCharUUID != player.SenderCharUUID {
				t.Fatalf("unmatched cast update: %+v %v", event, err)
			}
			delete(expected, event.ID)
		}
		if len(expected) != 0 {
			t.Fatalf("master cannot see target decisions: %v", expected)
		}
		replay, err := s.CastSpell(ctx, 1, 10, mixed)
		if err != nil || len(replay.Transfers) != 2 || replay.Transfers[0].ID != cast.Transfers[0].ID {
			t.Fatalf("changed result on replay: %+v %v", replay, err)
		}
		graph, err := s.CharacterConcentration(ctx, 10)
		if err != nil || graph == nil || len(graph.Effects) != 2 {
			t.Fatalf("remaining effects: %+v %v", graph, err)
		}
		for _, effect := range graph.Effects {
			if effect.Target.CharID == 11 {
				t.Fatal("declined target received an effect")
			}
		}
		if _, err = s.ChangeConcentration(ctx, 1, 10, version(), 0, id(), graph.ID); err != nil {
			t.Fatal(err)
		}
		if current, err := s.CharacterConcentration(ctx, 10); err != nil || current != nil {
			t.Fatalf("concentration retained: %+v %v", current, err)
		}
		if err = pool.QueryRow(ctx, `SELECT (data#>>'{values,spells,slot_pools,long_rest,0,used}')::int FROM dndshare."char" WHERE id=10`).Scan(&used); err != nil || used != 2 {
			t.Fatalf("wrong slot charge after decline, retry and end: %d %v", used, err)
		}
	})
	exec(`UPDATE dndshare.item SET data='{"lvl":1,"application_targets":{"count":3},"heal":{"dices":[{"count":1,"dice_id":"d4"}],"addon":[{"count":1,"dice_id":"d4"}],"add_mod":true,"scaling":"slot"}}' WHERE id=802;
 UPDATE dndshare."char" SET data=jsonb_set(data,'{values,INT}','{"value":{"base":16,"bonuses":[]}}') WHERE id=10;
 UPDATE dndshare."char" SET data=jsonb_set(data,'{values,hp}','{"current":0,"max":100}') WHERE id IN (10,11);`)
	heal := req
	heal.ClientActionID = id()
	heal.Version = version()
	heal.OptionKey = ""
	heal.CastLevel = 3
	heal.DMCount = 0
	result, err = s.CastSpell(ctx, 1, 10, heal)
	if err != nil {
		t.Fatal(err)
	}
	if result.Self.Healing == nil || len(result.Self.Healing.Dice) != 3 || result.Self.Note != "" {
		t.Fatalf("upcast: %+v", result.Self)
	}
	accepted, err := s.ResolveItemTransfer(ctx, 2, 11, result.Transfers[0].ID, true)
	if err != nil {
		t.Fatal(err)
	}
	var application ApplicationResult
	_ = json.Unmarshal(accepted.ApplicationResult, &application)
	if application.Healing.Total != result.Self.Healing.Total {
		t.Fatal("targets rolled different healing")
	}
	if application.Healing.Total < 6 || application.Healing.Total > 15 {
		t.Fatalf("ability modifier missing: %+v", application.Healing)
	}

	exec(`UPDATE dndshare.item SET data='{"lvl":1,"application_targets":{"count":2},"heal":{"kind":"temporary_hp","dices":[{"count":2,"dice_id":"d4","bonus":4}],"addon":[{"bonus":5}],"scaling":"slot"}}' WHERE id=802;
 UPDATE dndshare."char" SET data=jsonb_set(data,'{values,hp}','{"current":0,"max":100,"temp":50,"ds_failure":2}') WHERE id=10;
 UPDATE dndshare."char" SET data=jsonb_set(data,'{values,hp}','{"current":1,"max":100,"temp":0}') WHERE id=11;`)
	temporary := heal
	temporary.ClientActionID, temporary.Version, temporary.SpendSlot = id(), version(), false
	result, err = s.CastSpell(ctx, 1, 10, temporary)
	if err != nil || result.Self.Healing != nil || result.Self.TemporaryHP == nil || result.Self.TemporaryHP.Applied != 0 {
		t.Fatal("temporary HP healed or stacked", result, err)
	}
	var hp json.RawMessage
	_ = pool.QueryRow(ctx, `SELECT data#>'{values,hp}' FROM dndshare."char" WHERE id=10`).Scan(&hp)
	var values map[string]any
	_ = json.Unmarshal(hp, &values)
	if number(values["current"]) != 0 || number(values["temp"]) != 50 || number(values["ds_failure"]) != 2 {
		t.Fatal("temporary HP revived character", values)
	}
	accepted, err = s.ResolveItemTransfer(ctx, 2, 11, result.Transfers[0].ID, true)
	if err != nil {
		t.Fatal(err)
	}
	application = ApplicationResult{}
	_ = json.Unmarshal(accepted.ApplicationResult, &application)
	if application.Healing != nil || application.TemporaryHP == nil || application.TemporaryHP.Total != result.Self.TemporaryHP.Total || application.TemporaryHP.Total < 16 || application.TemporaryHP.Total > 22 {
		t.Fatal("shared temporary HP roll/upcast", application)
	}
	t.Run("manual cast is atomic and retry does not spend twice", func(t *testing.T) {
		exec(`UPDATE dndshare.item SET data='{"lvl":1,"concentration":true}' WHERE id=802;
        UPDATE dndshare."char" SET data=jsonb_set(data,'{values,spells,slot_pools,long_rest}','[{"level":1,"total":2,"used":0}]') WHERE id=10;`)
		manual := SpellCastRequest{Manual: true, SpellID: 802, EntryKey: "spell", Version: version(), ClientActionID: id(), SessionUUID: sessionUUID, CastLevel: 1, Pool: "long_rest", SpendSlot: true}
		for retry := 0; retry < 2; retry++ {
			result, err := s.CastSpell(ctx, 1, 10, manual)
			if err != nil || result.Self != nil || len(result.Transfers) != 0 {
				t.Fatalf("manual cast %d: %+v %v", retry, result, err)
			}
		}
		var used, events int
		if err := pool.QueryRow(ctx, `SELECT (data#>>'{values,spells,slot_pools,long_rest,0,used}')::int FROM dndshare."char" WHERE id=10`).Scan(&used); err != nil {
			t.Fatal(err)
		}
		if err := pool.QueryRow(ctx, `SELECT count(*) FROM dndshare.session_event WHERE client_action_id=$1::uuid`, manual.ClientActionID).Scan(&events); err != nil {
			t.Fatal(err)
		}
		if used != 1 || events != 1 {
			t.Fatalf("manual cast spent/logged more than once: used=%d events=%d", used, events)
		}
		invalid := manual
		invalid.ClientActionID = id()
		invalid.Version = version()
		invalid.Targets = []string{"self"}
		if _, err := s.CastSpell(ctx, 1, 10, invalid); err == nil {
			t.Fatal("manual cast accepted automatic targets")
		}
	})

	t.Run("save DC uses the locked caster and the catalogue once", func(t *testing.T) {
		exec(`INSERT INTO dndshare.item(id,type_id,name,data) VALUES(9017,15,'Разум','{"derived_effects":[{"kind":"ability_minimum","ability_ids":[4],"value_parameter":"mind"}]}');
        UPDATE dndshare.item SET data='{"lvl":1,"damage":{"save_ability":"dex"}}' WHERE id=802;
        UPDATE dndshare."char" SET data=jsonb_set(data,'{values}',(data->'values')||'{
            "lvl":{"level":5},"INT":{"value":{"base":12}},"prof_bonus":{"auto":true},
            "states":[{"uid":"focus","effect_id":9017,"params":{"mind":19}}]
        }'::jsonb) WHERE id=10;`)
		cast := SpellCastRequest{Manual: true, SpellID: 802, EntryKey: "spell", Version: version(), ClientActionID: id(), SessionUUID: sessionUUID, CastLevel: 1}
		verify := func(req SpellCastRequest, want int) {
			t.Helper()
			if _, err := s.CastSpell(ctx, 1, 10, req); err != nil {
				t.Fatal(err)
			}
			var dc int
			if err := pool.QueryRow(ctx, `SELECT (data#>>'{savingThrow,dc}')::int FROM dndshare.session_event WHERE client_action_id=$1::uuid`, req.ClientActionID).Scan(&dc); err != nil || dc != want {
				t.Fatalf("save DC %d, want %d, err=%v", dc, want, err)
			}
		}
		verify(cast, 15)
		exec(`UPDATE dndshare."char" SET data=jsonb_set(data,'{values,states}','[]'),version=version+1 WHERE id=10`)
		verify(cast, 15)
		cast.ClientActionID = id()
		cast.Version = version()
		verify(cast, 12)
		exec(`UPDATE dndshare.item SET data=jsonb_set(data,'{damage,save_dc}','16') WHERE id=802`)
		cast.ClientActionID = id()
		cast.Version = version()
		verify(cast, 16)
	})
}
