package web

import (
	"encoding/json"
	"fmt"
	"net/http/httptest"
	"strings"
	"testing"
)

func checkPresentationPrivacy(t *testing.T, request func(int64, string, string, string) *httptest.ResponseRecorder, exec func(string)) {
	const path = "/api/sessions/61000000-0000-4000-8000-000000000151/presentation"
	const screen = "/api/public/sessions/IMG-151/presentation"
	exec(`INSERT INTO dndshare.session(id,uuid,owner_user_id,name,system_id,source_version_id,invite_code,display_code)
 VALUES(151,'61000000-0000-4000-8000-000000000151',2,'Display',1,1,'DOC-151','IMG-151');
 INSERT INTO dndshare.storage_image(id,user_id,key,url,type) VALUES(151,2,'private-image','/private.png','image');
 INSERT INTO dndshare.session_material(id,session_id,kind,name,caption,asset_id)
 VALUES(151,151,'image','Private map','Private caption',151);
 INSERT INTO dndshare.session_material(id,session_id,kind,name,content)
 VALUES(152,151,'text','Private note','Private content'),(153,10,'text','Other session','Other content');`)
	defer exec(`DELETE FROM dndshare.session WHERE id=151;DELETE FROM dndshare.session_material WHERE id=153;DELETE FROM dndshare.storage_image WHERE id=151`)
	read := func(user int64, url string) map[string]any {
		t.Helper()
		w := request(user, "GET", url, "")
		if w.Code != 200 {
			t.Fatal(url, w.Code, w.Body.String())
		}
		if user == 0 && w.Header().Get("Cache-Control") != "no-store" {
			t.Fatal("cacheable public response")
		}
		var out map[string]any
		if err := json.Unmarshal(w.Body.Bytes(), &out); err != nil {
			t.Fatal(err)
		}
		return out
	}
	hidden := func() {
		t.Helper()
		out := read(0, screen)
		if _, ok := out["material"]; ok || out["materialId"] != nil {
			t.Fatal("unexpected public material", out)
		}
	}
	save := func(id int, visible bool, expected string, status int) {
		t.Helper()
		body := fmt.Sprintf(`{"mode":"material","visible":%t,"materialId":%d,"healthDisplay":"numbers","displayScale":100%s}`, visible, id, expected)
		if w := request(2, "PUT", path, body); w.Code != status {
			t.Fatal(status, w.Code, w.Body.String())
		}
	}
	hidden()
	save(151, true, `,"expectedRevision":0`, 200)
	image := read(0, screen)["material"].(map[string]any)
	if image["assetUrl"] != "/private.png" || image["editVersion"] != nil || image["assetId"] != nil || image["relations"] != nil {
		t.Fatal(image)
	}
	save(151, false, `,"expectedRevision":1`, 200)
	hidden()
	state := read(2, path)
	selected := state["material"].(map[string]any)
	if selected["assetUrl"] != "/private.png" || state["visible"] != false {
		t.Fatal(state)
	}
	version := selected["editVersion"].(string)
	exec(`UPDATE dndshare.session_material SET caption='Replacement',changed_at=changed_at+interval '1 second' WHERE id=151`)
	save(151, true, `,"expectedRevision":2,"expectedMaterialVersion":"`+version+`"`, 409)
	save(151, true, `,"expectedRevision":1`, 409)
	save(153, true, "", 400)
	hidden()
	current := read(2, path)["material"].(map[string]any)["editVersion"].(string)
	save(151, true, `,"expectedRevision":2,"expectedMaterialVersion":"`+current+`"`, 200)
	if read(0, screen)["material"].(map[string]any)["caption"] != "Replacement" {
		t.Fatal("current version not displayed")
	}
	save(152, true, "", 200)
	note := read(0, screen)["material"].(map[string]any)
	if note["content"] != "Private content" || note["assetUrl"] != nil {
		t.Fatal(note)
	}
	save(152, false, "", 200)
	hidden()
	// Both editors start from revision 5. Only one may publish its selection.
	results := make(chan int, 2)
	for _, id := range []int{151, 152} {
		go func(id int) {
			body := fmt.Sprintf(`{"mode":"material","visible":true,"materialId":%d,"healthDisplay":"numbers","displayScale":100,"expectedRevision":5}`, id)
			results <- request(2, "PUT", path, body).Code
		}(id)
	}
	a, b := <-results, <-results
	if !(a == 200 && b == 409 || a == 409 && b == 200) {
		t.Fatal("concurrent display writers", a, b)
	}
	save(152, false, `,"expectedRevision":6`, 200)
	hidden()
	for _, url := range []string{path, strings.TrimSuffix(path, "presentation") + "materials"} {
		if w := request(0, "GET", url, ""); w.Code != 401 {
			t.Fatal("anonymous", url, w.Code)
		}
		if w := request(1, "GET", url, ""); w.Code != 403 {
			t.Fatal("private projection", url, w.Code)
		}
	}
	exec(`UPDATE dndshare.session_presentation_state SET visible=true,material_id=153 WHERE session_id=151`)
	hidden()
	exec(`UPDATE dndshare.session_presentation_state SET mode='idle',material_id=151 WHERE session_id=151`)
	hidden()
}
