package web

import "testing"

func testComposeImpactEffects(t *testing.T) {
	runSeededComposeFixture(t, "impact-effects-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES
        (19,'Магические предметы',1,'[]'),(15,'Эффекты',1,'[]') ON CONFLICT DO NOTHING;
        INSERT INTO dndshare.item(id,type_id,name,data) VALUES
        (811,15,'Ожог','{"duration":{"kind":"rounds","value":2}}'),
        (812,15,'Метка жара','{"duration":{"kind":"rounds","value":3}}'),
        (813,19,'Печать огня','{"status_effects":[
          {"key":"light","effect":{"id":811},"title":"При активации","apply_on":"cast"},
          {"key":"burn","effect":{"id":811,"name":"Старое название"},"apply_on":"impact","condition":"Цель в огне"},
          {"key":"brand","effect":{"id":812},"apply_on":"any","condition":"Цель в огне"}]}');
        INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
        VALUES(811,1,'native'),(812,1,'native'),(813,1,'native');
        UPDATE dndshare."char" SET data='{"values":{"name":"Мирра","hp":{"current":25,"max":25},"lvl":{"level":4}}}'
        WHERE user_id=(SELECT id FROM dndshare.users WHERE login='release-peer')`)
		if err != nil {
			t.Fatal(err)
		}
	}, "peer")
}
