package sheetrules

import "testing"

func TestProgressionUsesClassLevelAndPermanentScores(t *testing.T) {
	input := AdvancementInput{Existing: map[string]int{"11": 1}, Classes: map[string]ClassRule{
		"11": {Name: "fighter", Die: 10, Levels: "4, 6; 8"},
		"12": {Name: "paladin", Die: 10},
		"13": {Name: "rogue", Die: 8},
		"14": {Subclass: true, Die: 6},
	}}
	raw := map[string]any{"lvl": map[string]any{"level": 5}, "CON": map[string]any{"value": 6}, "DEX": map[string]any{"value": 13}, "STR": map[string]any{"value": 12}, "states": []any{map[string]any{"effect_id": 42}}}
	result := Advance(raw, input)
	if f := result.Classes["11"]; f.Level != 6 || !f.Improvement || len(f.Missing) > 0 {
		t.Fatal(f)
	}
	if len(result.Classes["12"].Missing) != 2 || len(result.Classes["13"].Missing) > 0 {
		t.Fatal(result.Classes)
	}
	if h := result.Health["10"]; h[0] != 4 || h[1] != 1 || h[10] != 8 {
		t.Fatal(h)
	}
	if result.Health["6"][0] != 2 {
		t.Fatal("subclass die")
	}
	input.Existing["13"] = 3
	multi := Advance(raw, input)
	if multi.Classes["11"].Level != 2 || multi.Classes["11"].Improvement || !multi.Classes["13"].Improvement {
		t.Fatal(multi)
	}
}
