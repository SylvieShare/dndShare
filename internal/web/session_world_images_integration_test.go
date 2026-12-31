package web

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"net/url"
	"sync/atomic"
	"testing"

	"dndshare/internal/config"
	"dndshare/internal/storage"
	"dndshare/internal/store"
)

func checkWorldImages(t *testing.T, server *Server, request func(int64, string, string, string) *httptest.ResponseRecorder, exec func(string)) {
	var deletes atomic.Int32
	media := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != "DELETE" || r.URL.Path != "/test/world-gm" {
			t.Errorf("unexpected media request %s %s", r.Method, r.URL.Path)
			w.WriteHeader(400)
			return
		}
		deletes.Add(1)
		w.WriteHeader(204)
	}))
	defer media.Close()
	old := server.s3
	server.s3 = storage.New(config.StorageConfig{Endpoint: media.URL, Region: "test", Bucket: "test", AccessKey: "test", SecretKey: "test"})
	defer func() { server.s3 = old }()
	const root = "/api/sessions/" + documentTestSession + "/"
	exec(`INSERT INTO dndshare.storage_image(id,user_id,key,url,type) VALUES
 (171,2,'world-gm','/gm.png','image'),(172,1,'world-player','/player.png','image'),
 (173,1,'world-catalog','/catalog.png','session-image');
 INSERT INTO dndshare.session_image_catalog(image_id,catalog_key,scope,category_key,category_label,label,sort_order)
 VALUES(173,'npc-captain','npc','port','Порт','Капитан',1)`)
	call := func(user int64, method, path, body string, status int) []byte {
		t.Helper()
		response := request(user, method, root+path, body)
		if response.Code != status {
			t.Fatalf("%s %s: got %d expected %d: %s", method, path, response.Code, status, response.Body.String())
		}
		return response.Body.Bytes()
	}
	read := func() store.SessionWorld {
		t.Helper()
		var world store.SessionWorld
		if err := json.Unmarshal(call(2, "GET", "world", "", 200), &world); err != nil {
			t.Fatal(err)
		}
		return world
	}
	create := func(path, body string) int64 {
		t.Helper()
		var result struct {
			ID int64 `json:"id"`
		}
		if err := json.Unmarshal(call(2, "POST", path, body, 200), &result); err != nil || result.ID <= 0 {
			t.Fatal(err, result)
		}
		return result.ID
	}
	call(0, "GET", "world", "", 401)
	call(1, "GET", "world", "", 403)
	call(1, "POST", "npcs", `{"name":"Private"}`, 403)
	call(2, "POST", "npcs", `{"name":"Other","imageId":172}`, 400)
	call(2, "POST", "locations", `{"name":"Private","kind":"settlement","imageId":173}`, 400)
	location := create("locations", `{"name":"Порт","kind":"settlement","imageId":171}`)
	npc := create("npcs", `{"name":"Мирра","role":"Страж","imageId":171,"imageFocalX":0.2,"imageFocalY":0.8}`)
	quest := create("quests", fmt.Sprintf(`{"name":"Маяк","status":"active","notes":"Секрет","relations":[{"type":"npc","id":%d,"note":"Заказчик"}]}`, npc))
	state := read()
	if len(state.NPCs) != 1 || len(state.Quests) != 1 {
		t.Fatal("unexpected world", state)
	}
	person, task := state.NPCs[0], state.Quests[0]
	if person.EditVersion == "" || task.EditVersion == "" || person.ImageURL != "/gm.png" || person.ImageFocalX != 0.2 || person.ImageFocalY != 0.8 || len(person.Relations) != 1 || person.Relations[0].ID != quest {
		t.Fatal(person, task)
	}
	guarded := func(path string, id int64, version string) string {
		return fmt.Sprintf("%s/%d?expectedVersion=%s", path, id, url.QueryEscape(version))
	}
	path := guarded("npcs", npc, person.EditVersion)
	clear := fmt.Sprintf(`{"name":"Мирра","role":"Страж","imageId":null,"imageFocalX":0.5,"imageFocalY":0.5,"relations":[{"type":"quest","id":%d,"note":"Заказчик"}]}`, quest)
	call(1, "PATCH", path, clear, 403)
	call(2, "PATCH", path, clear, 200)
	if deletes.Load() != 0 {
		t.Fatal("portrait still referenced by location")
	}
	call(2, "PATCH", path, `{"name":"Stale","imageId":171}`, 409)
	state = read()
	person, task = state.NPCs[0], state.Quests[0]
	if person.ImageID != nil || person.ImageURL != "" || person.ImageFocalX != 0.5 || person.ImageFocalY != 0.5 || len(task.Relations) != 1 || task.Relations[0].ID != npc {
		t.Fatal(person, task)
	}
	if len(state.Locations) != 1 || state.Locations[0].ImageURL != "/gm.png" {
		t.Fatal("shared image missing")
	}
	call(2, "PATCH", guarded("locations", location, state.Locations[0].EditVersion), `{"name":"Порт","kind":"settlement","imageId":null}`, 200)
	if deletes.Load() != 1 {
		t.Fatalf("unreferenced image deletes %d", deletes.Load())
	}
	catalog := fmt.Sprintf(`{"name":"Мирра","role":"Страж","imageId":173,"imageFocalX":0.5,"imageFocalY":0.5,"relations":[{"type":"quest","id":%d,"note":"Заказчик"}]}`, quest)
	call(2, "PATCH", guarded("npcs", npc, person.EditVersion), catalog, 200)
	person = read().NPCs[0]
	if person.ImageCatalogKey == nil || *person.ImageCatalogKey != "npc-captain" {
		t.Fatal("missing catalogue image")
	}
	call(2, "PATCH", guarded("npcs", npc, person.EditVersion), clear, 200)
	if deletes.Load() != 1 {
		t.Fatal("catalogue image was removed")
	}
	task = read().Quests[0]
	path = guarded("quests", quest, task.EditVersion)
	finish := fmt.Sprintf(`{"name":"Маяк","status":"completed","notes":"Секрет","relations":[{"type":"npc","id":%d,"note":"Заказчик"}]}`, npc)
	call(1, "PATCH", path, finish, 403)
	call(2, "PATCH", path, finish, 200)
	call(2, "PATCH", path, `{"name":"Маяк","status":"failed"}`, 409)
	state = read()
	task = state.Quests[0]
	if task.Status != "completed" || task.Notes == nil || *task.Notes != "Секрет" || len(state.NPCs[0].Relations) != 1 {
		t.Fatal(state)
	}
}
