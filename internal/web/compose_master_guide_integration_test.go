package web

import "testing"

func TestComposeMasterGuidePostgres(t *testing.T) {
	runComposeFixture(t, "master-guide-postgres.mjs", dndReleaseSheet)
}
