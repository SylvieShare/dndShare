package store

import (
	"dndshare/internal/testdb"
	"errors"
	"testing"
	"time"
)

func TestConditionalEditsPostgres(t *testing.T) {
	ctx := t.Context()
	pool := testdb.Pool(t)
	if err := applySchema(ctx, pool); err != nil {
		t.Fatal(err)
	}
	s := &Store{pool: pool}
	must := func(err error) {
		t.Helper()
		if err != nil {
			t.Fatal(err)
		}
	}
	stale := func(err error) {
		t.Helper()
		if !errors.Is(err, ErrEditConflict) {
			t.Fatalf("expected conflict, got %v", err)
		}
	}
	_, err := pool.Exec(ctx, `INSERT INTO dndshare.source(id,name) OVERRIDING SYSTEM VALUE VALUES(1,'DND5e');
 INSERT INTO dndshare.source_version(id,source_id,version) OVERRIDING SYSTEM VALUE VALUES(1,1,'2014');
 INSERT INTO dndshare.users(id,login,password) VALUES(101,'editor-test','test');
 INSERT INTO dndshare.session(id,owner_user_id,name,system_id,source_version_id,invite_code) VALUES(1,101,'World',1,1,'testcode');
 INSERT INTO dndshare.content_source(id,source_id,name,code,kind,native_source_version_id) OVERRIDING SYSTEM VALUE VALUES(3,1,'Book','PHB','core',1);
 INSERT INTO dndshare.item_type(id,name,source_id,fields) OVERRIDING SYSTEM VALUE VALUES(999,'Entry',1,'[]');
 INSERT INTO dndshare.item(id,name,type_id,data,user_id,custom_source_id) VALUES(9001,'Original',999,'{}',NULL,NULL);
 INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(9001,1,'native');`)
	must(err)
	world := func() SessionWorld { w, err := s.GetSessionWorld(ctx, 1); must(err); return w }
	loc, err := s.CreateSessionLocation(ctx, 1, SessionLocationMutation{Name: "Old", Kind: "other"})
	must(err)
	npc, err := s.CreateSessionNPC(ctx, 1, SessionNPCMutation{Name: "NPC", Color: "#7c5cff"})
	must(err)
	quest, err := s.CreateSessionQuest(ctx, 1, SessionQuestMutation{Name: "Quest", Status: "planned"})
	must(err)
	content := "note"
	mat, err := s.CreateSessionMaterial(ctx, 1, "text", "Text", nil, &content, nil, nil, nil)
	must(err)
	first := world()
	version := first.Locations[0].EditVersion
	if version == "" || mat.EditVersion == "" {
		t.Fatal("no version")
	}
	done := make(chan error, 2)
	for _, name := range []string{"First", "Second"} {
		go func() {
			done <- s.UpdateSessionLocation(ctx, 1, loc, SessionLocationMutation{Name: name, Kind: "other"}, version)
		}()
	}
	a, b := <-done, <-done
	if a != nil {
		a, b = b, a
	}
	must(a)
	stale(b)
	stale(s.DeleteSessionLocation(ctx, 1, loc, version))
	// An edit to the NPC also changes the quest's reverse edge without touching its row.
	must(s.UpdateSessionNPC(ctx, 1, npc, SessionNPCMutation{Name: "A", Color: "#7c5cff", Relations: []SessionEntityRelation{{Type: SessionEntityQuest, ID: quest}}}, first.NPCs[0].EditVersion))
	stale(s.UpdateSessionQuest(ctx, 1, quest, SessionQuestMutation{Name: "Lost", Status: "planned"}, first.Quests[0].EditVersion))
	stale(s.DeleteSessionNPC(ctx, 1, npc, first.NPCs[0].EditVersion))
	latest := world().Quests[0]
	if len(latest.Relations) != 1 || latest.Name != "Quest" {
		t.Fatal(latest)
	}
	must(s.UpdateSessionQuest(ctx, 1, quest, SessionQuestMutation{Name: "Changed", Status: "planned", Relations: latest.Relations}, latest.EditVersion))
	stale(s.DeleteSessionQuest(ctx, 1, quest, latest.EditVersion))
	must(s.UpdateSessionMaterial(ctx, 1, mat.ID, "text", "Updated", nil, &content, nil, nil, nil, mat.EditVersion))
	stale(s.DeleteSessionMaterial(ctx, 1, mat.ID, mat.EditVersion))
	if err := s.DeleteSessionMaterial(ctx, 2, mat.ID, ""); !errors.Is(err, ErrNotFound) {
		t.Fatal(err)
	}
	// The fields and the edition sources are a single transaction.
	var stamp time.Time
	read := func() string {
		var name string
		must(pool.QueryRow(ctx, "SELECT name,changed_at FROM dndshare.item WHERE id=9001").Scan(&name, &stamp))
		return name
	}
	read()
	original := stamp
	save := func(title string, ids []int64, expected time.Time) error {
		return s.UpdateItemChecked(ctx, 9001, 101, true, title, nil, nil, ItemMetadataPatch{}, &ids, &expected)
	}
	if err := save("Rollback", []int64{3, 9999}, original); err == nil {
		t.Fatal("invalid source accepted")
	}
	if read() != "Original" || !stamp.Equal(original) {
		t.Fatal("partial save")
	}
	must(save("Accepted", []int64{3}, original))
	stale(save("Stale", nil, original))
	_, err = s.DeleteItemChecked(ctx, 9001, 101, true, &original)
	stale(err)
	_, err = s.DeleteItemChecked(ctx, 9001, 101, false, &original)
	if !errors.Is(err, ErrNotFound) {
		t.Fatalf("access check: %v", err)
	}
	if read() != "Accepted" {
		t.Fatal("lost update")
	}
	var count int
	must(pool.QueryRow(ctx, "SELECT count(*) FROM dndshare.item_content_source WHERE item_id=9001 AND content_source_id=3").Scan(&count))
	if count != 1 {
		t.Fatal("source lost")
	}
	_, err = s.DeleteItemChecked(ctx, 9001, 101, true, &stamp)
	must(err)
}
