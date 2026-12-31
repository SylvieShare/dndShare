package web

import "testing"

func TestComposeStockPostgres(t *testing.T) {
	f := runSeededComposeFixture(t, "stock-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES
              (1,'Оружие',1,'[]'),(19,'Магические предметы',1,'[]') ON CONFLICT DO NOTHING;
              INSERT INTO dndshare.item(id,type_id,name,data) VALUES
              (701,1,'Клинок','{}'),(719,19,'Клинок прилива','{}');
              INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
              VALUES(701,1,'native'),(719,1,'native');`)
		if err != nil {
			t.Fatal(err)
		}
	})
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
}
