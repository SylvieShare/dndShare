package web

import "testing"

func TestComposePriorCommandPostgres(t *testing.T) {
	for _, scenario := range []string{"command", "command-receipt"} {
		t.Run(scenario, func(t *testing.T) {
			sheet := dndReleaseSheet
			sheet.name = scenario
			sheet.document = `{"values":{"name":"Аделина","hp":{"current":21,"temp":2,"max":{"base":29,"bonuses":[]}}}}`
			f := runSeededComposeFixture(t, "handoff-postgres.mjs", sheet, func(t *testing.T, f authHTTPFixture) {
				if _, err := f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET public_visible=true WHERE uuid=$1`, documentTestCharacter); err != nil {
					t.Fatal(err)
				}
			})
			var ok bool
			err := f.pool.QueryRow(t.Context(), `SELECT c.data#>>'{values,hp,current}'='25'
                AND (SELECT count(*)=1 AND bool_and(u.login='release-guest')
                  FROM dndshare.character_change cc JOIN dndshare.users u ON u.id=cc.author_user_id WHERE cc.char_id=c.id)
                FROM dndshare."char" c WHERE c.uuid=$1`, documentTestCharacter).Scan(&ok)
			if err != nil || !ok {
				t.Fatalf("expected exactly one heal by the GM: %v", err)
			}
		})
	}
}
