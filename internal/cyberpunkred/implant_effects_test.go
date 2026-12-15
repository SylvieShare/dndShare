package cyberpunkred

import (
	"encoding/json"
	"testing"
)

func TestDisabledImplantsAcrossSheetAndRoll(t *testing.T) {
	for _, tc := range []struct {
		key                    string
		disabled               bool
		body, maximum, penalty int
	}{
		{"cyberware-grafted-muscle-and-bone-lace", true, 6, 40, 0},
		{"cyberware-grafted-muscle-and-bone-lace", false, 8, 45, 2},
		{"cyberware-implanted-linear-frame-sigma", true, 6, 55, 2},
		{"cyberware-implanted-linear-frame-beta", false, 14, 60, 2},
	} {
		var doc map[string]any
		if err := json.Unmarshal(testCharacter(), &doc); err != nil {
			t.Fatal(err)
		}
		v := object(doc["values"])
		stats := object(v["stats"])
		stats["BODY"], stats["WILL"], stats["EMP"] = 6, 6, 6
		v["cyberware"] = map[string]any{"installations": []any{map[string]any{"key": tc.key, "disabled": tc.disabled}}}
		v["humanity"] = map[string]any{}
		v["skills"] = []any{map[string]any{"key": "perception", "uid": "watch", "rank": 3}}
		object(v["health"])["current"] = 21
		sheet, ok := Project(v, SheetInput{Skills: map[string]string{"perception": "INT"}})
		if !ok || sheet.Maximum != tc.maximum || MaximumHP(v) != tc.maximum || sheet.Penalty != tc.penalty || sheet.Stats["BODY"] != tc.body || sheet.Stats["EMP"] != 6 {
			t.Fatalf("%+v => %+v", tc, sheet)
		}
		raw, _ := json.Marshal(doc)
		_, roll, err := Resolve(raw, RollRequest{Kind: "check", SkillKey: "perception", SkillUID: "watch"}, nil, fixedDice(4))
		if err != nil || roll.Base != sheet.Bases["perception"]+3 {
			t.Fatalf("%+v roll=%+v %v", tc, roll, err)
		}
		object(v["humanity"])["current"] = 0
		if zero, _ := Project(v, SheetInput{}); zero.Stats["EMP"] != 0 {
			t.Fatal(zero)
		}
	}
}

func TestPairedImplantsNeedTwoEnabledParents(t *testing.T) {
	const key = "cyberware-image-enhance"
	facts := map[string]map[string]any{key: {"paired": true, "bonuses": []any{map[string]any{"target": "perception-sight", "value": 2}}}}
	left := map[string]any{"key": key, "parentUid": "eye1"}
	right := map[string]any{"key": key, "parentUid": "eye2"}
	v := map[string]any{"cyberware": map[string]any{"installations": []any{left, right}}}
	for _, tc := range []struct {
		parent   string
		disabled bool
		want     int
	}{{"eye2", true, 0}, {"eye1", false, 0}, {"eye2", false, 2}, {"eye2", true, 0}} {
		right["parentUid"], right["disabled"] = tc.parent, tc.disabled
		if got := activeBonuses(v, facts, "check")["perception-sight"]; got != tc.want {
			t.Fatalf("%v = %d", tc, got)
		}
	}
}
