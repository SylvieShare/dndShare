package web

import "testing"

func TestComposeProgressionPostgres(t *testing.T) {
	sheet := dndReleaseSheet
	document := `{"values":{"name":"Аделина","lvl":{"level":4,"exp":6500},"classes":[{"id":51,"name":"Бард","level":4}],
 "CON":{"value":{"base":14,"bonuses":[]}},"CHA":{"value":{"base":18,"bonuses":[]}},
 "hp":{"current":37,"temp":2,"max":{"base":29,"bonuses":[]},"hitDice":[{"die":"d8","total":4,"used":2}]},
 "abilities_race":[{"id":54}],"abilities_class":[],"notes":"Записка",
 "spells":{"slot_pools":{"long_rest":[{"level":1,"total":4,"used":1},{"level":2,"total":3,"used":2}]},
 "tabs":[{"key":"bard","name":"Бард","class_item_id":51,"casting_ability":6,"spells":[]}]}}}`
	f := runSeededComposeFixture(t, "progression-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES
 (9,'Классы',1,'[]'),(3,'Расовые способности',1,'[]'),(4,'Способности класса',1,'[]'),(5,'Заклинания',1,'[]');
 INSERT INTO dndshare.item(id,type_id,name,data) VALUES
 (51,9,'Бард','{"hit_die":"d8","caster_progression":"full","spellcasting":{"ability":6},"granted_spells":[{"level":5,"spell":57}]}'),
 (54,3,'Стойкость','{"hp_bonuses":[{"per_level":2}]}'),
 (56,4,'Вдохновение','{"level":5,"class_ids":[51],"max_use":3}'),
 (57,5,'Лунный мост','{"lvl":3}');
 INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
 SELECT id,1,'native' FROM dndshare.item WHERE id IN (51,54,56,57)`)
		if err != nil {
			t.Fatal(err)
		}
		if _, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data=$1::jsonb WHERE uuid=$2`, document, documentTestCharacter); err != nil {
			t.Fatal(err)
		}
	})
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT version=6 AND data #>> '{values,lvl,level}'='5' AND
 data #>> '{values,classes,0,level}'='5' AND data #>> '{values,hp,current}'='39' AND data #>> '{values,notes}'='Письмо из порта' AND
 jsonb_array_length(data #> '{values,hp,history}')=2 AND
 data #>> '{values,hp,history,1,gain}'='7' AND data #>> '{values,abilities_class,0,id}'='56' AND
 data #>> '{values,spells,grants,0,id}'='57' FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("expected one advancement after undo and redo: %v", err)
	}
}
