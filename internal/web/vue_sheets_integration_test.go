package web

import (
	"encoding/json"
	"os"
	"testing"
)

type vueSheetCase struct {
	VueDocument json.RawMessage
	Spells      []int64
	Expected    struct{ Programs []string }
}

// Use a spell-rich D&D character and a RED character with a populated deck.
func (v vueSheetCase) selectionSize() int { return len(v.Spells) + len(v.Expected.Programs) }

// This optional profile only accepts local documents exported by the old
// wizard. The staged site itself does not need Vue or its dependencies.
func TestVueSheetsPostgres(t *testing.T) {
	path := os.Getenv("DND_VUE_MATRIX")
	if path == "" {
		t.Skip("requires the wizard matrix")
	}
	if os.Getenv("DND_COMPOSE_RELEASE") == "" {
		t.Fatal("missing staged site")
	}
	raw, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	var matrix struct {
		Editions []struct {
			ID      int
			Version string
			Items   json.RawMessage
			Cases   []vueSheetCase
		}
		Suggests json.RawMessage
		Red      json.RawMessage
		RedCases []vueSheetCase
		Vampire  struct{ Cases []vueSheetCase }
	}
	if err = json.Unmarshal(raw, &matrix); err != nil {
		t.Fatal(err)
	}
	if len(matrix.Editions) != 2 || matrix.Editions[0].Version != "2014" || matrix.Editions[1].Version != "2024" {
		t.Fatal("expected 2014 and 2024")
	}
	run := func(sheet releaseSheet, edition int, items json.RawMessage, cases []vueSheetCase) {
		t.Run(sheet.name, func(t *testing.T) {
			if len(cases) == 0 || edition <= 0 {
				t.Fatal("empty edition")
			}
			docs := make([]json.RawMessage, len(cases))
			chosen := 0
			for i, row := range cases {
				if len(row.VueDocument) == 0 || row.VueDocument[0] != '{' {
					t.Fatal("matrix has no Vue documents, regenerate with node parity/wizard.mjs")
				}
				docs[i] = row.VueDocument
				if row.selectionSize() > cases[chosen].selectionSize() {
					chosen = i
				}
			}
			if sheet.template == "VTM20" {
				if len(cases) != 2 {
					t.Fatal("expected a fresh and a populated V20 document")
				}
				chosen = 1
			} else if cases[chosen].selectionSize() == 0 {
				t.Fatal("no spell or deck sample in this matrix")
			}
			batch, err := json.Marshal(docs)
			if err != nil {
				t.Fatal(err)
			}
			f := runSeededComposeFixture(t, "vue-sheets-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
				exec := func(query string, args ...any) {
					t.Helper()
					if _, err := f.pool.Exec(t.Context(), query, args...); err != nil {
						t.Fatal(err)
					}
				}
				if sheet.edition != edition {
					exec(`INSERT INTO dndshare.source_version(id,source_id,version) VALUES($1,1,'2024')`, edition)
				}
				if sheet.template == "DND5" {
					exec(`INSERT INTO dndshare.suggest_type(id,name,source_id)
                        SELECT key::bigint,'dictionary-'||key,1 FROM jsonb_each($1::jsonb)`, matrix.Suggests)
					exec(`INSERT INTO dndshare.suggest(type_id,id,value,code,color,"desc")
                        SELECT d.key::bigint,v.id,v.value,v.code,v.color,v."desc" FROM jsonb_each($1::jsonb) d,
                        jsonb_to_recordset(d.value) v(id bigint,value text,code text,color text,"desc" text)`, matrix.Suggests)
				}
				exec(`INSERT INTO dndshare.item_type(id,name,source_id,fields)
      SELECT DISTINCT "typeId",'type-'||"typeId",$2::bigint,'[]'::jsonb FROM jsonb_to_recordset($1::jsonb) i("typeId" bigint)`, items, sheet.edition)
				exec(`INSERT INTO dndshare.item(id,type_id,name,name_en,data)
      SELECT id,"typeId",name,"nameEn",data FROM jsonb_to_recordset($1::jsonb) i(id bigint,"typeId" bigint,name text,"nameEn" text,data jsonb)`, items)
				exec(`INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) SELECT id,$1,'native' FROM dndshare.item`, edition)
				exec(`UPDATE dndshare."char" SET source_version_id=$1,data=$2::jsonb WHERE uuid=$3`, edition, docs[chosen], documentTestCharacter)
				exec(`INSERT INTO dndshare."char"(user_id,template_id,source_version_id,data,public_visible)
      SELECT u.id,1,$1,v.doc,false FROM dndshare.users u CROSS JOIN jsonb_array_elements($2::jsonb) WITH ORDINALITY v(doc,n)
      WHERE u.login='release-guest' AND n<>$3`, edition, string(batch), chosen+1)
				t.Logf("loaded %d Vue documents, editing sample %d", len(docs), chosen)
			})
			var ok bool
			err = f.pool.QueryRow(t.Context(), `WITH originals AS (
          SELECT doc,n FROM jsonb_array_elements($4::jsonb) WITH ORDINALITY v(doc,n)
      ) SELECT count(*)=$1 AND bool_and(NOT public_visible AND NOT deleted AND source_version_id=$3)
        AND count(*) FILTER(WHERE version=2 AND uuid=$2 AND data=(
            SELECT jsonb_set(doc,$6::text[],to_jsonb('Навигатор'::text)) FROM originals WHERE n=$5))=1
        AND NOT EXISTS (
            SELECT doc FROM originals WHERE n<>$5
            EXCEPT ALL SELECT data FROM dndshare."char" WHERE uuid<>$2 AND version=1)
      FROM dndshare."char"`, len(docs), documentTestCharacter, edition, string(batch), chosen+1, sheet.field).Scan(&ok)
			if err != nil || !ok {
				t.Fatalf("unexpected sheet writes: %v", err)
			}
		})
	}
	for _, e := range matrix.Editions {
		sheet := dndReleaseSheet
		sheet.name = e.Version
		run(sheet, e.ID, e.Items, e.Cases)
	}
	red := composeReleaseSystems()[1]
	run(red, red.edition, matrix.Red, matrix.RedCases)
	vampire := composeReleaseSystems()[2]
	run(vampire, vampire.edition, json.RawMessage("[]"), matrix.Vampire.Cases)
}
