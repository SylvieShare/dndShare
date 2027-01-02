package web

import (
	"dndshare/internal/cyberpunkred"
	"testing"
)

func TestComposeRedWeaponPostgres(t *testing.T) {
	sheet := composeReleaseSystems()[1]
	sheet.document = `{"system":"cyberpunk-red","schemaVersion":1,"values":{
 "identity":{"handle":"Астра"},"stats":{"INT":6,"REF":8,"DEX":6,"TECH":6,"COOL":6,"WILL":6,"LUCK":6,"MOVE":6,"BODY":6,"EMP":6},
 "skills":[{"uid":"auto","key":"autofire","rank":6}],"roles":[{"key":"solo","uid":"pilot","rank":4,"choices":{}}],
 "health":{"current":40},"luck":{"current":6},"humanity":{"current":60},
 "inventory":{"spaces":[],"entries":[
 {"uid":"gun","key":"weapon-assault-rifle","count":1,"equipped":true,"loaded":4,"ammoUid":"basic"},
 {"uid":"basic","key":"ammo-rifle-basic","count":6},{"uid":"ap","key":"ammo-rifle-armor-piercing","count":30}]},
 "cyberware":{"installations":[]},"netrunning":{},"lifepath":{"general":{"culture":"Север"}}}}`
	f := runSeededComposeFixture(t, "red-weapon-postgres.mjs", sheet, seedComposeRedRoom)
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,inventory,entries,0,loaded}'='15'
 AND data#>>'{values,inventory,entries,0,lastAttack,damageResolved}'='true'
 AND data#>>'{values,inventory,entries,1,count}'='10' AND data#>>'{values,inventory,entries,2,count}'='5'
 AND (SELECT count(*)=2 FROM dndshare.session_event WHERE session_id=10)
 AND (SELECT count(*)=3 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("expected one reload, one burst and one damage receipt: %v", err)
	}
}

func TestComposeRedAmmoPostgres(t *testing.T) {
	sheet := composeReleaseSystems()[1]
	sheet.document = `{"system":"cyberpunk-red","schemaVersion":1,"values":{
 "identity":{"handle":"Астра"},"stats":{"INT":6,"REF":8,"DEX":8,"TECH":6,"COOL":6,"WILL":6,"LUCK":6,"MOVE":6,"BODY":6,"EMP":6},
 "skills":[{"uid":"bow-skill","key":"archery","rank":8}],"roles":[],
 "health":{"current":40},"luck":{"current":6},"humanity":{"current":60},
 "inventory":{"spaces":[],"entries":[
 {"uid":"bow","key":"weapon-bow","count":1,"equipped":true,"loaded":1,"ammoUid":"basic"},
 {"uid":"basic","key":"ammo-arrow-basic","count":2},{"uid":"special","key":"ammo-arrow-sleep","count":3}]},
 "cyberware":{"installations":[]},"netrunning":{}}}`
	f := runSeededComposeFixture(t, "red-ammo-postgres.mjs", sheet, seedComposeRedRoom)
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,health,current}'='40'
 AND data#>>'{values,inventory,entries,0,loaded}'='0'
 AND data#>>'{values,inventory,entries,0,lastAttack,ammoKey}'='ammo-arrow-sleep'
 AND data#>>'{values,inventory,entries,0,lastAttack,damageResolved}'='true'
 AND data#>>'{values,inventory,entries,1,count}'='3' AND data#>>'{values,inventory,entries,2,count}'='2'
 AND (SELECT count(*)=2 FROM dndshare.session_event WHERE session_id=10)
 AND (SELECT count(*)=1 FROM dndshare.session_event WHERE session_id=10
      AND data#>>'{red,total}'='0' AND length(data#>>'{red,effect}')>0 AND NOT (data?'impacts'))
 AND (SELECT count(*)=3 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("expected one reload, one attack and one manual effect receipt without an HP impact: %v", err)
	}
}

func seedComposeRedRoom(t *testing.T, f authHTTPFixture) {
	ctx := t.Context()
	installed, err := f.store.InstallRedCatalogue(ctx, cyberpunkred.CoreHash(), true)
	if err != nil {
		t.Fatal(err)
	}
	_, err = f.pool.Exec(ctx, `INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code)
 VALUES(10,'62000000-0000-4000-8000-000000000010',(SELECT id FROM dndshare.users WHERE login='release-guest'),'RED',$1,$2,'RED-HTTP')`, installed.SourceID, installed.VersionID)
	if err != nil {
		t.Fatal(err)
	}
	_, err = f.pool.Exec(ctx, `INSERT INTO dndshare.session_participant(session_id,char_id,user_id,sort_order) SELECT 10,id,user_id,1 FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter)
	if err != nil {
		t.Fatal(err)
	}
}

func TestComposeRedImpactPostgres(t *testing.T) {
	sheet := composeReleaseSystems()[1]
	sheet.document = `{"system":"cyberpunk-red","schemaVersion":1,"values":{
 "identity":{"handle":"Астра"},"stats":{"INT":6,"REF":8,"DEX":6,"TECH":6,"COOL":6,"WILL":6,"LUCK":6,"MOVE":6,"BODY":6,"EMP":6},
 "skills":[{"uid":"gun","key":"handgun","rank":6}],"roles":[{"key":"solo","uid":"pilot","rank":4,"choices":{}}],
 "health":{"current":40,"stabilized":true},"luck":{"current":6},"humanity":{"current":60},
 "inventory":{"spaces":[],"entries":[
 {"uid":"air","key":"weapon-air-pistol","count":1,"equipped":true,"loaded":1,"ammoUid":"acid"},
 {"uid":"acid","key":"ammo-paintball-acid","count":0},
 {"uid":"jacket","key":"armor-light-armorjack-body","count":1,"equipped":true}]},
 "cyberware":{"installations":[{"uid":"skin","key":"cyberware-skin-weave"}]},"netrunning":{}}}`
	f := runSeededComposeFixture(t, "red-impact-postgres.mjs", sheet, seedComposeRedRoom)
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT data#>>'{values,health,current}'='40'
 AND data#>>'{values,health,stabilized}'='true'
 AND data#>>'{values,inventory,entries,2,ablation,body}'='1'
 AND data#>>'{values,cyberware,installations,0,ablation,body}'='1'
 AND (SELECT count(*)=2 FROM dndshare.session_event WHERE session_id=10)
 AND (SELECT count(*)=3 FROM dndshare.character_change WHERE char_id=c.id)
 FROM dndshare."char" c WHERE uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("expected one acid impact on both layers, without HP loss: %v", err)
	}
}
