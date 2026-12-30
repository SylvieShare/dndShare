package web

import "testing"

func TestComposeRedRolePostgres(t *testing.T) {
	sheet := composeReleaseSystems()[1]
	sheet.document = `{"system":"cyberpunk-red","schemaVersion":1,"values":{
 "identity":{"handle":"Астра"},"stats":{"INT":6,"REF":8,"DEX":6,"TECH":8,"COOL":6,"WILL":6,"LUCK":6,"MOVE":6,"BODY":6,"EMP":6},
 "skills":[],"roles":[{"key":"medtech","uid":"doctor","rank":4,"choices":{"pharmaceuticals":1,"surgery":1,"cryosystem":2,"knownRecipes":["pharma-speedheal"]}}],
 "health":{"current":40},"luck":{"current":6},"humanity":{"current":60},"economy":{"cashEb":500},
 "inventory":{"spaces":[],"entries":[]},"cyberware":{"installations":[]},"netrunning":{}}}`
	f := runSeededComposeFixture(t, "red-role-postgres.mjs", sheet, seedComposeRedRoom)
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,economy,cashEb}'='100'
 AND data#>>'{values,inventory,entries,0,key}'='pharma-speedheal'
 AND data#>>'{values,inventory,entries,0,count}'='3'
 AND jsonb_array_length(data#>'{values,inventory,entries}')=1
 AND (SELECT count(*)=2 AND count(DISTINCT client_action_id)=2 FROM dndshare.session_event WHERE session_id=10)
 AND (SELECT count(*)=2 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected one successful and one failed batch after retry: %v", err)
	}
}

func TestComposeRedChecksPostgres(t *testing.T) {
	sheet := composeReleaseSystems()[1]
	sheet.document = `{"system":"cyberpunk-red","schemaVersion":1,"values":{
 "identity":{"handle":"Астра"},"stats":{"INT":6,"REF":8,"DEX":6,"TECH":6,"COOL":6,"WILL":6,"LUCK":6,"MOVE":6,"BODY":6,"EMP":6},
 "skills":[],"roles":[{"key":"lawman","uid":"law","rank":10},{"key":"media","uid":"media","rank":10},{"key":"rockerboy","uid":"rock","rank":4}],
 "health":{"current":40},"luck":{"current":6},"humanity":{"current":60},"economy":{"cashEb":500},
 "inventory":{"spaces":[],"entries":[]},"cyberware":{"installations":[]},"netrunning":{}}}`
	t.Run("prior-roll", func(t *testing.T) {
		f := runSeededComposeFixture(t, "prior-red-postgres.mjs", sheet, seedComposeRedRoom)
		var valid bool
		err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,luck,current}'='5'
 AND (SELECT count(*)=1 FROM dndshare.session_event WHERE session_id=10)
 AND (SELECT count(*)=1 AND bool_and(mutation_id::text=(SELECT client_action_id::text FROM dndshare.session_event WHERE session_id=10))
 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&valid)
		if err != nil || !valid {
			t.Fatalf("expected one recovered RED command, one event and one luck spent: %v", err)
		}
	})
	t.Run("prior-series", checkPriorRedSeries)
	t.Run("rolls", func(t *testing.T) { checkComposeRedChecks(t, sheet) })
}

func checkComposeRedChecks(t *testing.T, sheet releaseSheet) {
	t.Helper()
	f := runSeededComposeFixture(t, "red-checks-postgres.mjs", sheet, seedComposeRedRoom)
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,health,current}'='40'
 AND data#>>'{values,luck,current}'='5'
 AND jsonb_array_length(data#>'{values,health,injuries}')=2
 AND (SELECT count(*)=5 AND count(DISTINCT client_action_id)=5 FROM dndshare.session_event WHERE session_id=10)
 AND (SELECT count(*)=5 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected three role rolls, one spent luck and two injuries: %v", err)
	}
}

func TestComposeRedRecordsPostgres(t *testing.T) {
	sheet := composeReleaseSystems()[1]
	sheet.document = `{"system":"cyberpunk-red","schemaVersion":1,"values":{
 "identity":{"handle":"Астра"},"stats":{"INT":6,"REF":8,"DEX":6,"TECH":6,"COOL":6,"WILL":6,"LUCK":6,"MOVE":6,"BODY":6,"EMP":6},
 "skills":[],"roles":[{"key":"exec","uid":"specialist","rank":4,"choices":{},"extension":42}],
 "health":{"current":40},"luck":{"current":6},"humanity":{"current":60},"economy":{"cashEb":500},
 "inventory":{"spaces":[],"entries":[]},"cyberware":{"installations":[]},"netrunning":{}}}`
	f := runSeededComposeFixture(t, "red-records-postgres.mjs", sheet, seedComposeRedRoom)
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,roles,0,notes}'='Keep <record>'
 AND data#>>'{values,roles,0,extension}'='42'
 AND (SELECT count(*)=0 FROM dndshare.session_event WHERE session_id=10)
 AND (SELECT count(*)=2 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected exactly two approved edits and no event: %v", err)
	}
}
