package web

import "testing"

func testComposeSequenceSheet(t *testing.T) {
	sheet := dndReleaseSheet
	document := `{"values":{"name":"Аделина","hp":{"current":21,"max":29},"lvl":{"level":4},
      "spells":{"tabs":[{"key":"bard","name":"Бард","casting_ability":6,"spells":[{"id":802,"key":"spark"}]}],
      "slot_pools":{"long_rest":[{"level":1,"total":4,"used":1},{"level":2,"total":2,"used":0}]}}}}`
	runSeededComposeFixture(t, "sequence-sheet-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.suggest_type(id,name,source_id) VALUES(12,'Урон',1) ON CONFLICT DO NOTHING;
        INSERT INTO dndshare.suggest(id,type_id,value,color) VALUES(501,12,'Огонь','#bb5522'),(502,12,'Холод','#55bbff');
        INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(5,'Заклинания',1,'[]');
        INSERT INTO dndshare.item(id,type_id,name,data) VALUES(802,5,'Полярные лучи',
         '{"lvl":1,"range":{"distance":60},"damage":{"range_attack":true,"instances":2,
          "scaling":"slot","addon_instances":1,"dices":[{"count":1,"dice_id":"d6"}],
          "roll_table":{"source":"separate","sides":2,"count":10,
          "rows":[{"value":1,"damage_type":501},{"value":2,"damage_type":502}]}}}');
        INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(802,1,'native');`)
		if err != nil {
			t.Fatal(err)
		}
		if _, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data=$1::jsonb WHERE uuid=$2`, document, documentTestCharacter); err != nil {
			t.Fatal(err)
		}
	}, "peer")
}
