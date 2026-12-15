package sheetrules

import (
	"encoding/json"
	"os"
	"testing"
)

func TestVampireProjection(t *testing.T) {
	data, err := os.ReadFile("testdata/vampire.json")
	if err != nil {
		t.Fatal(err)
	}
	var result struct {
		Version int
		Vampire Vampire
	}
	if err = json.Unmarshal(Dispatch(data), &result); err != nil || result.Version != Version {
		t.Fatalf("bridge: %v", err)
	}
	v := result.Vampire
	if v.Earned == nil || *v.Earned != 129 || v.Available == nil || *v.Available != 114 || v.Current != 5 || v.Maximum != 5 || v.LastWound != 4 {
		t.Fatalf("totals %+v", v)
	}
	expected := [7]string{"lethal", "aggravated", "", "bashing", "lethal", "bashing", "bashing"}
	if v.NextMarks != expected {
		t.Fatal(v.NextMarks)
	}
	malformed := EvaluateVampire(map[string]any{"xp_total": map[string]any{"base": "?"}})
	if malformed.Earned != nil || malformed.Available != nil || malformed.Maximum != 20 || malformed.LastWound != -1 {
		t.Fatal(malformed)
	}
	maxed := EvaluateVampire(map[string]any{"xp_total": map[string]any{"base": 2147483647, "bonuses": []any{3}}})
	if *maxed.Available != 2147483650 {
		t.Fatal("score overflow")
	}
}
