package web

import "testing"

func TestComposeAtlasPostgres(t *testing.T) {
	f := runSeededComposeFixture(t, "atlas-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code)
VALUES(11,'64000000-0000-4000-8000-000000000010',(SELECT id FROM dndshare.users WHERE login='release-guest'),
 'Берег',1,1,'ATLAS-HTTP');
INSERT INTO dndshare.session_participant(session_id,char_id,user_id,sort_order)
SELECT 11,id,user_id,1 FROM dndshare."char" WHERE uuid=$1;
INSERT INTO dndshare.storage_image(id,user_id,key,url,type)
SELECT 711,id,'atlas-fixture-local.png','/api/atlas-fixture-local.png','image' FROM dndshare.users WHERE login='release-guest';
INSERT INTO dndshare.session_global_map(id,session_id,name,image_id,is_current,routes)
VALUES('64000000-0000-4000-8000-000000000011',11,'Берег',711,true,
 '[{"id":"road","name":"Тропа","color":"#f6ba62","playerIds":[],"points":[
   {"id":"port","x":0.24,"y":0.32,"name":"Порт","note":"Со стороны реки"},
   {"id":"bend","x":0.50,"y":0.37,"control":true},
   {"id":"tower","x":0.76,"y":0.68,"name":"Башня"},
   {"id":"return","refId":"port"}]}]'::jsonb);`, documentTestCharacter)
		if err != nil {
			t.Fatal(err)
		}
	})
	var correct bool
	err := f.pool.QueryRow(t.Context(), `
SELECT revision=7
 AND routes#>>'{0,points,0,note}'='У причала'
 AND routes#>>'{0,points,1,control}'='true'
 AND routes#>>'{0,points,3,refId}'='port'
 FROM dndshare.session_global_map WHERE session_id=11`).Scan(&correct)
	if err != nil || !correct {
		t.Fatalf("expected six confirmed edits with the stop, bend and visit intact: %v", err)
	}
}
