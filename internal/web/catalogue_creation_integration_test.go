package web

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"testing"
)

func TestCatalogueCreationReceiptsPostgres(t *testing.T) {
	f := newAuthHTTPFixture(t)
	ctx := t.Context()
	exec := func(sql string, args ...any) {
		t.Helper()
		if _, err := f.pool.Exec(ctx, sql, args...); err != nil {
			t.Fatal(err)
		}
	}
	exec(`INSERT INTO dndshare.suggest_type(id,name,source_id) VALUES(1,'Languages',1),(2,'Schools',1);
 INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(2,'Gear',1,'[]');
 INSERT INTO dndshare.content_source(id,name,code,source_id) VALUES(7,'Player','PHB',1)`)
	user := authClient(t)
	other := authClient(t)
	f.request(user, "POST", "/api/user/registration", `{"login":"receipts","password":"registration-test-one"}`, 200)
	f.request(other, "POST", "/api/user/registration", `{"login":"another","password":"registration-test-two"}`, 200)
	const root = "/api/handbook/creations/"
	const first = root + "882b93c4-213f-4fa2-baf5-2982fbc197cb"
	const word = first + "/suggest/1"
	const note = `{"value":"Original","code":"demo"}`
	f.request(user, "PUT", root+"invalid/suggest/1", note, 400)
	f.request(authClient(t), "PUT", word, note, 401)
	// Split responses deliberately. Every request goes through session, JSON, store and SQL.
	parallel := func(path, payload string) int64 {
		t.Helper()
		type reply struct {
			id  int64
			err error
		}
		start := make(chan struct{})
		results := make(chan reply, 6)
		for i := 0; i < cap(results); i++ {
			go func() {
				<-start
				req, err := http.NewRequestWithContext(ctx, "PUT", f.url+path, strings.NewReader(payload))
				if err != nil {
					results <- reply{err: err}
					return
				}
				req.Header.Set("Content-Type", "application/json")
				response, err := user.Do(req)
				if err != nil {
					results <- reply{err: err}
					return
				}
				defer response.Body.Close()
				var value struct {
					ID int64 `json:"id"`
				}
				err = json.NewDecoder(response.Body).Decode(&value)
				if response.StatusCode != 200 {
					err = fmt.Errorf("response %d", response.StatusCode)
				}
				results <- reply{value.ID, err}
			}()
		}
		close(start)
		var id int64
		for i := 0; i < cap(results); i++ {
			result := <-results
			if result.err != nil || result.id <= 0 || id != 0 && result.id != id {
				t.Errorf("%s replay: %v, got %d want %d", path, result.err, result.id, id)
			}
			id = result.id
		}
		if t.Failed() {
			t.FailNow()
		}
		return id
	}
	id := parallel(word, note)
	f.request(user, "PUT", word, `{"value":"Changed"}`, 409)
	f.request(user, "PUT", first+"/suggest/2", note, 409)
	const itemBody = `{"typeId":2,"name":"Dagger","data":{"price":9},"contentSourceIds":[7]}`
	f.request(user, "PUT", first+"/items", itemBody, 409)
	second, _ := f.request(other, "PUT", word, note, 200)
	if int64(second["id"].(float64)) == id {
		t.Fatal("cross-account receipt")
	}
	exec("DELETE FROM dndshare.suggest WHERE id=$1", id)
	f.request(user, "PUT", word, note, 409)
	const item = root + "fd2812fe-9669-450c-8320-a4e777ee3c3a/items"
	f.request(user, "PUT", item, strings.Replace(itemBody, "[7]", "[999]", 1), 500)
	var count int
	if err := f.pool.QueryRow(ctx, `SELECT count(*) FROM dndshare.item WHERE name='Dagger'`).Scan(&count); err != nil || count != 0 {
		t.Fatalf("partial item: count %d %v", count, err)
	}
	itemID := parallel(item, itemBody)
	saved, _ := f.request(user, "PUT", item, itemBody, 200)
	if saved["contentSourceIds"].([]any)[0].(float64) != 7 {
		t.Fatalf("sources: %v", saved)
	}
	f.request(user, "PUT", item, strings.Replace(itemBody, "[7]", "[]", 1), 409)
	exec("UPDATE dndshare.item SET name='Updated' WHERE id=$1", itemID)
	updated, _ := f.request(user, "PUT", item, itemBody, 200)
	if updated["name"] != "Updated" {
		t.Fatal("retry overwrote a newer item")
	}
	exec("UPDATE dndshare.item SET deleted=true WHERE id=$1", itemID)
	f.request(user, "PUT", item, itemBody, 409)
	if err := f.pool.QueryRow(ctx, `SELECT count(*) FROM dndshare.catalogue_creation_receipt`).Scan(&count); err != nil || count != 3 {
		t.Fatalf("receipts: count %d %v", count, err)
	}
	// Older clients still submit independent creates without a receipt.
	f.request(user, "POST", "/api/suggest/1", note, 200)
	f.request(user, "POST", "/api/items", itemBody, 200)
}
