package redcatalogue

import (
	"bytes"
	"encoding/json"
	"os"
	"testing"

	"dndshare/internal/cyberpunkred"
	"dndshare/internal/store"
	"dndshare/internal/testdb"
)

func TestRedSurgeryOptionPostgres(t *testing.T) {
	ctx := t.Context()
	pool := testdb.Pool(t)
	st, err := store.Open(ctx, pool.Config().ConnString())
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()
	result, err := st.InstallRedCatalogue(ctx, cyberpunkred.CoreHash(), true)
	if err != nil {
		t.Fatal(err)
	}
	script, err := os.ReadFile("surgery-option.sql")
	if err != nil {
		t.Fatal(err)
	}
	apply := func(write bool) {
		t.Helper()
		tx, err := pool.Begin(ctx)
		if err != nil {
			t.Fatal(err)
		}
		defer tx.Rollback(ctx)
		if write {
			if _, err = tx.Exec(ctx, "SET LOCAL dndshare.red_surgery_option = 'apply'"); err != nil {
				t.Fatal(err)
			}
		}
		if _, err = tx.Exec(ctx, string(script)); err != nil {
			t.Fatal(err)
		}
		if err = tx.Commit(ctx); err != nil {
			t.Fatal(err)
		}
	}
	var kind, dict int64
	if err = pool.QueryRow(ctx, `SELECT t.id,d.id FROM dndshare.item_type t JOIN dndshare.suggest_type d USING(source_id)
   WHERE t.source_id=$1 AND t.name='Киберимпланты' AND d.name='Места установки'`, result.SourceID).Scan(&kind, &dict); err != nil {
		t.Fatal(err)
	}
	snapshot := func() string {
		t.Helper()
		var raw string
		if err := pool.QueryRow(ctx, `SELECT jsonb_build_array(
       (SELECT fields FROM dndshare.item_type WHERE id=$1),
       (SELECT jsonb_agg(to_jsonb(s) ORDER BY id) FROM dndshare.suggest s WHERE type_id=$2),
       (SELECT jsonb_agg(to_jsonb(i) ORDER BY id) FROM dndshare.item i WHERE type_id=$1))::text`, kind, dict).Scan(&raw); err != nil {
			t.Fatal(err)
		}
		return raw
	}
	fresh := snapshot()
	if !bytes.Contains([]byte(fresh), []byte("Не требуется")) {
		t.Fatal("missing option on clean install")
	}
	apply(true)
	if fresh != snapshot() {
		t.Fatal("fresh install was changed")
	}
	// Keep the operator's custom field label and the original item revisions.
	_, err = pool.Exec(ctx, `UPDATE dndshare.item_type SET fields=jsonb_set(fields,'{0,name}','"Справка редактора"')
    WHERE id=$1`, kind)
	if err != nil {
		t.Fatal(err)
	}
	var expected string
	if err = pool.QueryRow(ctx, `SELECT fields::text FROM dndshare.item_type WHERE id=$1`, kind).Scan(&expected); err != nil {
		t.Fatal(err)
	}
	_, err = pool.Exec(ctx, `UPDATE dndshare.item_type SET fields=fields #- ARRAY['1','fields',(
   SELECT (n-1)::text FROM jsonb_array_elements(fields#>'{1,fields}') WITH ORDINALITY o(field,n)
   WHERE field->>'key'='surgery'),'options','-1'] WHERE id=$1`, kind)
	if err != nil {
		t.Fatal(err)
	}
	if _, err = pool.Exec(ctx, `DELETE FROM dndshare.suggest WHERE type_id=$1 AND code='notApplicable'`, dict); err != nil {
		t.Fatal(err)
	}
	before := snapshot()
	start, err := st.HandbookSyncStart(ctx, 1, result.SourceID, 0)
	if err != nil {
		t.Fatal(err)
	}
	apply(false)
	if before != snapshot() {
		t.Fatal("preview modified catalogue")
	}
	apply(true)
	after := snapshot()
	if before == after {
		t.Fatal("repair did not change catalogue")
	}
	apply(true)
	if after != snapshot() {
		t.Fatal("replay changed catalogue")
	}
	cursor, err := st.HandbookSyncStart(ctx, 1, result.SourceID, start.Revision)
	if err != nil {
		t.Fatal(err)
	}
	page, err := st.HandbookSync(ctx, 1, result.SourceID, cursor, 100)
	if err != nil || page.Metadata == nil || len(page.Entries) != 0 {
		t.Fatalf("expected metadata only: %v", err)
	}
	var matched bool
	for _, row := range page.Metadata.Types {
		if row.ID == kind {
			matched = string(row.Fields) == expected
		}
	}
	if !matched {
		t.Fatal("field metadata did not preserve the edited schema")
	}
	found := 0
	for _, word := range page.Metadata.Suggests[dict] {
		if word.Code != nil && *word.Code == "notApplicable" && word.Value == "Не требуется" {
			found++
		}
	}
	if found != 1 {
		t.Fatalf("got %d dictionary options", found)
	}
	var oldRows, newRows []json.RawMessage
	if json.Unmarshal([]byte(before), &oldRows) != nil || json.Unmarshal([]byte(after), &newRows) != nil ||
		!bytes.Equal(oldRows[2], newRows[2]) {
		t.Fatal("item records changed")
	}
}
