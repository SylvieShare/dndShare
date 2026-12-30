package store

import (
	"context"
	"encoding/json"
	"testing"
)

func TestRuleSourceLevelAndInstanceOverrides(t *testing.T) {
	var values map[string]any
	if err := json.Unmarshal([]byte(`{"lvl":{"level":6},"classes":[{"id":11,"level":2,"subclass":15},{"id":12,"level":4,"subclass":{"id":16}}]}`), &values); err != nil {
		t.Fatal(err)
	}
	for _, row := range []struct {
		raw   string
		level int
	}{
		{`{"subclass_ids":[15]}`, 2}, {`{"level_source":"class","level_class_id":{"id":16}}`, 4},
		{`{"level_source":"class"}`, 0}, {`{"level_source":"character","class_ids":[11]}`, 6},
	} {
		var data map[string]any
		if err := json.Unmarshal([]byte(row.raw), &data); err != nil {
			t.Fatal(err)
		}
		if got := applicationOwnerLevel(data, values); got != row.level {
			t.Errorf("%s: got %d want %d", row.raw, got, row.level)
		}
	}
}

func TestRuleSourceProjectionPostgres(t *testing.T) {
	f := newTransferFixture(t)
	f.exec(`INSERT INTO dndshare.item(id,name,type_id,data) VALUES
 (98701,'Оберег',19,'{"activation":"carried","attunement":"none","hp_bonuses":[{"base":3},{"base":5,"activation":"equipped"}],
 "defenses":[{"damage_type":1,"kind":"resistance"},{"activation":"equipped","damage_type":2,"kind":"immunity"}],
 "granted_spells":[{"spell":{"id":501}}]}'),
 (98702,'Плащ',19,'{"activation":"equipped","attunement":"required","hp_bonuses":[{"activation":"carried","per_level":1}],
 "defenses":[{"damage_type":3,"activation":"carried","kind":"resistance"}]}'),
 (98703,'Дар',7,'{"choices":[{"key":"gift","grant_spells":true}],"hp_bonuses":[{"base":30}]}')`)
	ctx := context.Background()
	tx, err := f.pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	defer tx.Rollback(ctx)
	var values map[string]any
	if err = json.Unmarshal([]byte(`{"lvl":{"level":4},"hp":{"max":29},"abilities_feats":[{"id":98703,"requirements_met":false,"choices":{"gift":[502]}}],
 "items":{"sections":[{"items":[
 {"uid":"stone","item_id":98701,"magic_item_id":null},
 {"uid":"expired","item_id":98701,"params":{"creation":{"expired":true}}},
 {"uid":"lost","item_id":98701,"params":{"magic":{"lost":true}}},
 {"uid":"empty","item_id":98701,"count":0},
 {"uid":"cloak","item_id":98702,"params":{"magic":{"attuned":true}}},
 {"uid":"unbound","item_id":98702}
 ]}]},
 "spells":{"tabs":[{"id":505,"spells":[{"id":501,"key":"learned"}]}],"grants":[
 {"id":501,"key":"active","source":{"kind":"magic_item","item_id":98701,"entry_key":"stone"}},
 {"id":501,"key":"inactive","source":{"kind":"magic_item","item_id":98701,"entry_key":"expired"}},
 {"id":502,"key":"chosen","source":{"kind":"ability","item_id":98703}}]}}`), &values); err != nil {
		t.Fatal(err)
	}
	check := func(want int, types ...int) {
		t.Helper()
		maximum, err := applicationHPMaximum(ctx, tx, 1, values)
		if err != nil || maximum != want {
			t.Fatalf("maximum %d want %d: %v", maximum, want, err)
		}
		sources, err := applicationRuleSources(ctx, tx, 1, values)
		if err != nil {
			t.Fatal(err)
		}
		defenses, err := impactDefenses(ctx, tx, values, nil, nil, sources)
		if err != nil || len(defenses) != len(types) {
			t.Fatalf("defenses %v: %v", defenses, err)
		}
		for i, v := range defenses {
			if number(object(v)["damage_type"]) != types[i] {
				t.Fatalf("wrong defense %v", v)
			}
		}
	}
	spell := func(id int, key string, want bool) {
		t.Helper()
		ref, _ := spellCastingReference(values, int64(id), key)
		if key != "" && ref == nil {
			t.Fatal("missing test reference", key)
		}
		_, allowed, err := applicationSpellAccess(ctx, tx, 1, values, id, ref)
		if err != nil || allowed != want {
			t.Fatalf("spell %d/%s allowed=%v: %v", id, key, allowed, err)
		}
	}
	check(36, 1, 3)
	if _, err := tx.Exec(ctx, `UPDATE dndshare.item SET user_id=1 WHERE id=98701`); err != nil {
		t.Fatal(err)
	}
	check(36, 1, 3)
	if value, err := applicationHPMaximum(ctx, tx, 2, values); err != nil || value != 33 {
		t.Fatalf("foreign item changed maximum: %d %v", value, err)
	}
	ref, _ := spellCastingReference(values, 501, "active")
	if _, ok, err := applicationSpellAccess(ctx, tx, 2, values, 501, ref); err != nil || ok {
		t.Fatalf("foreign source granted spell: %v %v", ok, err)
	}
	spell(501, "active", true)
	spell(501, "inactive", false)
	spell(501, "learned", true)
	spell(502, "chosen", false)
	spell(505, "", false)
	pack := object(values["items"])
	bag := object(array(pack["sections"])[0])
	rows := array(bag["items"])
	pack["equipped"] = rows[:1]
	bag["items"] = rows[1:]
	check(41, 1, 2, 3)
	object(rows[0])["count"] = 0
	check(33, 3)
	spell(501, "active", false)
	spell(501, "learned", true)
	delete(object(array(values["abilities_feats"])[0]), "requirements_met")
	spell(502, "chosen", true)
}
