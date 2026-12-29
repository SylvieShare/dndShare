package web

import "testing"

func TestComposeStockPostgres(t *testing.T) {
	f := runComposeFixture(t, "stock-postgres.mjs", dndReleaseSheet)
	var statuses string
	var maps, keys int
	err := f.pool.QueryRow(t.Context(), `SELECT
       (SELECT string_agg(status,',' ORDER BY id) FROM dndshare.item_transfer),
       count(*) FILTER(WHERE item_name='Карта маяка' AND entry->>'count'='2'),
       count(*) FILTER(WHERE item_name='Ключ')
       FROM dndshare.session_inventory WHERE available`).Scan(&statuses, &maps, &keys)
	if err != nil || statuses != "accepted,rejected,accepted,rejected" || maps != 1 || keys != 1 {
		t.Fatalf("stock transfers %q, stacks %d, keys %d: %v", statuses, maps, keys, err)
	}
}
