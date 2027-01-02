package web

import (
	"bytes"
	"context"
	"dndshare/internal/battlemap"
	"dndshare/internal/config"
	"dndshare/internal/documentsync"
	"dndshare/internal/store"
	"dndshare/internal/testdb"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
)

const documentTestSession = "61000000-0000-4000-8000-000000000010"
const documentTestCharacter = "61000000-0000-4000-8000-000000000001"

func TestDocumentMutationsPostgres(t *testing.T) {
	pool := testdb.Pool(t)
	ctx := context.Background()
	dsn := pool.Config().ConnString()
	var err error
	exec := func(sql string) {
		t.Helper()
		if _, err := pool.Exec(ctx, sql); err != nil {
			t.Fatal(err)
		}
	}
	exec(`DROP SCHEMA IF EXISTS dndshare CASCADE`)
	defer exec(`DROP SCHEMA IF EXISTS dndshare CASCADE`)
	st, err := store.Open(ctx, dsn)
	if err != nil {
		t.Fatal(err)
	}
	defer st.Close()
	exec(`INSERT INTO dndshare.source(id,name) VALUES(1,'DND5e');
 INSERT INTO dndshare.source_version(id,source_id,version) VALUES(1,1,'2014');
 INSERT INTO dndshare.users(id,login,password,source_version_id) VALUES(1,'Owner','test',1),(2,'DM','test',1),(3,'Player','test',1);
 INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES(1,'DND5');
 INSERT INTO dndshare."char"(id,uuid,user_id,template_id,source_version_id,data,public_visible) VALUES
 (1,'61000000-0000-4000-8000-000000000001',1,1,1,'{"values":{"name":"Hero","hp":{"current":10}}}',true),
 (2,'61000000-0000-4000-8000-000000000002',3,1,1,'{"values":{"name":"Other","hp":{"current":20}}}',false);
 INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code) VALUES(10,'61000000-0000-4000-8000-000000000010',2,'Session',1,1,'DOC-TEST');
 INSERT INTO dndshare.session_participant(id,session_id,char_id,user_id,sort_order) VALUES(1,10,1,1,1),(2,10,2,3,2);`)
	server := New(config.Config{}, st, nil)
	mux := http.NewServeMux()
	server.routesCharacterMutations(mux)
	server.routesMapMutations(mux)
	server.routesEncounterMutations(mux)
	server.routesPublicEncounter(mux)
	server.routesSessionKarmicDice(mux)
	server.routesSessionSaves(mux)
	server.routesSessionImpacts(mux)
	mux.HandleFunc("POST /api/sessions/{uuid}/events", server.handleCreateSessionEvent)
	server.routesGlobalMaps(mux)
	server.routesSessionGraphBulk(mux)
	server.routesSessionSceneGraph(mux)
	mux.HandleFunc("POST /api/sessions/{uuid}/chapter-edges", server.handleCreateChapterEdge)
	mux.HandleFunc("PATCH /api/sessions/{uuid}/chapter-edges/{edgeId}", server.handleUpdateChapterEdge)
	mux.HandleFunc("DELETE /api/sessions/{uuid}/chapter-edges/{edgeId}", server.handleDeleteChapterEdge)
	server.routesSessionWorld(mux)
	server.routesSessionTimers(mux)
	server.routesSessionTimerSubtract(mux)
	server.routesSessionPresentation(mux)
	server.routesSessionOccurrences(mux)
	server.routesJournals(mux)
	server.routesItemTransfers(mux)
	server.routesMoneyTransfers(mux)
	mux.HandleFunc("GET /api/sessions/{uuid}", server.handleGetSession)
	mux.HandleFunc("GET /api/sessions/{a}/{b}", server.handleSessionTwoSegGET)
	mux.HandleFunc("POST /api/sessions/{uuid}/join", server.handleJoinSession)
	mux.HandleFunc("GET /api/char/{uuid}/sessions", server.handleGetCharSessions)
	request := func(user int64, method, path string, body string) *httptest.ResponseRecorder {
		t.Helper()
		r := httptest.NewRequest(method, path, strings.NewReader(body))
		if user > 0 {
			r = r.WithContext(context.WithValue(store.WithDocumentActor(r.Context(), user), userIDKey, user))
		}
		w := httptest.NewRecorder()
		mux.ServeHTTP(w, r)
		return w
	}
	mutation := `{"baseVersion":1,"mutationId":"62000000-0000-4000-8000-000000000001","patches":[{"op":"set","path":["values","hp","current"],"value":9}],"metadata":[{"events":[{"sessionUuid":"` + documentTestSession + `","type":"hp_changed","action":"HP: 9","data":{},"visibility":"public","clientActionId":"63000000-0000-4000-8000-000000000001"}]}]}`
	path := "/api/char/" + documentTestCharacter + "/data"
	first := request(1, "PATCH", path, mutation)
	if first.Code != 200 {
		t.Fatal(first.Code, first.Body.String())
	}
	duplicate := request(1, "PATCH", path, mutation)
	if duplicate.Code != 200 || !bytes.Equal(first.Body.Bytes(), duplicate.Body.Bytes()) {
		t.Fatal("receipt", duplicate.Code, duplicate.Body.String())
	}
	var count int
	if err := pool.QueryRow(ctx, `SELECT count(*) FROM dndshare.character_change`).Scan(&count); err != nil || count != 1 {
		t.Fatal("history duplicated", count, err)
	}
	if err := pool.QueryRow(ctx, `SELECT count(*) FROM dndshare.session_event`).Scan(&count); err != nil || count != 1 {
		t.Fatal("chronicle duplicated", count, err)
	}
	if w := request(1, "PATCH", path, strings.Replace(mutation, `"value":9`, `"value":8`, 1)); w.Code != 400 {
		t.Fatal("mutation reused", w.Code, w.Body.String())
	}
	if w := request(3, "PATCH", path, mutation); w.Code != 401 {
		t.Fatal("permission", w.Code, w.Body.String())
	}
	if w := request(1, "PATCH", path, strings.Replace(mutation, "62000000-0000-4000-8000-000000000001", "62000000-0000-4000-8000-000000000002", 1)); w.Code != 409 {
		t.Fatal("stale write", w.Code, w.Body.String())
	}
	changes := request(1, "GET", "/api/char/"+documentTestCharacter+"/changes?after=1", "")
	var update documentsync.Update
	if err := json.Unmarshal(changes.Body.Bytes(), &update); err != nil || update.Version != 2 || len(update.Patches) != 1 || len(update.Data) > 0 {
		t.Fatal("replay", changes.Code, changes.Body.String(), err)
	}
	secret := `{"baseVersion":2,"mutationId":"62000000-0000-4000-8000-000000000003","patches":[{"op":"set","path":["privateNote"],"value":"private-past-value"}]}`
	if w := request(1, "PATCH", path, secret); w.Code != 200 {
		t.Fatal(w.Code, w.Body.String())
	}
	remove := `{"baseVersion":3,"mutationId":"62000000-0000-4000-8000-000000000004","patches":[{"op":"remove","path":["privateNote"]}]}`
	if w := request(1, "PATCH", path, remove); w.Code != 200 {
		t.Fatal(w.Code, w.Body.String())
	}
	public := request(0, "GET", "/api/char/"+documentTestCharacter+"/changes?after=1", "")
	if public.Code != 200 || strings.Contains(public.Body.String(), "private-past-value") || !strings.Contains(public.Body.String(), `"data"`) {
		t.Fatal("public history leak", public.Code, public.Body.String())
	}
	if w := request(0, "GET", "/api/char/"+documentTestCharacter+"/history", ""); w.Code != 401 {
		t.Fatal("public history", w.Code)
	}
	if w := request(2, "GET", "/api/char/"+documentTestCharacter+"/history", ""); w.Code != 200 || !strings.Contains(w.Body.String(), "private-past-value") {
		t.Fatal("DM history", w.Code, w.Body.String())
	}
	t.Run("prior journal permissions", func(t *testing.T) {
		// Compose probes the writable history endpoint without loading any past values.
		probe := "/api/char/" + documentTestCharacter + "/history?before=1"
		for _, uid := range []int64{1, 2} {
			w := request(uid, "GET", probe, "")
			if w.Code != http.StatusOK || strings.TrimSpace(w.Body.String()) != `{"changes":[]}` {
				t.Fatal("owner or GM permission", uid, w.Code, w.Body.String())
			}
		}
		if w := request(3, "GET", probe, ""); w.Code != http.StatusUnauthorized {
			t.Fatal("public read access must not imply write access", w.Code)
		}
		for uid, role := range map[int64]string{2: "gm", 3: "player"} {
			w := request(uid, "GET", "/api/sessions/"+documentTestSession, "")
			var view sessionDetailResponse
			if w.Code != http.StatusOK || json.Unmarshal(w.Body.Bytes(), &view) != nil || view.MyRole != role || view.Session.UUID != documentTestSession {
				t.Fatal("session scope", uid, w.Code, view.MyRole, view.Session.UUID)
			}
		}
	})
	t.Run("authorized live roster", func(t *testing.T) { testDocumentLiveRoster(t, server) })
	t.Run("chronicle commit order", func(t *testing.T) {
		projection := sessionLiveProjection{}
		if _, err := projection.chronicle(ctx, server, 10, 2); err != nil {
			t.Fatal(err)
		}
		tx, err := pool.Begin(ctx)
		if err != nil {
			t.Fatal(err)
		}
		defer tx.Rollback(ctx)
		var lower int64
		if err = tx.QueryRow(ctx, `INSERT INTO dndshare.session_event(session_id,author_user_id,event_type,action,data,visibility) VALUES(10,2,'dice_roll','Delayed','{}','public') RETURNING id`).Scan(&lower); err != nil {
			t.Fatal(err)
		}
		exec(`INSERT INTO dndshare.session_event(session_id,author_user_id,event_type,action,data,visibility) VALUES(10,2,'dice_roll','Earlier commit','{}','public')`)
		first, err := projection.chronicle(ctx, server, 10, 2)
		if err != nil || len(first.Events) != 1 || first.Events[0].ID <= lower {
			t.Fatal("later cursor", first, err)
		}
		if err = tx.Commit(ctx); err != nil {
			t.Fatal(err)
		}
		late, err := projection.chronicle(ctx, server, 10, 2)
		if err != nil || len(late.Events) != 1 || late.Events[0].ID != lower {
			t.Fatal("late lower ID was lost", late, err)
		}
		duplicate, err := projection.chronicle(ctx, server, 10, 2)
		if err != nil || len(duplicate.Events) > 0 || len(duplicate.Updates) > 0 {
			t.Fatal("duplicate row", duplicate, err)
		}
	})

	t.Run("character metadata", func(t *testing.T) {
		exec(`INSERT INTO dndshare.source_version(id,source_id,version) VALUES(2,1,'2024')`)
		actor := store.WithDocumentActor(ctx, 1)
		changed, err := st.ChangeCharacterEdition(actor, 1, documentTestCharacter, 4, 2)
		if err != nil || changed.Version != 5 {
			t.Fatal("edition history", changed.Version, err)
		}
		icon, _, err := st.SetCharacterIconImage(actor, 1, 1, "test-icon", "/icon.png", "icon.png", "image/png", 100)
		if err != nil {
			t.Fatal(err)
		}
		detached, err := st.ClearCharacterIconImage(actor, 1, 1)
		if err != nil || detached == nil || *detached != icon {
			t.Fatal("icon history", detached, err)
		}
		w := request(1, "GET", "/api/char/"+documentTestCharacter+"/changes?after=4", "")
		var response documentsync.Update
		if err = json.Unmarshal(w.Body.Bytes(), &response); err != nil || w.Code != 200 || response.Version != 7 || len(response.Patches) != 0 || len(response.Data) > 0 {
			t.Fatal("metadata replay", w.Code, w.Body.String(), err)
		}
		history, err := st.CharacterHistory(ctx, 1, 0)
		if err != nil || len(history) != 6 || history[0].CreatedAt.IsZero() {
			t.Fatal("metadata records", len(history), err)
		}
	})

	t.Run("maps", func(t *testing.T) {
		doc := battlemap.Document{Version: 2, Kind: "tiles", Width: 10, Height: 10, Grid: battlemap.Grid{Visible: true}, Sun: battlemap.DefaultSun()}
		mapRecord, err := st.SaveBattleMap(ctx, 1, store.BattleMap{Name: "Map", Document: doc})
		if err != nil {
			t.Fatal(err)
		}
		packet := `{"baseVersion":1,"mutationId":"64000000-0000-4000-8000-000000000001","patches":[{"op":"set","path":["document","grid"],"value":{"visible":false}},{"op":"set","path":["name"],"value":"Changed"}]}`
		path := "/api/maps/" + mapRecord.ID
		result := request(1, "PATCH", path, packet)
		if result.Code != 200 {
			t.Fatal(result.Code, result.Body.String())
		}
		if w := request(1, "PATCH", path, packet); w.Code != 200 || w.Body.String() != result.Body.String() {
			t.Fatal("retry map", w.Code, w.Body.String())
		}
		saved, err := st.GetBattleMap(ctx, 1, mapRecord.ID)
		if err != nil || saved.Name != "Changed" || saved.Revision != 2 || saved.Document.Grid.Visible {
			t.Fatal("map state after retry", saved.Name, saved.Revision, saved.Document.Grid.Visible, err)
		}
		if w := request(3, "PATCH", path, packet); w.Code != 404 {
			t.Fatal("private map", w.Code, w.Body.String())
		}
		replay := request(1, "GET", path+"/changes?after=1", "")
		if replay.Code != 200 || !strings.Contains(replay.Body.String(), "Changed") || strings.Contains(replay.Body.String(), `"data"`) {
			t.Fatal("map replay", replay.Code, replay.Body.String())
		}
		documentUpdates = documentsync.New()
		fallback := request(1, "GET", path+"/changes?after=1", "")
		if fallback.Code != 200 || !strings.Contains(fallback.Body.String(), `"data"`) {
			t.Fatal("map snapshot", fallback.Code, fallback.Body.String())
		}
	})
	t.Run("large map rotation", func(t *testing.T) { testLargeMapMutation(t, st, request) })
	t.Run("session map", func(t *testing.T) {
		doc := battlemap.Document{Version: 2, Kind: "tiles", Width: 10, Height: 10, Sun: battlemap.DefaultSun()}
		source, err := st.SaveBattleMap(ctx, 2, store.BattleMap{Name: "Session source", Document: doc})
		if err != nil {
			t.Fatal(err)
		}
		current, err := st.AddSessionMap(ctx, 10, source)
		if err != nil {
			t.Fatal(err)
		}
		packet := `{"baseVersion":1,"mutationId":"66000000-0000-4000-8000-000000000001","patches":[{"op":"set","path":["name"],"value":"Session changed"}]}`
		path := "/api/sessions/" + documentTestSession + "/maps/" + current.ID
		if w := request(2, "PATCH", path, packet); w.Code != 200 {
			t.Fatal(w.Code, w.Body.String())
		}
		if w := request(2, "PATCH", path, packet); w.Code != 200 {
			t.Fatal("retry", w.Code, w.Body.String())
		}
		if w := request(1, "PATCH", path, packet); w.Code != 403 {
			t.Fatal("permission", w.Code, w.Body.String())
		}
	})
	t.Run("world map", func(t *testing.T) {
		exec(`INSERT INTO dndshare.storage_image(id,user_id,key,url,type) VALUES(100,2,'world','/world.png','image')`)
		current, err := st.CreateGlobalMap(ctx, 10, 2, 100, "World")
		if err != nil {
			t.Fatal(err)
		}
		packet := `{"baseVersion":1,"mutationId":"67000000-0000-4000-8000-000000000001","patches":[{"op":"set","path":["name"],"value":"World changed"}]}`
		path := "/api/sessions/" + documentTestSession + "/global-maps/" + current.ID
		if w := request(2, "PATCH", path, packet); w.Code != 200 {
			t.Fatal(w.Code, w.Body.String())
		}
		if w := request(2, "PATCH", path, packet); w.Code != 200 {
			t.Fatal("retry", w.Code, w.Body.String())
		}
		if w := request(1, "PATCH", path, packet); w.Code != 403 {
			t.Fatal("permission", w.Code, w.Body.String())
		}
	})

	t.Run("timer_visibility", func(t *testing.T) { checkTimerVisibility(t, request, exec) })
	t.Run("world_images", func(t *testing.T) { checkWorldImages(t, server, request, exec) })
	t.Run("presentation_privacy", func(t *testing.T) { checkPresentationPrivacy(t, request, exec) })
	t.Run("encounter", func(t *testing.T) {
		path := "/api/sessions/" + documentTestSession + "/encounter"
		packet := `{"baseVersion":0,"mutationId":"65000000-0000-4000-8000-000000000001","patches":[{"op":"set","path":["round"],"value":1},{"op":"set","path":["active"],"value":true}]}`
		if w := request(2, "PATCH", path, packet); w.Code != 200 {
			t.Fatal(w.Code, w.Body.String())
		}
		if w := request(2, "PATCH", path, packet); w.Code != 200 {
			t.Fatal("retry encounter", w.Code, w.Body.String())
		}
		if w := request(1, "PATCH", path, packet); w.Code != 403 {
			t.Fatal("encounter permission", w.Code, w.Body.String())
		}
		if err := pool.QueryRow(ctx, `SELECT count(*) FROM dndshare.session_event WHERE event_type='encounter_started'`).Scan(&count); err != nil || count != 1 {
			t.Fatal("duplicated start event", count, err)
		}
		var visible bool
		if err := pool.QueryRow(ctx, `SELECT visible FROM dndshare.session_presentation_state WHERE session_id=10`).Scan(&visible); err != nil || !visible {
			t.Fatal("presentation not committed", visible, err)
		}
		data, version, err := st.EncounterDocument(ctx, 10)
		if err != nil || version != 1 || !strings.Contains(string(data), `"round":1`) {
			t.Fatal(version, string(data), err)
		}
		testEncounterReserveMetadata(t, st, request)
		testEncounterHealthLifecycle(t, st, request)
		testEncounterHomeTabs(t, st, request)
		testEncounterChallenge(t, st, request)
		testEncounterImpactHTTP(t, st, request)
		exec(`INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(15,'Эффекты',1,'[]');
 INSERT INTO dndshare.item(id,type_id,name,data) VALUES(4,15,'Холод','{"stacking":"multiple"}');
 INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(4,1,'native');`)
		testNpcEffectSave(t, st, request)
		exec(`UPDATE dndshare.session SET display_code='ORD-123' WHERE id=10`)
		testPublicTurnOrder(t, st, request)
		testEncounterRevival(t, st, request, exec)
		testPublicDndTurns(t, request, exec)
	})
	t.Run("experience award keeps its receipt", func(t *testing.T) {
		const path = "/api/char/" + documentTestCharacter + "/data"
		exec(`UPDATE dndshare."char" SET data=jsonb_set(data,'{values,lvl}','{"level":4,"exp":1200}'::jsonb) WHERE id=1`)
		var base int64
		if err := pool.QueryRow(ctx, `SELECT version FROM dndshare."char" WHERE id=1`).Scan(&base); err != nil {
			t.Fatal(err)
		}
		packet := `{"baseVersion":` + strconv.FormatInt(base, 10) + `,"mutationId":"77000000-0000-4000-8000-000000000033","patches":[{"op":"set","path":["values","lvl","exp"],"value":1250}],"metadata":[{"action":"experience"}]}`
		first := request(2, "PATCH", path, packet)
		retry := request(2, "PATCH", path, packet)
		if first.Code != 200 || retry.Code != 200 || !bytes.Equal(first.Body.Bytes(), retry.Body.Bytes()) {
			t.Fatal("experience retry", first.Code, first.Body.String(), retry.Code, retry.Body.String())
		}
		var version int64
		var xp, level int
		if err := pool.QueryRow(ctx, `SELECT version,(data#>>'{values,lvl,exp}')::int,(data#>>'{values,lvl,level}')::int FROM dndshare."char" WHERE id=1`).Scan(&version, &xp, &level); err != nil || xp != 1250 || level != 4 || version != base+1 {
			t.Fatal("unexpected XP", xp, level, version, err)
		}
		stale := strings.Replace(packet, "77000000-", "78000000-", 1)
		if w := request(2, "PATCH", path, stale); w.Code != 409 {
			t.Fatal("stale experience award", w.Code)
		}
	})
	t.Run("master sheet permission lifecycle", func(t *testing.T) {
		const target = "/api/char/61000000-0000-4000-8000-000000000002"
		var base int64
		if err := pool.QueryRow(ctx, `SELECT version FROM dndshare."char" WHERE id=2`).Scan(&base); err != nil {
			t.Fatal(err)
		}
		payload := strings.NewReplacer(`"baseVersion":1`, `"baseVersion":`+strconv.FormatInt(base, 10),
			"62000000-", "72000000-", "63000000-", "73000000-").Replace(mutation)
		if w := request(2, "PATCH", target+"/data", payload); w.Code != 200 {
			t.Fatal("master write", w.Code, w.Body.String())
		}
		exec(`DELETE FROM dndshare.session_participant WHERE session_id=10 AND char_id=2`)
		if w := request(2, "PATCH", target+"/data", payload); w.Code != 401 && w.Code != 403 {
			t.Fatal("revoked replay", w.Code)
		}
		if w := request(2, "GET", target+"/history", ""); w.Code != 401 && w.Code != 403 {
			t.Fatal("revoked history", w.Code)
		}
		if w := request(3, "GET", target+"/history", ""); w.Code != 200 {
			t.Fatal("owner history", w.Code)
		}
	})
	t.Run("story graph levels", func(t *testing.T) {
		exec(`INSERT INTO dndshare.session_arc(id,session_id,"order",name) VALUES(51,10,1,'Берег');
 INSERT INTO dndshare.session_chapter(id,session_id,number,name,arc_id) VALUES(71,10,'1','Маяк',51),(72,10,'2','Скалы',51);
 INSERT INTO dndshare.session_scene(id,chapter_id,name) VALUES(81,71,'Лес'),(82,71,'Поле');
 INSERT INTO dndshare.session_scene_item(id,scene_id,type,title,data) VALUES(91,81,'text','Север','{}'),(92,81,'text','Юг','{}');`)
		testStoryGraphLevels(t, request)
	})
	t.Run("meeting journal access", func(t *testing.T) { testMeetingJournal(t, request) })
	t.Run("transfer receipts", func(t *testing.T) {
		exec(`INSERT INTO dndshare.suggest_type(id,name,source_id) VALUES(17,'Монеты',1);
 INSERT INTO dndshare.suggest(type_id,id,value,code) VALUES(17,72,'Кроны','crowns');
 INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code)
 VALUES(13,'61000000-0000-4000-8000-000000000013',2,'Путь',1,1,'TRADE');
 INSERT INTO dndshare."char"(id,uuid,user_id,template_id,source_version_id,data) VALUES
 (21,'61000000-0000-4000-8000-000000000201',1,1,1,'{"values":{"name":"Mira","money":{"amounts":{"72":10}},"items":{"sections":[{"id":"bag","name":"Bag","items":[{"uid":"chalk","count":3,"override":{"name":"Мел"}}]}]}}}'),
 (22,'61000000-0000-4000-8000-000000000202',3,1,1,'{"values":{"name":"Rin"}}');
 INSERT INTO dndshare.session_participant(id,session_id,char_id,user_id,sort_order) VALUES (21,13,21,1,1),(22,13,22,3,2);`)
		testTransferReceipts(t, request)
	})
	t.Run("live party permissions", func(t *testing.T) {
		exec(`INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code)
 VALUES(12,'61000000-0000-4000-8000-000000000012',2,'Стол',1,1,'LIVE');
 INSERT INTO dndshare."char"(id,uuid,user_id,template_id,source_version_id,data) VALUES
 (11,'61000000-0000-4000-8000-000000000101',1,1,1,'{"values":{"name":"Mira","notes":"private-owner-notes"}}'),
 (12,'61000000-0000-4000-8000-000000000102',3,1,1,'{"values":{"name":"Rin","notes":"secret-peer-notes"}}');
 INSERT INTO dndshare.session_participant(id,session_id,char_id,user_id,sort_order) VALUES (11,12,11,1,1),(12,12,12,3,2);`)
		testLiveParty(t, server)
	})
	t.Run("invitation and transfer", func(t *testing.T) {
		const next = "61000000-0000-4000-8000-000000000011"
		exec(`INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code)
 VALUES(11,'` + next + `',2,'Остров',1,1,'SECOND');`)
		const lookup = "/api/sessions/by-code/SECOND"
		const join = "/api/sessions/" + next + "/join"
		const approve = `{"charId":1,"replaceExisting":true}`
		check := func(user int64, method, path, body string, status int) string {
			t.Helper()
			w := request(user, method, path, body)
			if w.Code != status {
				t.Fatal(path, status, w.Code, w.Body.String())
			}
			return w.Body.String()
		}
		check(0, "GET", lookup, "", 401)
		check(1, "GET", "/api/sessions/by-code/UNKNOWN", "", 404)
		data := check(1, "GET", lookup, "", 200)
		if !strings.Contains(data, next) || strings.Contains(data, "inviteCode") || strings.Contains(data, "displayCode") {
			t.Fatal(data)
		}
		check(3, "POST", join, approve, 403)
		check(1, "POST", join, `{"charId":1,"replaceExisting":false}`, 409)
		const membership = "/api/char/" + documentTestCharacter + "/sessions"
		if !strings.Contains(check(1, "GET", membership, "", 200), documentTestSession) {
			t.Fatal("transfer without consent")
		}
		const other = "61000000-0000-4000-8000-000000000014"
		exec(`INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code)
 VALUES(14,'` + other + `',2,'Горы',1,1,'THIRD');`)
		check(1, "POST", join, `{"charId":1,"replaceExisting":true,"expectedSessionUuid":""}`, 400)
		const transfer = `{"charId":1,"replaceExisting":true,"expectedSessionUuid":"` + documentTestSession + `"}`
		type attempt struct {
			path string
			code int
		}
		results := make(chan attempt, 2)
		start := make(chan struct{})
		for _, path := range []string{join, "/api/sessions/" + other + "/join"} {
			go func() { <-start; results <- attempt{path, request(1, "POST", path, transfer).Code} }()
		}
		close(start)
		winner, loser := <-results, <-results
		if winner.code != 204 {
			winner, loser = loser, winner
		}
		if winner.code != 204 || loser.code != 409 {
			t.Fatal("concurrent transfer", winner, loser)
		}
		check(1, "POST", winner.path, transfer, 204)
		check(1, "POST", loser.path, transfer, 409)
		if !strings.Contains(check(1, "GET", membership, "", 200), strings.Split(winner.path, "/")[3]) {
			t.Fatal("winner lost membership")
		}
		// Keep the existing Vue request valid, including its idempotent retry.
		for range 2 {
			check(1, "POST", join, approve, 204)
		}
		actual := check(1, "GET", membership, "", 200)
		if strings.Contains(actual, documentTestSession) || strings.Count(actual, next) != 1 {
			t.Fatal(actual)
		}
		check(3, "GET", membership, "", 401)
	})
}

func testEncounterReserveMetadata(t *testing.T, st *store.Store, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	path := "/api/sessions/" + documentTestSession + "/encounter"
	create := `{"baseVersion":1,"mutationId":"65000000-0000-4000-8000-000000000010","patches":[{"op":"set","path":["reserveTabs"],"value":[{"id":"wolves","name":"Волки"}]},{"op":"insert","path":["combatants",{"idField":"uid","id":"wolf"}],"value":{"uid":"wolf","type":"npc","position":"reserve","reserveTabId":"wolves","hpCurrent":14,"initiative":12}}]}`
	first := request(2, "PATCH", path, create)
	if first.Code != 200 {
		t.Fatal(first.Code, first.Body.String())
	}
	retry := request(2, "PATCH", path, create)
	if retry.Code != 200 || !bytes.Equal(first.Body.Bytes(), retry.Body.Bytes()) {
		t.Fatal("reserve retry", retry.Code, retry.Body.String())
	}
	if w := request(1, "PATCH", path, create); w.Code != 403 {
		t.Fatal("reserve permission", w.Code, w.Body.String())
	}
	rename := `{"baseVersion":2,"mutationId":"65000000-0000-4000-8000-000000000011","patches":[{"op":"set","path":["reserveTabs",{"idField":"id","id":"wolves"},"name"],"value":"Стая"}]}`
	if w := request(2, "PATCH", path, rename); w.Code != 200 {
		t.Fatal(w.Code, w.Body.String())
	}
	stale := strings.ReplaceAll(rename, "000000000011", "000000000015")
	if w := request(2, "PATCH", path, stale); w.Code != 409 {
		t.Fatal("stale reserve edit", w.Code, w.Body.String())
	}
	// A core edit from a client which does not manage reserve metadata preserves it.
	core := `{"baseVersion":3,"mutationId":"65000000-0000-4000-8000-000000000012","patches":[{"op":"set","path":["combatants",{"idField":"uid","id":"wolf"},"hpCurrent"],"value":9}]}`
	if w := request(2, "PATCH", path, core); w.Code != 200 {
		t.Fatal(w.Code, w.Body.String())
	}
	data, version, err := st.EncounterDocument(context.Background(), 10)
	if err != nil || version != 4 || !strings.Contains(string(data), `"name":"Стая"`) || !strings.Contains(string(data), `"reserveTabId":"wolves"`) {
		t.Fatal(version, string(data), err)
	}
	invalid := `{"baseVersion":4,"mutationId":"65000000-0000-4000-8000-000000000013","patches":[{"op":"insert","path":["reserveTabs",{"idField":"id","id":"default"}],"value":{"id":"default","name":"Changed"}}]}`
	if w := request(2, "PATCH", path, invalid); w.Code != 400 {
		t.Fatal("default reserve", w.Code, w.Body.String())
	}
	remove := `{"baseVersion":4,"mutationId":"65000000-0000-4000-8000-000000000014","patches":[{"op":"remove","path":["reserveTabs",{"idField":"id","id":"wolves"}]},{"op":"remove","path":["combatants",{"idField":"uid","id":"wolf"},"reserveTabId"]}]}`
	if w := request(2, "PATCH", path, remove); w.Code != 200 {
		t.Fatal(w.Code, w.Body.String())
	}
	data, version, err = st.EncounterDocument(context.Background(), 10)
	if err != nil || version != 5 || strings.Contains(string(data), `"reserveTabId"`) || !strings.Contains(string(data), `"hpCurrent":9`) || !strings.Contains(string(data), `"uid":"wolf"`) {
		t.Fatal("reserve deletion", version, string(data), err)
	}
}
func testDocumentLiveRoster(t *testing.T, s *Server) {
	ctx := context.Background()
	session, err := s.store.GetGameSessionByUUID(ctx, documentTestSession)
	if err != nil {
		t.Fatal(err)
	}
	projection := sessionLiveProjection{}
	initial, err := projection.participants(ctx, s, session, 3)
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(string(initial.Data), `"current":9`) {
		t.Fatal("hidden HP in player projection", string(initial.Data))
	}
	session.Settings.Players.SeeHP = true
	next, err := projection.participants(ctx, s, session, 3)
	if err != nil {
		t.Fatal(err)
	}
	encoded, _ := json.Marshal(next)
	if !strings.Contains(string(encoded), `"idField":"charId"`) || !strings.Contains(string(encoded), `"current":9`) {
		t.Fatal("roster did not use authorized stable-ID deltas", string(encoded))
	}
	session.Settings.Players.SeeHP = false
	hidden, err := projection.participants(ctx, s, session, 3)
	if err != nil {
		t.Fatal(err)
	}
	encoded, _ = json.Marshal(hidden)
	if strings.Contains(string(encoded), `"current":9`) {
		t.Fatal("old values leaked in removal", string(encoded))
	}
}

// Compose sends a versioned combatants replacement, including the current turn
// when a defeated creature drops out of initiative. Check this exact wire shape.
func testEncounterHealthLifecycle(t *testing.T, st *store.Store, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	path := "/api/sessions/" + documentTestSession + "/encounter"
	down := `{"baseVersion":5,"mutationId":"65000000-0000-4000-8000-000000000016","patches":[{"op":"set","path":["combatants"],"value":[{"uid":"wolf","type":"npc","position":"dead","defeatedOnScene":true,"initiative":18,"hpCurrent":0,"hpTemp":0,"override":{"name":"Wolf","hp":12}},{"uid":"bat","type":"npc","position":"combat","initiative":9,"hpCurrent":10}]},{"op":"set","path":["turnIndex"],"value":0}]}`
	if w := request(2, "PATCH", path, down); w.Code != 200 {
		t.Fatal("defeat NPC", w.Code, w.Body.String())
	}
	revive := strings.NewReplacer(`"baseVersion":5`, `"baseVersion":6`, "000000000016", "000000000017",
		`"position":"dead","defeatedOnScene":true`, `"position":"combat"`, `"hpCurrent":0`, `"hpCurrent":5,"hpDsSuccess":0,"hpDsFailure":0`,
		`"turnIndex"],"value":0`, `"turnIndex"],"value":1`).Replace(down)
	if w := request(1, "PATCH", path, revive); w.Code != 403 {
		t.Fatal("player revived NPC", w.Code)
	}
	first := request(2, "PATCH", path, revive)
	retry := request(2, "PATCH", path, revive)
	if first.Code != 200 || retry.Code != 200 || !bytes.Equal(first.Body.Bytes(), retry.Body.Bytes()) {
		t.Fatal("revive retry", first.Code, first.Body.String(), retry.Code)
	}
	data, version, err := st.EncounterDocument(context.Background(), 10)
	if err != nil || version != 7 || !bytes.Contains(data, []byte(`"turnIndex":1`)) || !bytes.Contains(data, []byte(`"hpCurrent":5`)) ||
		!bytes.Contains(data, []byte(`"hpCurrent":10`)) || bytes.Contains(data, []byte("defeatedOnScene")) {
		t.Fatal("revive result", version, string(data), err)
	}
}

func testEncounterHomeTabs(t *testing.T, st *store.Store, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	path := "/api/sessions/" + documentTestSession + "/encounter"
	ctx := context.Background()
	before, base, err := st.EncounterDocument(ctx, 10)
	if err != nil {
		t.Fatal(err)
	}
	var original struct {
		Combatants []map[string]any `json:"combatants"`
	}
	if err := json.Unmarshal(before, &original); err != nil || len(original.Combatants) != 2 {
		t.Fatal("missing scene", string(before), err)
	}
	command := func(id string, version int64, definitions []map[string]string) string {
		packet, err := json.Marshal(map[string]any{
			"mutationId": "65000000-0000-4000-8000-0000000000" + id, "baseVersion": version,
			"patches": []map[string]any{
				{"op": "set", "path": []string{"reserveTabs"}, "value": definitions},
				{"op": "set", "path": []string{"combatants"}, "value": original.Combatants},
			},
		})
		if err != nil {
			t.Fatal(err)
		}
		return string(packet)
	}
	for _, row := range original.Combatants {
		row["reserveTabId"] = "pack"
	}
	add := command("18", base, []map[string]string{{"id": "pack", "name": "Стая"}})
	if w := request(2, "PATCH", path, add); w.Code != 200 {
		t.Fatal("assign", w.Code, w.Body.String())
	}
	saved, version, err := st.EncounterDocument(ctx, 10)
	if err != nil || version != base+1 || bytes.Count(saved, []byte(`"reserveTabId":"pack"`)) != 2 {
		t.Fatal(string(saved), version, err)
	}
	for _, row := range original.Combatants {
		delete(row, "reserveTabId")
	}
	if w := request(2, "PATCH", path, command("19", base, []map[string]string{})); w.Code != 409 {
		t.Fatal("stale removal", w.Code)
	}
	remove := command("20", version, []map[string]string{})
	if w := request(1, "PATCH", path, remove); w.Code != 403 {
		t.Fatal("player removal", w.Code)
	}
	for range 2 {
		if w := request(2, "PATCH", path, remove); w.Code != 200 {
			t.Fatal("remove", w.Code, w.Body.String())
		}
	}
	restored, final, err := st.EncounterDocument(ctx, 10)
	if err != nil || final != base+2 || !bytes.Equal(restored, before) {
		t.Fatal("home removal changed the scene", string(before), string(restored), err)
	}
}
