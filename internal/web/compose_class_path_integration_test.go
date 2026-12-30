package web

import "testing"

func TestComposeClassPathPostgres(t *testing.T) {
	f := runSeededComposeFixture(t, "class-path-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES
 (9,'Классы',1,'[]'),(17,'Подклассы',1,'[]'),(4,'Способности класса',1,'[]'),(5,'Заклинания',1,'[]');
 INSERT INTO dndshare.item(id,type_id,name,name_en,parent_id,data) VALUES
 (51,9,'Волшебник','Wizard',null,'{"hit_die":"d6","subclass_level":2,"caster_progression":"full","spellcasting":{"ability":4}}'),
 (52,9,'Колдун','Warlock',null,'{"hit_die":"d8","subclass_level":1,"caster_progression":"pact","spellcasting":{"ability":6}}'),
 (61,17,'Школа ветра',null,51,'{"class":{"id":51},"granted_spells":[{"level":2,"spell":91}]}'),
 (62,17,'Морской покровитель',null,52,'{"class":{"id":52},"granted_spells":[{"level":1,"spell":92}]}'),
 (71,4,'Знание рун',null,null,'{"class_ids":[51],"level":1,"max_use":4}'),
 (72,4,'Порыв ветра',null,null,'{"class_ids":[51],"subclass_ids":[61],"level":2,"max_use":3}'),
 (73,4,'Шаг по воздуху',null,null,'{"class_ids":[51],"subclass_ids":[61],"level":5}'),
 (74,4,'Взгляд из глубин',null,null,'{"class_ids":[52],"subclass_ids":[62],"level":1,"max_use":2}'),
 (75,4,'Будущее умение',null,null,'{"class_ids":[52],"subclass_ids":[62],"level":2}'),
 (91,5,'Попутный ветер',null,null,'{"lvl":1}'),
 (92,5,'Голос моря',null,null,'{"lvl":1}');
 INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
 SELECT id,1,'native' FROM dndshare.item WHERE id IN (51,52,61,62,71,72,73,74,75,91,92)`)
		if err != nil {
			t.Fatal(err)
		}
		_, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data='{"values":{"name":"Аделина","lvl":{"level":4,"exp":6500},"classes":[{"id":51,"name":"Волшебник","level":4}],
 "CON":{"value":{"base":14}},"INT":{"value":{"base":16}},"CHA":{"value":{"base":15}},
 "hp":{"current":19,"temp":2,"max":{"base":26,"bonuses":[]},"hitDice":[{"die":"d6","total":4,"used":2}]},
 "abilities_class":[{"id":71,"uid":"runic","count":1,"resource_version":1}],
 "spells":{"slot_pools":{"long_rest":[{"level":1,"total":4,"used":1},{"level":2,"total":3,"used":2}]},
 "tabs":[{"key":"custom","name":"Записная книга","class_item_id":51,"casting_ability":4,"spells":[]}]}}}'::jsonb WHERE uuid=$1`, documentTestCharacter)
		if err != nil {
			t.Fatal(err)
		}
	})
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT version=3 AND data #>> '{values,lvl,level}'='6' AND
 data #>> '{values,classes,0,subclass,id}'='61' AND data #>> '{values,classes,1,subclass,id}'='62' AND
 data #>> '{values,hp,current}'='32' AND jsonb_array_length(data #> '{values,abilities_class}')=4
 FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("expected both subclass choices on the original sheet: %v", err)
	}
}
