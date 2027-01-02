package web

import "testing"

func TestComposeReplacementPostgres(t *testing.T) {
	for _, mode := range []string{"spell", "ability"} {
		t.Run(mode, func(t *testing.T) {
			sheet := dndReleaseSheet
			sheet.name = mode
			f := runSeededComposeFixture(t, "replacement-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
				_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES
 (9,'Классы',1,'[]'),(4,'Способности класса',1,'[]'),(5,'Заклинания',1,'[]');
 INSERT INTO dndshare.item(id,type_id,name,data) VALUES
 (51,9,'Бард','{"hit_die":"d8"}'),
 (53,5,'Волшебная рука','{"lvl":0,"classes":[51]}'),
 (96,5,'Искра','{"lvl":1,"classes":[51]}'),
 (9712,5,'Звёздный луч','{"lvl":1,"classes":[51]}'),
 (9713,5,'Лунный мост','{"lvl":1}'),
 (810,4,'Арканы','{"class_ids":[51],"level":2,"ability_selection":{"counts":[{"level":2,"count":1}],"replace_count":1}}'),
 (811,4,'Старая руна','{"class_ids":[51],"level":2,"selection_parent_id":810,"max_use":4,"choices":[{"key":"gift","text":"Заговор руны","source":"item","from_item_type_id":5,"grant_spells":true,"casting_ability":6}]}'),
 (812,4,'Новая руна','{"class_ids":[51],"level":2,"selection_parent_id":810,"max_use":3,"granted_spells":[{"spell":96,"ability":5}]}');
 INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
 SELECT id,1,'native' FROM dndshare.item WHERE id IN (51,53,96,9712,9713,810,811,812)`)
				if err != nil {
					t.Fatal(err)
				}
				extra := `"abilities_class":[]`
				originalGrant := ""
				if mode == "spell" {
					_, err = f.pool.Exec(t.Context(), `UPDATE dndshare.item SET data=data || '{"caster_progression":"full","spellcasting":{"ability":6,"selection_mode":"known","known_progression":[{"level":5,"spells":1,"cantrips":1}]},"granted_spells":[{"level":5,"spell":9713}]}'::jsonb WHERE id=51`)
					if err != nil {
						t.Fatal(err)
					}
				} else {
					originalGrant = `,{"id":53,"key":"ability:811:spell:53","source":{"kind":"ability","item_id":811,"label":"Старая руна","casting_ability":6},"casting_ability":6}`
					extra = `"abilities_class":[{"id":810},{"id":811,"selection_source":810,"uid":"original-rune","count":1,"resource_version":1,"choices":{"gift":[53]}}],
 "abilities_story":[{"id":811,"uid":"second-rune","count":2,"resource_version":1}],
 "feature_choices":{"811":[53],"8110":["other"]},
 "states":[{"uid":"old","source":{"kind":"ability","item_id":811,"entry_key":"original-rune"}},
 {"uid":"class-only","source":{"kind":"feature_action","item_id":811,"value_id":"abilities_class"}},
 {"uid":"spell","source":{"kind":"spell","item_id":811}},{"uid":"custom","source":{"kind":"manual"}},
 {"uid":"story","source":{"kind":"feature_action","item_id":811,"value_id":"abilities_story","entry_key":"second-rune"}},
 {"uid":"legacy","source":{"kind":"feature_action","item_id":811}}]`
				}
				doc := `{"values":{"name":"Аделина","lvl":{"level":4},"classes":[{"id":51,"name":"Бард","level":4}],
 "CON":{"value":{"base":14}},"CHA":{"value":{"base":18}},
 "hp":{"current":21,"temp":2,"max":{"base":29,"bonuses":[]}},` + extra + `,
 "spells":{"slot_pools":{"long_rest":[null,{"level":1,"total":4,"used":1,"custom":37},"legacy",{"level":2,"total":3,"used":2},{"future":1}]},
 "tabs":[null,{"key":"bard","name":"Бард","class_item_id":51,"mode":"known","casting_ability":6,
 "spells":[{"id":53,"key":"hand","custom":true},{"id":96,"key":"spark"}]},"archive",{"key":"manual","name":"Свои","spells":[{"id":96,"key":"private"}]}],
 "grants":[{"id":53,"key":"extra","source":{"kind":"manual","label":"Находка"}}` + originalGrant + `]}}}`
				_, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data=$1::jsonb WHERE uuid=$2`, doc, documentTestCharacter)
				if err != nil {
					t.Fatal(err)
				}
			})
			var ok bool
			err := f.pool.QueryRow(t.Context(), `SELECT version=2 AND data #>> '{values,lvl,level}'='5' AND
 data #>> '{values,spells,tabs,2}'='archive' AND data #>> '{values,spells,slot_pools,long_rest,2}'='legacy'
 FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
			if err != nil || !ok {
				t.Fatalf("expected one replacement, preserving imported rows: %v", err)
			}
		})
	}
}
