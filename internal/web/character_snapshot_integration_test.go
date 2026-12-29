package web

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"testing"
)

func TestCharacterSnapshotPrivateRetryPostgres(t *testing.T) {
	f := newAuthHTTPFixture(t)
	owner, other, guest := authClient(t), authClient(t), authClient(t)
	f.request(owner, "POST", "/api/user/registration", `{"login":"owner","password":"owner-password"}`, 200)
	f.request(other, "POST", "/api/user/registration", `{"login":"other","password":"other-password"}`, 200)
	if _, err := f.pool.Exec(t.Context(), `
        INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES (1,'DND5');
        INSERT INTO dndshare."char"(uuid,user_id,template_id,source_version_id,data,public_visible)
        SELECT '71000000-0000-4000-8000-000000000001',id,1,1,'{"values":{"name":"Герой","notes":"сейчас"}}',true
        FROM dndshare.users WHERE login='owner'`); err != nil {
		t.Fatal(err)
	}
	const source = "/api/char/71000000-0000-4000-8000-000000000001"
	const endpoint = source + "/snapshot-copy"
	const body = `{"baseVersion":1,"clientActionId":"72000000-0000-4000-8000-000000000002","data":{"values":{"name":"Копия","notes":"раньше"}}}`
	f.request(guest, "POST", endpoint, body, 401)
	f.request(other, "GET", source, "", 200)
	f.request(other, "POST", endpoint, body, 404)
	f.request(owner, "POST", endpoint, strings.Replace(body, `"baseVersion":1`, `"baseVersion":0`, 1), 409)
	f.request(owner, "POST", endpoint, strings.Replace(body, "values", "bad", 1), 400)
	f.request(owner, "POST", endpoint, strings.Replace(body, "name", "char_name", 1), 400)
	// Two tabs may send the same command concurrently. Neither may publish a public row.
	type outcome struct {
		id  string
		err error
	}
	results := make(chan outcome, 2)
	for range 2 {
		go func() {
			res, err := owner.Post(f.url+endpoint, "application/json", strings.NewReader(body))
			if err != nil {
				results <- outcome{"", err}
				return
			}
			defer res.Body.Close()
			var created characterCreatedResponse
			err = json.NewDecoder(res.Body).Decode(&created)
			if res.StatusCode != http.StatusOK {
				err = fmt.Errorf("status %d", res.StatusCode)
			}
			results <- outcome{created.UUID, err}
		}()
	}
	one, two := <-results, <-results
	if one.err != nil || two.err != nil || one.id == "" || one.id != two.id {
		t.Fatalf("concurrent restore: %+v %+v", one, two)
	}
	f.request(owner, "POST", endpoint, strings.Replace(body, "раньше", "другой", 1), 409)
	row, _ := f.request(owner, "GET", "/api/char/"+one.id, "", 200)
	if row["publicVisible"] != false || row["sourceVersionId"] != float64(1) {
		t.Fatalf("copy not private or changed edition: %v", row)
	}
	f.request(guest, "GET", "/api/char/"+one.id, "", 401)
	f.request(other, "GET", "/api/char/"+one.id, "", 401)
	var count int
	if err := f.pool.QueryRow(t.Context(), `SELECT count(*) FROM dndshare."char" c JOIN dndshare."char" src ON src.id=c.cloned_from_char_id
        WHERE c.user_id=src.user_id AND c.template_id=src.template_id AND NOT c.public_visible AND src.public_visible
        AND src.version=1 AND src.data #>> '{values,notes}'='сейчас' AND c.data #>> '{values,notes}'='раньше'`).Scan(&count); err != nil || count != 1 {
		t.Fatalf("copies %d: %v", count, err)
	}
	// The receipt must still win when a client restarts after losing the response
	// and another editor has advanced the source in the meantime.
	if _, err := f.pool.Exec(t.Context(), `UPDATE dndshare."char" SET version=version+1
        WHERE uuid='71000000-0000-4000-8000-000000000001'`); err != nil {
		t.Fatal(err)
	}
	replayed, _ := f.request(owner, "POST", endpoint, body, 200)
	if replayed["uuid"] != one.id {
		t.Fatalf("retry after source change returned %v, want %s", replayed, one.id)
	}
	f.request(owner, "POST", endpoint, strings.Replace(body, `"baseVersion":1`, `"baseVersion":2`, 1), 409)
	f.request(owner, "DELETE", "/api/char/"+one.id, "", 204)
	f.request(owner, "POST", endpoint, body, 409)
}
