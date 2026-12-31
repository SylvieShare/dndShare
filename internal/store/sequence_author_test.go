package store

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestAuthorSequenceOmitsMasterData(t *testing.T) {
	raw := json.RawMessage(`{"private":"secret","impacts":[{"damage":"secret"}],"sequence":{
        "revision":4,"requests":{"mine":"secret","other":"secret"},
        "hits":[{"status":"choice","target":{"name":"secret","hp":30},"attack":{"private":"secret"},
        "choices":[{"id":2,"value":3}],"impacts":[{"before":"secret"}]}]}}`)
	for _, ack := range []string{"", "mine", "missing"} {
		got, err := authorSequenceData(raw, ack)
		if err != nil || strings.Contains(string(got), "secret") || strings.Contains(string(got), "other") {
			t.Fatalf("unexpected projection %s: %v", got, err)
		}
		var result map[string]any
		if err = json.Unmarshal(got, &result); err != nil {
			t.Fatal(err)
		}
		seq := object(result["sequence"])
		hit := object(array(seq["hits"])[0])
		if hit["status"] != "choice" || len(array(hit["choices"])) != 1 || hit["impacts"] != nil || hit["attack"] != nil {
			t.Fatalf("wrong hit %v", hit)
		}
		if (object(seq["requests"])["mine"] == true) != (ack == "mine") || (ack != "mine" && seq["requests"] != nil) {
			t.Fatalf("unexpected acknowledgement %v", seq["requests"])
		}
	}
}
