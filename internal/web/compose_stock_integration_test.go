package web

import "testing"

func seedStockCatalogue(t *testing.T, f authHTTPFixture) {
	_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES
              (1,'Оружие',1,'[]'),(2,'Предметы',1,'[]'),(10,'Снаряжение',1,'[]'),(19,'Магические предметы',1,'[]') ON CONFLICT DO NOTHING;
              INSERT INTO dndshare.item(id,type_id,name,data) VALUES
              (701,1,'Клинок','{}'),(702,1,'Сабля','{"attacks":[{"count":1,"dice_id":"d8","type":1}]}'),(703,1,'Палица','{}'),
              (719,19,'Клинок прилива','{"weapon":{"allowed_base_item_ids":[701,702],"magic_bonus":2},
              "attunement":"none","activation":"equipped","initial_charges":{"mode":"roll","formula":"1d6"},
              "weapon_uses":[{"key":"wave","title":"Волна","attack_mode":"thrown","range_ft":120,"resource_cost":1,
              "steps":[{"key":"line","title":"Урон волной","kind":"damage","dice_count":2,"dice":"d6","damage_type":9,
              "save":{"ability":2,"dc":13,"half":true},"area":{"shape":"line","length_ft":120,"width_ft":5}}]}]}');
              INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
              VALUES(701,1,'native'),(702,1,'native'),(703,1,'native'),(719,1,'native');`)
	if err != nil {
		t.Fatal(err)
	}
}

func TestComposeStockPostgres(t *testing.T) {
	t.Run("catalogue", func(t *testing.T) {
		sheet := dndReleaseSheet
		sheet.name = "catalogue"
		sheet.document = `{"values":{"name":"Аделина","hp":{"current":21,"max":29},"lvl":{"level":4}}}`
		runSeededComposeFixture(t, "stock-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
			seedStockCatalogue(t, f)
			_, err := f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data='{"values":{"name":"Мирра","hp":{"current":25,"max":25},"lvl":{"level":4}}}'
                WHERE user_id=(SELECT id FROM dndshare.users WHERE login='release-peer')`)
			if err != nil {
				t.Fatal(err)
			}
		}, "peer")
	})
	t.Run("exchange", func(t *testing.T) {
		f := runSeededComposeFixture(t, "stock-postgres.mjs", dndReleaseSheet, seedStockCatalogue)

		var statuses string
		var maps, keys, total int
		err := f.pool.QueryRow(t.Context(), `SELECT
       (SELECT string_agg(status,',' ORDER BY id) FROM dndshare.item_transfer),
       count(*) FILTER(WHERE item_name='Карта маяка' AND entry->>'count'='2'),
       count(*) FILTER(WHERE item_name='Ключ'),count(*)
       FROM dndshare.session_inventory WHERE available`).Scan(&statuses, &maps, &keys, &total)
		if err != nil || statuses != "accepted,rejected,accepted,rejected,rejected,accepted" || maps != 1 || keys != 1 || total != 2 {
			t.Fatalf("stock transfers %q, stacks %d, keys %d, total %d: %v", statuses, maps, keys, total, err)
		}
	})
}
