package store

import (
	"encoding/json"
	"testing"
)

func TestParticipantMaximumUsesOnlyActiveOwnedSources(t *testing.T) {
	var values map[string]any
	if err := json.Unmarshal([]byte(`{
        "hp":{"current":7,"max":{"base":20,"bonuses":[{"value":-1}]}},
        "lvl":{"level":5},"classes":[{"id":11,"level":2},{"id":12,"level":3}],
        "abilities_race":[{"id":1}],"abilities_class":[{"id":2}],
        "abilities_feats":[{"id":3,"requirements_met":false},{"id":4}],
        "weapon":[{"magic_item_id":5,"params":{"magic":{"attuned":true}}}],
        "items":{"equipped":[{"item_id":5}],"sections":[{"items":[{"item_id":6},{"item_id":6,"count":0},{"item_id":6,"params":{"magic":{"lost":true}}}]}]}
    }`), &values); err != nil {
		t.Fatal(err)
	}
	actor := SessionParticipantData{UserID: 8, TemplateName: "DND5", Data: map[string]any{"values": values}}
	source := func(kind int, raw string) applicationRuleItem {
		var item applicationRuleItem
		if err := json.Unmarshal([]byte(raw), &item.data); err != nil {
			t.Fatal(err)
		}
		item.kind = kind
		return item
	}
	hidden := source(7, `{"hp_bonuses":[{"base":100}]}`)
	other := int64(9)
	hidden.owner = &other
	items := map[int64]applicationRuleItem{
		1: source(3, `{"hp_bonuses":[{"per_level":1},{"base":50,"level":6}]}`),
		2: source(4, `{"class_ids":[11],"hp_bonuses":[{"per_level":2}]}`),
		3: source(7, `{"hp_bonuses":[{"base":10}]}`), 4: hidden,
		5: source(19, `{"activation":"equipped","attunement":"required","hp_bonuses":[{"base":2}]}`),
		6: source(19, `{"activation":"carried","attunement":"none","hp_bonuses":[{"base":1}]}`),
	}
	candidates := ruleCandidates(values)
	got := participantMaximum(actor, candidates, items)
	if got == nil || *got != 19+5+4+2+1 {
		t.Fatalf("unexpected maximum %v", got)
	}
	if participantMaximum(actor, candidates, nil) != nil {
		t.Fatal("missing catalogue invented a bonus")
	}
	actor.UserID = other
	if own := participantMaximum(actor, candidates, items); own == nil || *own != *got+100 {
		t.Fatal("missing personal bonus")
	}
}
