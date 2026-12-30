package web

import "testing"

func TestComposeSnapshotsPostgres(t *testing.T) {
	f := runComposeFixture(t, "snapshots-postgres.mjs", dndReleaseSheet)
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT count(*)=1 AND bool_and(
   c.user_id=src.user_id AND c.template_id=src.template_id AND NOT c.public_visible AND
   src.data #>> '{values,person_origin}'='Капитан' AND src.data #>> '{values,notes}'='Другая вкладка' AND c.data #>> '{values,name}'='Аделина · снимок' AND
   NOT (c.data->'values' ? 'person_origin') AND c.source_version_id=src.source_version_id)
 FROM dndshare."char" c JOIN dndshare."char" src ON src.id=c.cloned_from_char_id
 WHERE src.uuid=$1`, documentTestCharacter).Scan(&ok)
	if err != nil || !ok {
		t.Fatalf("expected one private copy of the original sheet and both owner edits: %v", err)
	}
}
