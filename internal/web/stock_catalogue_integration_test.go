package web

import (
	"encoding/json"
	"fmt"
	"os"
	"testing"
)

// Optional, offline replay of the instance payloads exported by StockCatalogueTest.
// Each recipient starts with an empty sheet so one variant cannot mask another.
func TestStockCataloguePostgres(t *testing.T) {
	path := os.Getenv("DNDSHARE_STOCK_MATRIX")
	if path == "" {
		t.Skip("requires a local stock matrix")
	}
	raw, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	var fixture struct {
		Items    json.RawMessage
		Commands []struct {
			ID, Edition  int64
			Source, Name string
			Entry        json.RawMessage
		}
	}
	if err = json.Unmarshal(raw, &fixture); err != nil || len(fixture.Commands) == 0 {
		t.Fatalf("invalid stock matrix: %v", err)
	}
	f := newAuthHTTPFixture(t)
	ctx := t.Context()
	exec := func(sql string, args ...any) {
		t.Helper()
		if _, err := f.pool.Exec(ctx, sql, args...); err != nil {
			t.Fatal(err)
		}
	}
	exec(`INSERT INTO dndshare.item_type(id,name,source_id) SELECT id,'kind-'||id,1 FROM unnest(ARRAY[1,2,10,12,19]) id;
          INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES (1,'DND5')`)
	exec(`INSERT INTO dndshare.item(id,type_id,name,data)
      SELECT id,kind,name,data FROM jsonb_to_recordset($1::jsonb) i(id bigint,kind bigint,name text,data jsonb)`, fixture.Items)
	exec(`INSERT INTO dndshare.source_version(id,source_id,version)
        SELECT DISTINCT (e->>'sourceVersionId')::bigint,1,e->>'version'
        FROM jsonb_array_elements($1::jsonb) i,jsonb_array_elements(i->'editions') e
        ON CONFLICT(id) DO NOTHING`, fixture.Items)
	exec(`INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
        SELECT (i->>'id')::bigint,(e->>'sourceVersionId')::bigint,e->>'status'
        FROM jsonb_array_elements($1::jsonb) i,jsonb_array_elements(i->'editions') e`, fixture.Items)
	editions := make([]int64, len(fixture.Commands))
	for i, cmd := range fixture.Commands {
		editions[i] = cmd.Edition
	}
	exec(`INSERT INTO dndshare.users(id,login,password,source_version_id)
          SELECT id,'stock-'||id,'test',1 FROM generate_series(1,$1::integer) id`, len(editions)+1)
	exec(`INSERT INTO dndshare.session(id,owner_user_id,name,system_id,source_version_id,invite_code)
          SELECT DISTINCT edition,1,'Stock',1,edition,'ST-'||edition FROM unnest($1::bigint[]) edition`, editions)
	exec(`INSERT INTO dndshare."char"(id,user_id,template_id,source_version_id,data)
          SELECT n+1,n+1,1,edition,'{"values":{"name":"Player"}}'::jsonb
          FROM unnest($1::bigint[]) WITH ORDINALITY AS rows(edition,n)`, editions)
	exec(`INSERT INTO dndshare.session_participant(id,session_id,char_id,user_id,sort_order)
          SELECT id,source_version_id,id,user_id,id FROM dndshare."char"`)
	for i, cmd := range fixture.Commands {
		player := int64(i + 2)
		action := fmt.Sprintf("61000000-0000-4000-8000-%012d", player)
		fail := func(step string, err error) {
			t.Helper()
			t.Fatalf("case %d item #%d %s, %s: %v", i, cmd.ID, cmd.Name, step, err)
		}
		if err = f.store.AddSessionInventory(ctx, cmd.Edition, 1, cmd.Source, cmd.Name, action, cmd.Entry); err != nil {
			fail("add", err)
		}
		var id string
		if err = f.pool.QueryRow(ctx, `SELECT id::text FROM dndshare.session_inventory WHERE session_id=$2 AND available AND client_action_id=$1`, action, cmd.Edition).Scan(&id); err != nil {
			fail("stock", err)
		}
		offer, err := f.store.SendSessionInventory(ctx, cmd.Edition, 1, player, id, fmt.Sprintf("62000000-0000-4000-8000-%012d", player))
		if err != nil {
			fail("offer", err)
		}
		if _, err = f.store.ResolveItemTransfer(ctx, player, player, offer.ID, true); err != nil {
			fail("accept", err)
		}
		field := "{values,items,sections,0,items}"
		if cmd.Source == "weapon" {
			field = "{values,weapon}"
		}
		var ok bool
		err = f.pool.QueryRow(ctx, `SELECT coalesce(jsonb_array_length(entries)=1 AND
            entries->0 @> $3::jsonb AND entries->0->>'uid'=$4 AND
            coalesce(entries->0->>'magic_item_id',entries->0->>'item_id')::bigint=$5,false)
            FROM (SELECT data #> $2::text[] entries FROM dndshare."char" WHERE id=$1) sheet`,
			player, field, cmd.Entry, fmt.Sprintf("transfer-%d", offer.ID), cmd.ID).Scan(&ok)
		if err != nil || !ok {
			fail("persisted instance", err)
		}
	}
	t.Logf("accepted and checked %d stock variants", len(fixture.Commands))
}
