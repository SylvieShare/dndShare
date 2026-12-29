package web

import "testing"

func TestComposeAdminPostgres(t *testing.T) {
	f := runSeededComposeFixture(t, "admin-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.role(name) VALUES ('ADMIN'),('ERROR_REPORT_REVIEWER'),('HANDBOOK_ADMIN') ON CONFLICT DO NOTHING;
  INSERT INTO dndshare.users_role(user_id,role_id)
  SELECT u.id,r.id FROM dndshare.users u CROSS JOIN dndshare.role r
  WHERE u.login IN ('release-owner','release-guest') AND r.name='ADMIN'`)
		if err != nil {
			t.Fatal(err)
		}
	}, "peer")
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT data=$2::jsonb AND
 (SELECT count(*)=1 AND bool_and(u.login='release-guest' AND r.name='ADMIN')
 FROM dndshare.users_role ur JOIN dndshare.users u ON ur.user_id=u.id JOIN dndshare.role r ON r.id=ur.role_id)
 FROM dndshare."char" WHERE uuid=$1`, documentTestCharacter, dndReleaseSheet.document).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("unexpected roles or private sheet after revocation: %v", err)
	}
}
