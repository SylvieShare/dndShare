package web

import (
	"encoding/json"
	"net/url"
	"testing"
)

func TestComposeFormulaPostgres(t *testing.T) {
	sheet := dndReleaseSheet
	payload := url.PathEscape(`{"formula":"2к6 + 1d4 − 2","label":"Добыча"}`)
	description := `<p>Находка: <span data-rich-node="dice" data-rich-payload="` + payload + `" contenteditable="false">Добыча</span></p>`
	doc, err := json.Marshal(map[string]any{"values": map[string]any{
		"name": "Аделина", "hp": map[string]int{"current": 21, "max": 29},
		"actions": []map[string]string{{"uid": "loot", "title": "Тайник", "action_type": "free", "description": description}},
	}})
	if err != nil {
		t.Fatal(err)
	}
	sheet.document = string(doc)
	f := runComposeFixture(t, "formula-postgres.mjs", sheet, "peer")
	var unchanged bool
	var count int
	err = f.pool.QueryRow(t.Context(), `SELECT data=$2::jsonb,
 (SELECT count(*) FROM dndshare.session_event WHERE event_type='dice_roll')
 FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter, sheet.document).Scan(&unchanged, &count)
	if err != nil || !unchanged || count != 1 {
		t.Fatalf("unchanged=%v rolls=%d err=%v", unchanged, count, err)
	}
}
