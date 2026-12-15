package sheetrules

import (
	"encoding/json"
	"testing"
)

func TestBookTabUsesEffectiveAbilityWithoutSpells(t *testing.T) {
	var result Result
	data := Dispatch([]byte(`{"version":1,"system":"DND5","entries":{},"tabs":{"a":{"ability":4,"fixed":17},"b":{"ability":4,"attackBonus":2,"saveBonus":-1}},"values":{"lvl":{"level":5},"INT":{"value":{"base":12}},"prof_bonus":{"auto":true},"states":[{"effect_id":42,"params":{"mind":19}}]},"effects":{"42":{"derived_effects":[{"kind":"ability_minimum","ability_ids":[4],"value_parameter":"mind"}]}}}`))
	if err := json.Unmarshal(data, &result); err != nil || result.Tabs["a"].Attack != 7 || result.Tabs["a"].Save != 15 || result.Tabs["b"].Attack != 9 || result.Tabs["b"].Save != 14 {
		t.Fatalf("%s %v", data, err)
	}
}
