package web

import "testing"

func composeResourceSheet() releaseSheet {
	sheet := dndReleaseSheet
	sheet.document = `{"values":{"name":"Вега","hp":{"current":4,"temp":2,"max":{"base":29,"bonuses":[]},"hitDice":[{"die":"d8","total":4,"used":1}]},
 "resources":[{"title":"Печати","value":1,"total":4,"short_rest":true,"long_rest":false,"color_point":"#38bdf8"}],
 "spells":{"slot_pools":{"short_rest":[{"level":2,"total":2,"used":1}],"long_rest":[{"level":1,"total":4,"used":1}]}}}}`
	return sheet
}

func TestComposeResourcesPostgres(t *testing.T) {
	f := runComposeFixture(t, "resources-postgres.mjs", composeResourceSheet(), "peer")
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,resources,0,value}'='1'
 AND data#>>'{values,hp,hitDice,0,used}'='2'
 AND data#>>'{values,spells,slot_pools,short_rest,0,used}'='0'
 AND data#>>'{values,spells,slot_pools,long_rest,0,used}'='1'
 AND (SELECT count(*)=4 AND count(DISTINCT client_action_id)=4 FROM dndshare.session_event
 WHERE actor_char_id=c.id AND event_type IN ('resource_used','spell_slot_changed','rest_completed'))
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("invalid sheet or duplicate resource event: %v", err)
	}
}

func TestComposeRestDicePostgres(t *testing.T) {
	f := runComposeFixture(t, "rest-dice-postgres.mjs", composeResourceSheet(), "peer")
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,hp,hitDice,0,used}'='2'
 AND data#>'{values,hp,short_rest_progress}' IS NULL
 AND data#>>'{values,spells,slot_pools,short_rest,0,used}'='0'
 AND data#>>'{values,spells,slot_pools,long_rest,0,used}'='1'
 AND data#>>'{values,resources,0,value}'='4'
 AND (SELECT count(*)=2 FROM dndshare.character_change WHERE char_id=c.id)
 AND (SELECT count(*)=3 AND count(DISTINCT client_action_id)=3 FROM dndshare.session_event
 WHERE actor_char_id=c.id AND event_type IN ('dice_roll','spell_slot_changed','rest_completed'))
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("invalid hit die receipt, recovery or duplicate write: %v", err)
	}
}

func TestComposeResourceRacePostgres(t *testing.T) {
	f := runComposeFixture(t, "resource-race-postgres.mjs", composeResourceSheet(), "peer")
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,resources,0,value}'='2'
 AND (SELECT count(*)=1 FROM dndshare.session_event WHERE actor_char_id=c.id AND event_type='resource_used')
 AND (SELECT count(*)=2 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("expected two confirmed edits, one event and two charges: %v", err)
	}
}
