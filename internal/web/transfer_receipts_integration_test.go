package web

import (
	"encoding/json"
	"net/http/httptest"
	"strconv"
	"testing"
)

func testTransferReceipts(t *testing.T, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	const sender = "61000000-0000-4000-8000-000000000201"
	const recipient = "61000000-0000-4000-8000-000000000202"
	const base = "/api/char/" + sender
	const target = "/api/char/" + recipient
	const actor = `"sessionUuid":"61000000-0000-4000-8000-000000000013","recipientCharUuid":"` + recipient + `"`
	const token = "71000000-0000-4000-8000-000000000201"
	const money = `{` + actor + `,"clientActionId":"` + token + `","amount":3,"currencyId":72,"version":1}`
	const item = `{` + actor + `,"clientActionId":"71000000-0000-4000-8000-000000000202","version":2,"purpose":"transfer","entryUid":"chalk","source":"items"}`
	post := func(user int64, path, body string, status int, field string) map[string]any {
		t.Helper()
		w := request(user, "POST", path, body)
		if w.Code != status {
			t.Fatal(path, w.Code, w.Body.String())
		}
		if status != 200 {
			return nil
		}
		var out map[string]map[string]any
		if err := json.Unmarshal(w.Body.Bytes(), &out); err != nil || out[field] == nil {
			t.Fatal(err, w.Body.String())
		}
		return out[field]
	}
	var eventID, transferID any
	for range 2 {
		event := post(1, base+"/money-transfers", money, 200, "event")
		data := event["data"].(map[string]any)
		if event["type"] != "money_transfer" || event["clientActionId"] != token || event["id"] == nil ||
			eventID != nil && eventID != event["id"] || data["senderCharUuid"] != sender || data["recipientCharUuid"] != recipient ||
			data["amount"] != float64(3) || data["currencyId"] != float64(72) {
			t.Fatal(event)
		}
		eventID = event["id"]
	}
	for range 2 {
		row := post(1, base+"/item-transfers", item, 200, "transfer")
		entry := row["entry"].(map[string]any)
		if row["source"] != "items" || row["purpose"] != "transfer" || row["status"] != "pending" ||
			row["senderCharUuid"] != sender || row["recipientCharUuid"] != recipient || row["id"] == nil ||
			transferID != nil && transferID != row["id"] || entry["uid"] != "chalk" || entry["count"] != float64(3) {
			t.Fatal(row)
		}
		transferID = row["id"]
	}
	path := target + "/item-transfers/" + strconv.Itoa(int(transferID.(float64))) + "/resolve"
	post(1, path, `{"decision":"accept"}`, 403, "")
	for range 2 {
		result := post(3, path, `{"decision":"accept"}`, 200, "transfer")
		if result["id"] != transferID || result["status"] != "accepted" || result["recipientCharUuid"] != recipient {
			t.Fatal(result)
		}
	}
	post(3, path, `{"decision":"reject"}`, 409, "")
}
