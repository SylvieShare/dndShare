package web

import "testing"

func checkPriorRedSeries(t *testing.T) {
	sheet := composeReleaseSystems()[1]
	sheet.document = `{"system":"cyberpunk-red","schemaVersion":1,"values":{
 "identity":{"handle":"Астра"},"stats":{"INT":6,"REF":8,"DEX":6,"TECH":8,"COOL":6,"WILL":6,"LUCK":6,"MOVE":6,"BODY":6,"EMP":6},
 "skills":[{"uid":"hg","key":"handgun","rank":6}],
 "roles":[{"key":"lawman","uid":"law","rank":4},{"key":"netrunner","uid":"net","rank":4},
 {"key":"medtech","uid":"doctor","rank":4,"choices":{"pharmaceuticals":1,"surgery":1,"cryosystem":2,"knownRecipes":["pharma-speedheal"]}}],
 "health":{"current":40,"deathSavePenalty":0},"luck":{"current":6},"humanity":{"current":60},"economy":{"cashEb":500},
 "inventory":{"spaces":[],"entries":[{"uid":"gun","key":"weapon-heavy-pistol","count":1,"equipped":true,"loaded":2}]},
 "cyberware":{"installations":[]},"netrunning":{"connected":true,"nodes":[{"uid":"ice","key":"ice-hellhound","rez":20}]}}}`
	f := runSeededComposeFixture(t, "prior-red-series.mjs", sheet, seedComposeRedRoom)
	var valid bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,luck,current}'='5'
 AND data#>>'{values,inventory,entries,0,loaded}'='1'
 AND data#>>'{values,inventory,entries,0,lastAttack,damageResolved}'='true'
 AND data#>>'{values,economy,cashEb}'='300'
 AND data#>>'{values,netrunning,nodes,0,attackedThisTurn}'='true'
 AND jsonb_array_length(data#>'{values,health,injuries}')=1
 AND data#>>'{values,health,deathSavePenalty}'='1'
 AND (SELECT count(*)=11 AND count(DISTINCT mutation_id)=11 FROM dndshare.character_change WHERE char_id=c.id)
 AND (SELECT count(*)=10 AND count(DISTINCT client_action_id)=10 FROM dndshare.session_event WHERE session_id=10)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&valid)
	if err != nil || !valid {
		t.Fatalf("expected 11 receipts, 10 shared events and each resource charged once: %v", err)
	}
}
