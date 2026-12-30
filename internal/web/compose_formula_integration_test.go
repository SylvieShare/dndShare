package web

import (
	"encoding/json"
	"net/url"
	"testing"
)

func TestComposeFormulaPostgres(t *testing.T) {
	for _, sheet := range composeReleaseSystems() {
		t.Run(sheet.name, func(t *testing.T) { checkComposeFormula(t, sheet) })
	}
}

func checkComposeFormula(t *testing.T, sheet releaseSheet) {
	payload := url.PathEscape(`{"formula":"2к6 + 1d4 − 2","label":"Добыча"}`)
	description := `<p>Находка: <span data-rich-node="dice" data-rich-payload="` + payload + `" contenteditable="false">Добыча</span></p>`
	var data map[string]any
	if err := json.Unmarshal([]byte(sheet.document), &data); err != nil {
		t.Fatal(err)
	}
	values := data["values"].(map[string]any)
	switch sheet.name {
	case "dnd":
		values["actions"] = []map[string]string{{"uid": "loot", "title": "Тайник", "action_type": "free", "description": description}}
	case "red":
		values["lifepath"].(map[string]any)["notes"] = description
	case "v20":
		values["notes"] = description
	default:
		t.Fatal("missing formula fixture", sheet.name)
	}
	doc, err := json.Marshal(data)
	if err != nil {
		t.Fatal(err)
	}
	sheet.document = string(doc)
	f := runSeededComposeFixture(t, "formula-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
		if sheet.name != "dnd" {
			if _, err := f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET public_visible=true WHERE uuid=$1`, documentTestCharacter); err != nil {
				t.Fatal(err)
			}
		}
	}, "peer")
	var unchanged bool
	var count int
	err = f.pool.QueryRow(t.Context(), `SELECT data=$2::jsonb,
 (SELECT count(*) FROM dndshare.session_event WHERE event_type='dice_roll')
 FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter, sheet.document).Scan(&unchanged, &count)
	if err != nil || !unchanged || count != 1 {
		t.Fatalf("unchanged=%v rolls=%d err=%v", unchanged, count, err)
	}
}
