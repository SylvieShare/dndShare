package web

import "testing"

func TestComposeCastPostgres(t *testing.T) {
	t.Run("sequence", func(t *testing.T) {
		f := runComposeFixture(t, "sequence-postgres.mjs", dndReleaseSheet, "peer")
		var valid bool
		err := f.pool.QueryRow(t.Context(), `SELECT
          (data#>>'{sequence,finished}')::boolean
          AND data#>>'{sequence,revision}'='6'
          AND jsonb_array_length(data#>'{sequence,hits}')=2
          AND jsonb_array_length(data#>'{sequence,hits,0,impacts}')=1
          AND data#>>'{sequence,hits,1,status}'='miss'
          AND (SELECT count(*) FROM dndshare.character_change WHERE char_id=actor_char_id)=1
          FROM dndshare.session_event WHERE event_type='dice_roll' AND actor_char_id=(SELECT id FROM dndshare."char" WHERE uuid=$1)`,
			documentTestCharacter).Scan(&valid)
		if err != nil || !valid {
			t.Fatalf("expected a closed two-projectile sequence with one damage application: %v", err)
		}
	})
	t.Run("application", testComposeSpellApplication)
	t.Run("sheet", testComposeSequenceSheet)
	t.Run("long", testComposeEarlierChoice)
}

func testComposeSpellApplication(t *testing.T) {
	sheet := dndReleaseSheet
	document := `{"values":{"name":"Аделина","hp":{"current":21,"max":29},
    "spells":{"tabs":[{"key":"bard","name":"Бард","casting_ability":6,"spells":[{"id":802,"key":"spark"}]}],
    "slot_pools":{"long_rest":[{"level":1,"total":4,"used":1}]}}}}`
	f := runSeededComposeFixture(t, "cast-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(5,'Заклинания',1,'[]'),(15,'Эффекты',1,'[{"key":"stacking","name":"Наложение","type":"select","options":[{"value":"multiple","label":"Несколько экземпляров"}]}]');
INSERT INTO dndshare.item(id,type_id,name,data) VALUES(801,15,'Покров','{"stacking":"multiple"}'),
(802,5,'Путеводный огонь','{"lvl":1,"concentration":true,"application_targets":{"count":3},
"status_effects":[{"key":"light","effect":{"id":801,"name":"Покров"},"apply_on":"cast","duration":{"kind":"minutes","value":1},"concentration":true}]}');
INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(801,1,'native'),(802,1,'native');
UPDATE dndshare."char" SET data=jsonb_set(data,'{values,states}',
 '[{"uid":"potion-cover","effect_id":801,"duration":{"kind":"manual"},"source":{"kind":"potion","label":"Зелье"}}]')
 WHERE user_id=(SELECT id FROM dndshare.users WHERE login='release-peer');`)
		if err != nil {
			t.Fatal(err)
		}
		if _, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data=$1::jsonb WHERE uuid=$2`, document, documentTestCharacter); err != nil {
			t.Fatal(err)
		}
	}, "peer")
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT
 (c.data#>>'{values,spells,slot_pools,long_rest,0,used}')::int=4
 AND (SELECT count(*)=3 FROM dndshare.spell_cast_receipt WHERE char_id=c.id)
 AND (SELECT count(*)=4 AND count(*) FILTER(WHERE status='accepted')=2 AND count(*) FILTER(WHERE status='rejected')=2
      FROM dndshare.item_transfer WHERE sender_char_id=c.id AND purpose='use')
 AND EXISTS(SELECT 1 FROM dndshare."char" peer JOIN dndshare.users u ON u.id=peer.user_id
      WHERE u.login='release-peer' AND jsonb_array_length(peer.data#>'{values,states}')=1
      AND peer.data#>>'{values,states,0,uid}'='potion-cover')
 AND NOT EXISTS(SELECT 1 FROM dndshare.character_concentration WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected three casts, four decisions, surviving potion and no active concentration: %v", err)
	}
}
