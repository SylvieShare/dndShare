package cyberpunkred

import (
	"encoding/json"
	"testing"
)

func TestSheetAndRollUseIdenticalBase(t *testing.T) {
	var doc map[string]any
	if err := json.Unmarshal(testCharacter(), &doc); err != nil {
		t.Fatal(err)
	}
	values := object(doc["values"])
	values["skills"] = []any{map[string]any{"key": "perception", "uid": "watch", "rank": 3}}
	values["roles"] = []any{map[string]any{"key": "solo", "rank": 4, "choices": map[string]any{"threatDetection": 2, "initiative": 2}}}
	health := object(values["health"])
	health["current"] = 14
	health["conditions"] = []any{map[string]any{"uid": "up", "key": "focus", "bonuses": []any{map[string]any{"target": "stat:WILL", "value": 2}}}}
	facts := map[string]map[string]any{"focus": {"bonuses": []any{map[string]any{"target": "perception-sight", "value": 2}}}}
	for _, hp := range []int{14, 40, 0} {
		health["current"] = hp
		sheet, ok := Project(values, SheetInput{Facts: facts, Skills: map[string]string{"perception": "INT"}})
		if !ok || sheet.Maximum != 45 {
			t.Fatal(sheet)
		}
		raw, _ := json.Marshal(doc)
		_, roll, err := Resolve(raw, RollRequest{Kind: "check", SkillKey: "perception", SkillUID: "watch"}, facts, fixedDice(4))
		if err != nil || roll.Base != sheet.Bases["perception"]+3 || roll.Base != 13-sheet.Penalty {
			t.Fatalf("hp=%d roll=%+v sheet=%+v err=%v", hp, roll, sheet, err)
		}
		_, init, err := Resolve(raw, RollRequest{Kind: "initiative"}, facts, fixedDice(6))
		if err != nil || init.Base != sheet.Initiative || init.Base != 10 {
			t.Fatal(init, sheet, err)
		}
	}
}
