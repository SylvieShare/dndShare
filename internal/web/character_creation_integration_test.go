package web

import (
	"encoding/json"
	"net/http"
	"strings"
	"testing"
)

func TestCharacterCreationReceiptPostgres(t *testing.T) {
	f := newAuthHTTPFixture(t)
	owner, other, guest := authClient(t), authClient(t), authClient(t)
	f.request(owner, "POST", "/api/user/registration", `{"login":"owner","password":"owner-password"}`, 200)
	f.request(other, "POST", "/api/user/registration", `{"login":"other","password":"other-password"}`, 200)
	if _, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.char_template(id,name) OVERRIDING SYSTEM VALUE VALUES (1,'DND5')`); err != nil {
		t.Fatal(err)
	}
	const url = "/api/chars/creation/12000000-0000-4000-8000-000000000001"
	const body = `{"templateId":1,"sourceVersionId":1,"data":{"values":{"name":"Лиса","notes":"Тайник"}}}`
	f.request(guest, "PUT", url, body, 401)
	f.request(owner, "PUT", "/api/chars/creation/not-an-id", body, 400)
	badIcon := strings.Replace(body, `"data"`, `"iconImageUploadId":987654,"data"`, 1)
	f.request(owner, "PUT", url, badIcon, 400)
	type outcome struct {
		ID     string
		Status int
		Err    error
	}
	results := make(chan outcome, 2)
	for range 2 {
		go func() {
			req, err := http.NewRequestWithContext(t.Context(), "PUT", f.url+url, strings.NewReader(body))
			if err != nil {
				results <- outcome{Err: err}
				return
			}
			req.Header.Set("Content-Type", "application/json")
			res, err := owner.Do(req)
			if err != nil {
				results <- outcome{Err: err}
				return
			}
			defer res.Body.Close()
			var row characterCreatedResponse
			err = json.NewDecoder(res.Body).Decode(&row)
			results <- outcome{row.UUID, res.StatusCode, err}
		}()
	}
	a, b := <-results, <-results
	if a.Err != nil || b.Err != nil || a.Status != 200 || b.Status != 200 || a.ID == "" || a.ID != b.ID {
		t.Fatalf("concurrent creation: %+v %+v", a, b)
	}
	one, _ := f.request(owner, "PUT", url, body, 200)
	if one["uuid"] != a.ID || one["charId"] == nil {
		t.Fatalf("replay: %v", one)
	}
	f.request(owner, "PUT", url, strings.Replace(body, "Лиса", "Ада", 1), 409)
	f.request(owner, "PUT", url, badIcon, 409)
	separate, _ := f.request(other, "PUT", url, body, 200)
	if separate["uuid"] == a.ID {
		t.Fatal("different owners share a receipt")
	}
	var count int
	if err := f.pool.QueryRow(t.Context(), `SELECT count(*) FROM dndshare."char"`).Scan(&count); err != nil || count != 2 {
		t.Fatalf("characters: %d %v", count, err)
	}
	f.request(owner, "DELETE", "/api/char/"+a.ID, "", 204)
	f.request(owner, "PUT", url, body, 409)
	if _, err := f.pool.Exec(t.Context(), `DELETE FROM dndshare."char" WHERE uuid=$1`, a.ID); err != nil {
		t.Fatal(err)
	}
	f.request(owner, "PUT", url, body, 409)
	legacy, _ := f.request(owner, "POST", "/api/chars", body, 200)
	if legacy["uuid"] == nil || legacy["uuid"] == a.ID {
		t.Fatalf("legacy creation: %v", legacy)
	}
}
