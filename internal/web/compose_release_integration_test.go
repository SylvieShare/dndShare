package web

import (
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"testing"

	"dndshare/internal/config"
	"dndshare/internal/cyberpunkred"
	"dndshare/internal/storage"
)

// TestComposeReleasePostgres serves the staged release bytes and a real isolated API.
// Static routing uses the intended public host. Credentials stay on loopback.
func TestComposeReleasePostgres(t *testing.T) {
	f := runComposeFixture(t, "release-postgres.mjs", dndReleaseSheet)
	checkReleaseField(t, f, dndReleaseSheet, "Навигатор")
}

type releaseSheet struct {
	name, system, version, template, document string
	edition                                   int
	field                                     []string
}

var dndReleaseSheet = releaseSheet{
	"dnd", "DND5e", "2014", "DND5", `{"values":{"name":"Аделина","hp":{"current":21,"max":29}}}`, 1, []string{"values", "person_origin"},
}

func composeReleaseSystems() []releaseSheet {
	return []releaseSheet{
		dndReleaseSheet,
		{"red", "Cyberpunk", "RED", "CYBERPUNK_RED", `{"system":"cyberpunk-red","schemaVersion":1,"values":{
          "identity":{"handle":"Астра"},"stats":{"INT":6,"REF":8,"DEX":6,"TECH":6,"COOL":6,"WILL":6,"LUCK":6,"MOVE":6,"BODY":6,"EMP":6},
          "skills":[{"key":"perception","rank":4,"uid":"eye"}],"roles":[{"key":"solo","uid":"pilot","rank":4,"choices":{}}],"health":{"current":40},"luck":{"current":6},
          "humanity":{"current":60},"inventory":{"spaces":[],"entries":[]},"lifepath":{"general":{"culture":"Север"}}}}`, 3, []string{"values", "identity", "handle"}},
		{"v20", "Vampire: TM", "V20", "VTM20", `{"values":{"char_name":"Агата","clan":"Тореадор","strength":2,"mask":"Наблюдатель",
          "blood_pool":{"current":12,"max":20},"disciplines":[{"name":"Присутствие","value":3}]}}`, 2, []string{"values", "char_name"}},
	}
}

func TestComposeCreationPostgres(t *testing.T) {
	for _, sheet := range composeReleaseSystems() {
		t.Run(sheet.name, func(t *testing.T) {
			f := runSeededComposeFixture(t, "creation-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
				if sheet.name != "red" {
					return
				}
				catalogue, err := f.store.InstallRedCatalogue(t.Context(), cyberpunkred.CoreHash(), true)
				if err != nil || catalogue.Items == 0 || catalogue.VersionID != int64(sheet.edition) {
					t.Fatalf("RED catalogue for the wizard was not installed: %v", err)
				}
			})
			var sheets, receipts int
			if err := f.pool.QueryRow(t.Context(), `SELECT count(*),count(r.client_action_id)
                FROM dndshare."char" c JOIN dndshare.users u ON c.user_id=u.id
                LEFT JOIN dndshare.character_creation_receipt r ON r.character_id=c.id AND r.user_id=c.user_id
                WHERE u.login='release-owner' AND c.source_version_id=$1 AND c.template_id=1 AND NOT c.deleted`, sheet.edition).
				Scan(&sheets, &receipts); err != nil || sheets != 2 || receipts != 1 {
				t.Fatalf("expected one seed and one new character with one receipt. characters=%d receipts=%d err=%v", sheets, receipts, err)
			}
		})
	}
}

func TestComposeHandoffPostgres(t *testing.T) {
	for _, scenario := range []string{"edit", "receipt", "later"} {
		t.Run(scenario, func(t *testing.T) {
			sheet := dndReleaseSheet
			sheet.name = scenario
			// Vue initializes missing stat modifiers on opening. Seed a complete baseline
			// so that the only document mutation in this test is the user's note.
			sheet.document = `{"var":{"stats":{"1":0,"2":0,"3":0,"4":0,"5":0,"6":0}},
 "values":{"name":"Аделина","hp":{"current":21,"max":29},"notes":"Проверить карту библиотеки"}}`
			f := runComposeFixture(t, "handoff-postgres.mjs", sheet)
			expected := "offline note from Vue"
			if scenario != "edit" {
				expected = "committed note from Vue"
			}
			var correct bool
			err := f.pool.QueryRow(t.Context(), `SELECT c.data#>>'{values,notes}'=$2
 AND (SELECT count(*) FILTER(WHERE author_user_id=c.user_id)=1
        AND count(*)=CASE WHEN $3 THEN 2 ELSE 1 END
        AND count(DISTINCT author_user_id)=count(*) FROM dndshare.character_change WHERE char_id=c.id)
 AND (NOT $3 OR c.data#>>'{values,person_origin}'='Проводник')
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter, expected, scenario == "later").Scan(&correct)
			if err != nil || !correct {
				t.Fatalf("expected one recovered Vue note from its owner: %v", err)
			}
		})
	}
}

func TestComposeProfileSwapPostgres(t *testing.T) {
	t.Run("edition", func(t *testing.T) {
		f := runComposeFixture(t, "edition-postgres.mjs", composeReleaseSystems()[2])
		var correct bool
		err := f.pool.QueryRow(t.Context(), `SELECT
 (SELECT source_version_id FROM dndshare.users WHERE login='release-owner')=2
 AND (SELECT source_version_id FROM dndshare.users WHERE login='release-guest')=1
 AND NOT EXISTS (SELECT 1 FROM dndshare.character_change)`).Scan(&correct)
		if err != nil || !correct {
			t.Fatalf("expected only the owner's edition to change: %v", err)
		}
	})
	for _, mode := range []string{"two-tabs", "timer"} {
		t.Run(mode, func(t *testing.T) {
			t.Setenv("DND_TEST_PROFILE_RECOVERY", mode)
			checkComposeProfileSwap(t)
		})
	}
}

func checkComposeProfileSwap(t *testing.T) {
	t.Helper()
	f := runComposeFixture(t, "profile-swap-postgres.mjs", composeReleaseSystems()[2])
	var correct bool
	err := f.pool.QueryRow(t.Context(), `SELECT c.data#>>'{values,health,0}'='bashing'
 AND (SELECT count(*)=1 AND bool_and(author_user_id=c.user_id) FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&correct)
	if err != nil || !correct {
		t.Fatalf("expected a single V20 wound submitted by its owner: %v", err)
	}
}

func TestComposeSharedPostgres(t *testing.T) {
	f := runComposeFixture(t, "shared-sheet-postgres.mjs", dndReleaseSheet)
	checkReleaseField(t, f, dndReleaseSheet, "Проводник")
}

func TestComposeDefensesPostgres(t *testing.T) {
	sheet := dndReleaseSheet
	sheet.document = `{"values":{"name":"Аделина","hp":{"current":21,"max":{"base":29}},
      "lvl":{"level":5},"prof_bonus":{"auto":true},"DEX":{"value":14},"WIS":{"value":16,"skills":{"10":{"up":1}}},
      "INT":{"value":14,"skills":{"9":{"up":2,"bonuses":[{"value":1}]}}}}}`
	f := runComposeFixture(t, "defenses-postgres.mjs", sheet)
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,DEX,value}'='18'
 AND data#>>'{values,WIS,value}'='12' AND (SELECT count(*)=1 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected one ability update and no writes from the GM readout: %v", err)
	}
}

func TestComposeNpcImpactPostgres(t *testing.T) {
	t.Run("dnd", func(t *testing.T) {
		runComposeFixture(t, "npc-save-postgres.mjs", dndReleaseSheet)
	})
	t.Run("red", testComposeRedNpcImpact)
	t.Run("effects", testComposeImpactEffects)
}

func testComposeRedNpcImpact(t *testing.T) {
	var red releaseSheet
	for _, candidate := range composeReleaseSystems() {
		if candidate.name == "red" {
			red = candidate
		}
	}
	if red.edition == 0 {
		t.Fatal("missing RED fixture")
	}
	f := runComposeFixture(t, "npc-impact-postgres.mjs", red)
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT count(*)=1 AND bool_and(
        npc->>'hpCurrent'='10' AND npc#>>'{override,redArmor,body}'='4'
        AND npc#>>'{override,redArmor,head}'='5' AND jsonb_array_length(npc->'impactHistory')=3
        AND (SELECT count(*) FROM dndshare.session_event WHERE event_type='damage_applied')=3
        AND (SELECT count(*) FROM dndshare.character_change WHERE char_id=(SELECT id FROM dndshare."char" WHERE uuid=$1))=1)
        FROM dndshare.session_encounter e CROSS JOIN LATERAL jsonb_array_elements(e.data->'combatants') AS actors(npc)
        WHERE npc->>'uid'='sentry'`, documentTestCharacter).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected three distinct RED impacts and one character edit: %v", err)
	}
}

func TestComposeReservesPostgres(t *testing.T) {
	f := runComposeFixture(t, "reserves-postgres.mjs", dndReleaseSheet)
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT count(*)=1 AND bool_and(
        npc->>'position'='combat' AND npc->>'initiative'='17'
        AND npc->>'hpCurrent'='10' AND npc->>'hpTemp'='3' AND NOT (npc ? 'reserveTabId')
        AND jsonb_array_length(e.data->'reserveTabs')=1 AND e.data#>>'{reserveTabs,0,name}'='Север')
        FROM dndshare.session_encounter e CROSS JOIN LATERAL jsonb_array_elements(e.data->'combatants') AS actors(npc)
        WHERE npc->>'uid'='wolf'`).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected the original wolf on stage and one new reserve: %v", err)
	}
}

func TestComposeMixedPartyPostgres(t *testing.T) {
	sheet := dndReleaseSheet
	sheet.document = `{"var":{"stats":{"1":0,"2":0,"3":0,"4":0,"5":0,"6":0}},
 "values":{"name":"Аделина","hp":{"current":21,"max":29},"person_origin":"Гавань"}}`
	f := runComposeFixture(t, "mixed-party-postgres.mjs", sheet)
	checkReleaseField(t, f, sheet, "Проводник")
	var count, authors int
	err := f.pool.QueryRow(t.Context(), `SELECT count(*), count(DISTINCT h.author_user_id)
 FROM dndshare.character_change h JOIN dndshare."char" c ON c.id=h.char_id
 WHERE c.uuid=$1`, documentTestCharacter).Scan(&count, &authors)
	if err != nil || count != 2 || authors != 2 {
		t.Fatalf("expected one persisted edit per role, got %d from %d authors: %v", count, authors, err)
	}
}

func TestComposeRoleAcceptancePostgres(t *testing.T) {
	t.Setenv("DND_ACCEPTANCE_PLAYER_LOGIN", "release-owner")
	t.Setenv("DND_ACCEPTANCE_PLAYER_PASSWORD", "local-owner-pass")
	t.Setenv("DND_ACCEPTANCE_MASTER_LOGIN", "release-guest")
	t.Setenv("DND_ACCEPTANCE_MASTER_PASSWORD", "local-guest-pass")
	f := runComposeFixture(t, "role-acceptance.mjs", dndReleaseSheet)
	var kept int
	err := f.pool.QueryRow(t.Context(), `SELECT count(*) FROM dndshare."char"
 WHERE uuid<>$1 AND NOT deleted`, documentTestCharacter).Scan(&kept)
	if err != nil || kept != 0 {
		t.Fatalf("every test character must be removed after acceptance: count=%d, err=%v", kept, err)
	}
}

func TestComposePartyPostgres(t *testing.T) {
	for _, sheet := range composeReleaseSystems() {
		t.Run(sheet.name, func(t *testing.T) {
			f := runComposeFixture(t, "party-postgres.mjs", sheet)
			checkReleaseField(t, f, sheet, "Проводник")
		})
	}
}

func TestComposeManualActionPostgres(t *testing.T) {
	runSeededComposeFixture(t, "manual-action-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data = jsonb_set(data,'{values,actions}',
'[{"uid":"previous","title":"Сохранённое действие","action_type":"action","description":"<b>Прежнее описание</b>",
"requirements":["Прежнее условие"],"extra":{"legacy":true}}]'::jsonb) WHERE uuid = $1`, documentTestCharacter)
		if err != nil {
			t.Fatal(err)
		}
	})
}

func TestComposeWeaponInventoryPostgres(t *testing.T) {
	runSeededComposeFixture(t, "weapon-inventory-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields)
VALUES (1,'Оружие',1,'[]'),(19,'Магические предметы',1,'[]');
INSERT INTO dndshare.item(id,type_id,name,data) VALUES
(826,1,'Клинок разведчика','{"attacks":[{"dice_id":"d8","count":1}]}'),
(827,19,'Рунный клинок','{"weapon":{"allowed_base_item_ids":[828]},"attunement":"none"}'),
(828,1,'Именная рапира','{"attacks":[{"dice_id":"d8","count":1}]}');
INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
VALUES(826,1,'native'),(827,1,'native'),(828,1,'native');`)
		if err != nil {
			t.Fatal(err)
		}
		_, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data = jsonb_set(data,'{values,items}',
'{"equipped":[],"sections":[{"id":"bag","name":"Сумка","slots":{"steel:one":0,"rune:one":1},"items":[
{"uid":"steel:one","item_id":826,"count":5,"params":{"magic_bonus":1},"override":{"name":"Клинки разведчика"}},
{"uid":"rune:one","item_id":827,"count":1,"params":{"magic":{"attuned":true,"remaining":1},"custom":9},"override":{"name":"Старый рунный клинок"}}]}]}'::jsonb)
WHERE uuid = $1`, documentTestCharacter)
		if err != nil {
			t.Fatal(err)
		}
	})
}

func TestComposeInventoryInstancePostgres(t *testing.T) {
	runSeededComposeFixture(t, "inventory-instance-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields,instance_fields)
VALUES(2,'Вещи',1,'[]','[{"key":"length_ft","name":"Длина","type":"int","min":1,"max":200,"default":50,"unit":"фт.",
"applies_when":{"item_data_key":"measurement","value":"length"},"unit_cost_data_key":"unit_cost_copper","unit_weight_data_key":"unit_weight"}]');
INSERT INTO dndshare.item(id,type_id,name,data) VALUES(825,2,'Верёвка пеньковая',
'{"desc":"Крепкая верёвка","measurement":"length","unit_cost_copper":2,"unit_weight":0.2}');
INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(825,1,'native');`)
		if err != nil {
			t.Fatal(err)
		}
		_, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data = jsonb_set(data,'{values,items}',
'{"equipped":[],"sections":[{"id":"bag","name":"Сумка","slots":{"rope:one":0},
"items":[{"uid":"rope:one","item_id":825,"count":3,"params":{"length_ft":50,"custom":7},"override":{"opaque":"keep"}}]}]}'::jsonb)
WHERE uuid = $1`, documentTestCharacter)
		if err != nil {
			t.Fatal(err)
		}
	})
}

func TestComposeMapScreenPostgres(t *testing.T) {
	runComposeFixture(t, "map-screen-postgres.mjs", dndReleaseSheet)
}

func TestComposeDndConditionsPostgres(t *testing.T) {
	t.Run("legacy-effect", func(t *testing.T) {
		sheet := dndReleaseSheet
		sheet.document = `{"values":{"name":"Аделина","hp":{"current":21,"max":29}}}`
		runSeededComposeFixture(t, "legacy-effect-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
			_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(15,'Эффекты',1,'[]');
INSERT INTO dndshare.item(id,type_id,name,data) VALUES(801,15,'След печати','{"stacking":"multiple"}');
INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(801,1,'native');`)
			if err != nil {
				t.Fatal(err)
			}
			_, err = f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET data = jsonb_set(data, '{values,states}',
  '[{"effect_id":801,"source":{"label":"Из первого источника"}},{"effect_id":801,"source":{"label":"Из второго источника"}}]'::jsonb)
WHERE uuid = $1`, documentTestCharacter)
			if err != nil {
				t.Fatal(err)
			}
		})
	})
	for _, edition := range []string{"2014", "2024"} {
		t.Run(edition, func(t *testing.T) {
			sheet := dndReleaseSheet
			sheet.name = edition
			sheet.document = `{"values":{"name":"Аделина","hp":{"current":21,"max":29},
"speed":{"base":30},"exhaustion":{"level":2,"max":8,"effects":["Личное описание"],"note":"Из черновика"},"inspiration":"1"}}`
			runSeededComposeFixture(t, "dnd-conditions-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
				if edition == "2014" {
					return
				}
				if _, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.source_version(id,source_id,version) VALUES(4,1,'2024')`); err != nil {
					t.Fatal(err)
				}
				_, err := f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET source_version_id=4 WHERE uuid=$1`, documentTestCharacter)
				if err != nil {
					t.Fatal(err)
				}
			})
		})
	}
}

func TestComposeRosterVitalsPostgres(t *testing.T) {
	sheet := dndReleaseSheet
	sheet.document = `{"values":{"name":"Аделина","hp":{"current":21,"temp":2,"max":{"base":24,"bonuses":[{"name":"Личный амулет","value":5}]}},
	"notes":"Личная записка","states":[]}}`
	runSeededComposeFixture(t, "roster-vitals-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(15,'Эффекты',1,'[]');
INSERT INTO dndshare.item(id,type_id,name,data) VALUES(801,15,'Ледяная скованность','{"level":1,"stacking":"multiple","polarity":"negative"}');
INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(801,1,'native');`)
		if err != nil {
			t.Fatal(err)
		}
	}, "peer")
}

func TestComposeDisplayControlsPostgres(t *testing.T) {
	runComposeFixture(t, "display-controls-postgres.mjs", dndReleaseSheet)
}

func TestComposeDisplayLinksPostgres(t *testing.T) {
	runComposeFixture(t, "display-links-postgres.mjs", dndReleaseSheet)
}

func TestComposeDisplayMaterialsPostgres(t *testing.T) {
	runSeededComposeFixture(t, "display-materials-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.storage_image(id,user_id,key,url,type)
SELECT fixture.id,u.id,fixture.key,'https://storage.yandexcloud.net/dndshare/fixtures/'||fixture.key,fixture.type
FROM dndshare.users u CROSS JOIN (VALUES
    (701,'display-real-image.png','image'),(702,'display-real-video.webm','video')
) fixture(id,key,type) WHERE u.login='release-guest'`)
		if err != nil {
			t.Fatal(err)
		}
	})
}

func TestComposeDisplayPostgres(t *testing.T) {
	runComposeFixture(t, "display-postgres.mjs", dndReleaseSheet, "peer")
}

func TestComposeRoundPostgres(t *testing.T) {
	f := runComposeFixture(t, "round-postgres.mjs", dndReleaseSheet, "peer")
	var statuses string
	if err := f.pool.QueryRow(t.Context(), `SELECT string_agg(status,',' ORDER BY event_id) FROM dndshare.session_interaction WHERE kind='rps_challenge'`).Scan(&statuses); err != nil || statuses != "completed,completed,declined,cancelled" {
		t.Fatalf("unexpected rounds %q: %v", statuses, err)
	}
}

func TestComposeChatPostgres(t *testing.T) {
	for _, sheet := range composeReleaseSystems() {
		t.Run(sheet.name, func(t *testing.T) {
			seed := func(t *testing.T, f authHTTPFixture) {
				if sheet.name == "dnd" {
					return
				}
				// Use the system's real name and document shape for the second player.
				_, err := f.pool.Exec(t.Context(), `UPDATE dndshare."char" c SET data=jsonb_set($1::jsonb,$2::text[],to_jsonb(u.login))
                    FROM dndshare.users u WHERE u.id=c.user_id AND u.login IN ('release-peer','release-observer')`, sheet.document, sheet.field)
				if err != nil {
					t.Fatal(err)
				}
			}
			f := runSeededComposeFixture(t, "chat-postgres.mjs", sheet, seed, "peer", "observer")
			var count int
			if err := f.pool.QueryRow(t.Context(), `SELECT count(*) FROM dndshare.session_interaction WHERE kind='chat_message'`).Scan(&count); err != nil || count != 2 {
				t.Fatalf("expected exactly two chat messages, got %d: %v", count, err)
			}
		})
	}
}

func runComposeFixture(t *testing.T, script string, sheet releaseSheet, players ...string) authHTTPFixture {
	t.Helper()
	return runSeededComposeFixture(t, script, sheet, nil, players...)
}

func runSeededComposeFixture(t *testing.T, script string, sheet releaseSheet, seed func(*testing.T, authHTTPFixture), players ...string) authHTTPFixture {
	t.Helper()
	return runComposeWithStorage(t, script, sheet, seed, nil, players...)
}

func runComposeWithStorage(t *testing.T, script string, sheet releaseSheet, seed func(*testing.T, authHTTPFixture), media *storage.Service, players ...string) authHTTPFixture {
	t.Helper()
	site := composeFixtureSite(t, script)
	f := seedComposeSheetFixture(t, sheet, players...)
	if seed != nil {
		seed(t, f)
	}
	api := New(config.Config{SecureCookie: "false"}, f.store, media).Handler()
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if isAPIPath(r.URL.Path) {
			api.ServeHTTP(w, r)
			return
		}
		site.ServeHTTP(w, r)
	}))
	defer server.Close()
	cmd := exec.CommandContext(t.Context(), "node", filepath.Join("../../compose/scripts", script), server.URL, documentTestCharacter, sheet.name)
	// The browser needs the loopback origin, not the database connection.
	cmd.Env = append(os.Environ(), "DNDSHARE_TEST_DSN=", "DATABASE_URL=")
	if output, err := cmd.CombinedOutput(); err != nil {
		t.Fatalf("Compose / PostgreSQL: %v\n%s", err, output)
	} else {
		t.Log(string(output))
	}
	return f
}

func seedComposeSheetFixture(t *testing.T, sheet releaseSheet, players ...string) authHTTPFixture {
	t.Helper()
	f := newAuthHTTPFixture(t)
	if sheet.edition != 1 {
		if _, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.source(id,name) VALUES($1,$2)`, sheet.edition, sheet.system); err != nil {
			t.Fatal(err)
		}
		if _, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.source_version(id,source_id,version) VALUES($1,$1,$2)`, sheet.edition, sheet.version); err != nil {
			t.Fatal(err)
		}
	}
	names := append([]string{"owner", "guest"}, players...)
	for _, name := range names {
		client := authClient(t)
		f.request(client, "POST", "/api/user/registration", fmt.Sprintf(`{"login":"release-%s","password":"local-%s-pass"}`, name, name), 200)
		f.request(client, "PUT", "/api/account/tutorials", fmt.Sprintf(`{"flowId":"character","sourceKey":"edition:%d","device":"mobile","revision":59,"status":"completed"}`, sheet.edition), 204)
	}
	if _, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES (1,$1)`, sheet.template); err != nil {
		t.Fatal(err)
	}
	_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare."char"(uuid,user_id,template_id,source_version_id,data,public_visible)
        SELECT $1,id,1,$2,$3::jsonb,false FROM dndshare.users WHERE login='release-owner'`, documentTestCharacter, sheet.edition, sheet.document)
	if err != nil {
		t.Fatal(err)
	}
	for _, name := range players {
		if _, err = f.pool.Exec(t.Context(), `INSERT INTO dndshare."char"(user_id,template_id,source_version_id,data,public_visible)
        SELECT id,1,$3,jsonb_build_object('values',jsonb_build_object('name',$1::text)),false FROM dndshare.users WHERE login=$2`, name, "release-"+name, sheet.edition); err != nil {
			t.Fatal(err)
		}
	}
	return f
}

func checkReleaseField(t *testing.T, f authHTTPFixture, sheet releaseSheet, expected string) {
	t.Helper()
	var persisted string
	if err := f.pool.QueryRow(t.Context(), `SELECT data #>> $2::text[] FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter, sheet.field).Scan(&persisted); err != nil || persisted != expected {
		t.Fatalf("unexpected persisted field %v = %q: %v", sheet.field, persisted, err)
	}
}

func composeFixtureSite(t *testing.T, script string) http.Handler {
	t.Helper()
	if isComposeDevelopmentTest(t) {
		return composeDevelopmentSite(t)
	}
	root := os.Getenv("DND_COMPOSE_RELEASE")
	if root == "" {
		t.Skip("requires a staged Compose release")
	}
	if !filepath.IsAbs(root) || filepath.Base(filepath.Dir(filepath.Dir(root))) != "web-switch" {
		t.Fatal("expected absolute web-switch release path")
	}
	assets := os.DirFS(root)
	mode := filepath.Base(root)
	host := "dndshare.ru"
	switch mode {
	case "split":
		host = "new.dndshare.ru"
	case "primary", "standalone":
		if script == "handoff-postgres.mjs" || script == "mixed-party-postgres.mjs" {
			t.Fatal("testing both web clients requires a staged split site")
		}
	default:
		t.Fatal("unknown Compose release mode", mode)
	}
	if !fileExists(assets, "compose.html") || !fileExists(assets, "dnd-worker.js") ||
		fileExists(assets, "index.html") != (mode == "split") ||
		fileExists(assets, "legacy.html") != (mode == "primary") {
		t.Fatal("unexpected site inventory for", mode)
	}
	t.Log("serving", mode, "as", host)
	site := newSPAHandler(assets, nil)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		r.Host = host
		site.ServeHTTP(w, r)
	})
}
