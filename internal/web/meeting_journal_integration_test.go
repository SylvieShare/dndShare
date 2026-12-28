package web

import (
	"dndshare/internal/store"
	"encoding/json"
	"fmt"
	"net/http/httptest"
	"testing"
)

func testMeetingJournal(t *testing.T, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	const root = "/api/sessions/" + documentTestSession
	const calendar = root + "/occurrences"
	const meeting = `{"number":7,"name":"Берег","date":"2028-02-29"}`
	call := func(user int64, method, path, body string, status int) []byte {
		t.Helper()
		w := request(user, method, path, body)
		if w.Code != status {
			t.Fatal(method, path, status, w.Code, w.Body.String())
		}
		return w.Body.Bytes()
	}
	call(1, "POST", calendar, meeting, 403)
	call(2, "POST", calendar, meeting, 201)
	call(2, "POST", calendar, meeting, 409)
	var list struct {
		Rows []store.SessionOccurrence `json:"occurrences"`
	}
	if err := json.Unmarshal(call(1, "GET", calendar, "", 200), &list); err != nil || len(list.Rows) != 1 {
		t.Fatal(err, list)
	}
	row := list.Rows[0]
	if row.Date == nil || *row.Date != "2028-02-29" || row.SectionID <= 0 {
		t.Fatal(row)
	}
	read := func(user int64) journalResponse {
		t.Helper()
		var data journalResponse
		if err := json.Unmarshal(call(user, "GET", root+"/journal", "", 200), &data); err != nil || data.Journal == nil {
			t.Fatal(err)
		}
		return data
	}
	master, player := read(2), read(1)
	j := master.Journal
	if !master.CanManage || !master.CanEdit || player.CanManage || !player.CanEdit || !j.PlayersCanEdit || j.Kind != "session" ||
		j.SessionUUID == nil || *j.SessionUUID != documentTestSession || len(j.Sections) != 1 || j.Sections[0].ID != row.SectionID ||
		j.Sections[0].OccurrenceID == nil || *j.Sections[0].OccurrenceID != row.ID {
		t.Fatal(master, player, j)
	}
	path := "/api/journals/" + j.UUID
	settings := path + "/settings"
	entries := fmt.Sprintf("%s/sections/%d/entries", path, row.SectionID)
	body := fmt.Sprintf(`{"type":"event","title":"След","desc":"<p>Путь</p>","payload":{},"expectedGraphRevision":%d,"parentIds":[],"clientActionId":"71000000-0000-4000-8000-000000000311"}`, j.Graph.Revision)
	call(2, "PATCH", settings, `{"playersCanEdit":false}`, 200)
	call(1, "POST", entries, body, 403)
	call(1, "PATCH", settings, `{"playersCanEdit":true}`, 403)
	call(2, "PATCH", settings, `{"playersCanEdit":true}`, 200)
	if !read(1).CanEdit {
		t.Fatal("permission not refreshed")
	}
	for range 2 {
		call(1, "POST", entries, body, 201)
	}
	call(2, "PATCH", settings, `{"playersCanEdit":false}`, 200)
	call(1, "POST", entries, body, 403)
	if got := read(1); got.CanEdit || len(got.Journal.Sections[0].Entries) != 1 {
		t.Fatal("replay or permission", got)
	}
	target := fmt.Sprintf("%s/%d", calendar, row.ID)
	edit := fmt.Sprintf(`{"number":8,"name":"Утёс","date":"2028-03-01","expectedChangedAt":%q}`, row.ChangedAt.Format("2006-01-02T15:04:05.999999999Z07:00"))
	call(2, "PATCH", target, edit, 200)
	call(2, "PATCH", target, edit, 409)
	if got := read(2).Journal.Sections[0]; got.ID != row.SectionID || got.Title != "Утёс" || got.Date != "2028-03-01" || len(got.Entries) != 1 {
		t.Fatal(got)
	}
	call(1, "DELETE", target, "", 403)
	call(2, "DELETE", target, "", 200)
	if len(read(2).Journal.Sections) != 0 {
		t.Fatal("orphaned journal section")
	}
}
