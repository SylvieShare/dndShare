package web

import "testing"

func TestComposeExchangePostgres(t *testing.T) {
	for _, scenario := range []string{"membership", "chronicle"} {
		t.Run(scenario, func(t *testing.T) {
			sheet := dndReleaseSheet
			sheet.name = scenario
			sheet.document = `{"values":{"name":"Аврора","hp":{"current":21,"max":29},"items":{"equipped":[],"sections":[{"id":"bag","name":"Рюкзак","slots":{"chalk":0},"items":[{"uid":"chalk","item_id":null,"override":{"name":"Мел"},"count":3,"params":{}}]}]}}}`
			f := runSeededComposeFixture(t, scenario+"-postgres.mjs", sheet, seedComposeWallet, "peer")
			want := "rejected"
			if scenario == "chronicle" {
				want = "rejected,accepted"
			}
			var decisions, events string
			err := f.pool.QueryRow(t.Context(), `SELECT
                (SELECT string_agg(status,',' ORDER BY id) FROM dndshare.item_transfer),
                (SELECT string_agg(data->>'status',',' ORDER BY id) FROM dndshare.session_event WHERE event_type='item_transfer')`).Scan(&decisions, &events)
			if err != nil || decisions != want || events != want {
				t.Fatalf("transfers=%q events=%q want %q: %v", decisions, events, want, err)
			}
		})
	}
	for _, decision := range []string{"accepted", "rejected"} {
		t.Run(decision, func(t *testing.T) {
			sheet := dndReleaseSheet
			sheet.name = decision
			sheet.document = `{"values":{"name":"Аврора","hp":{"current":21,"max":29},"money":{"order":[72],"amounts":{"72":4000000001}},
              "items":{"equipped":[],"sections":[{"id":"bag","name":"Рюкзак","slots":{"chalk":0,"rope":1},"items":[
                {"uid":"chalk","item_id":null,"override":{"name":"Мел"},"count":3,"params":{}},
                {"uid":"rope","item_id":null,"override":{"name":"Верёвка"},"count":1,"params":{}}]}]}}}`
			f := runSeededComposeFixture(t, "exchange-postgres.mjs", sheet, seedComposeWallet, "peer")
			checkWalletAndInventory(t, f, decision)
			var status string
			var transfers int
			if err := f.pool.QueryRow(t.Context(), `SELECT string_agg(status,','), (SELECT count(*) FROM dndshare.session_event WHERE event_type='money_transfer') FROM dndshare.item_transfer`).Scan(&status, &transfers); err != nil || status != decision || transfers != 1 {
				t.Fatalf("unexpected item status %q or money event count %d: %v", status, transfers, err)
			}
		})
	}
}

// Check both persisted documents after replay, independently of browser caches and receipts.
func checkWalletAndInventory(t *testing.T, f authHTTPFixture, decision string) {
	t.Helper()
	for _, player := range []string{"owner", "peer"} {
		var balance int64
		var entries string
		err := f.pool.QueryRow(t.Context(), `SELECT (c.data#>>'{values,money,amounts,72}')::bigint,
            (SELECT coalesce(string_agg((entry->>'uid') || ':' || (entry->>'count'),',' ORDER BY entry->>'uid'),'')
             FROM jsonb_array_elements(c.data#>'{values,items,sections}') section,
             jsonb_array_elements(section->'items') entry)
          FROM dndshare."char" c JOIN dndshare.users u ON c.user_id=u.id WHERE u.login=$1`, "release-"+player).Scan(&balance, &entries)
		if err != nil {
			t.Fatal(err)
		}
		want := "rope:1"
		var amount int64
		if player == "peer" {
			amount = 4000000006
			want = ""
			if decision == "accepted" {
				if err := f.pool.QueryRow(t.Context(), `SELECT 'transfer-'||id||':3' FROM dndshare.item_transfer`).Scan(&want); err != nil {
					t.Fatal(err)
				}
			}
		} else if decision == "rejected" {
			want = "chalk:3,rope:1"
		}
		if balance != amount || entries != want {
			t.Fatalf("%s wallet=%d inventory=%q, want %d and %q", player, balance, entries, amount, want)
		}
	}
}

func seedComposeWallet(t *testing.T, f authHTTPFixture) {
	t.Helper()
	_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.suggest_type(id,name,source_id) VALUES(17,'Валюты',1) ON CONFLICT DO NOTHING;
        INSERT INTO dndshare.suggest(id,type_id,value,color) VALUES(15,17,'Драгоценные камни',NULL),(72,17,'Кроны','#ffca59');
        UPDATE dndshare."char" SET data='{"values":{"name":"Мирра","money":{"order":[72],"amounts":{"72":5}},"items":{"equipped":[],"sections":[{"id":"bag","items":[],"slots":{}}]}}}' WHERE user_id=(SELECT id FROM dndshare.users WHERE login='release-peer')`)
	if err != nil {
		t.Fatal(err)
	}
}
