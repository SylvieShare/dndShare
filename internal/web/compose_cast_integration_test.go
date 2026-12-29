package web

import "testing"

func TestComposeCastPostgres(t *testing.T) {
	sheet := dndReleaseSheet
	document := `{"values":{"name":"Аделина","hp":{"current":21,"max":29},
    "spells":{"tabs":[{"key":"bard","name":"Бард","casting_ability":6,"spells":[{"id":802,"key":"spark"}]}],
    "slot_pools":{"long_rest":[{"level":1,"total":4,"used":1}]}}}}`
	f := runSeededComposeFixture(t, "cast-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(5,'Заклинания',1,'[]'),(15,'Эффекты',1,'[]');
INSERT INTO dndshare.item(id,type_id,name,data) VALUES(801,15,'Покров','{"stacking":"single"}'),
(802,5,'Путеводный огонь','{"lvl":1,"concentration":true,"application_targets":{"count":3},
"status_effects":[{"key":"light","effect":{"id":801,"name":"Покров"},"apply_on":"cast","duration":{"kind":"minutes","value":1},"concentration":true}]}');
INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(801,1,'native'),(802,1,'native');`)
		if err != nil {
			t.Fatal(err)
		}
		if _, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data=$1::jsonb WHERE uuid=$2`, document, documentTestCharacter); err != nil {
			t.Fatal(err)
		}
	}, "peer")
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT
 (c.data#>>'{values,spells,slot_pools,long_rest,0,used}')::int=2
 AND (SELECT count(*)=1 FROM dndshare.spell_cast_receipt WHERE char_id=c.id)
 AND (SELECT count(*)=2 AND count(*) FILTER(WHERE status='accepted')=1 AND count(*) FILTER(WHERE status='rejected')=1
      FROM dndshare.item_transfer WHERE sender_char_id=c.id AND purpose='use')
 AND NOT EXISTS(SELECT 1 FROM dndshare.character_concentration WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected one cast and one slot, two decisions and no active concentration: %v", err)
	}
}
