package web

import (
	"encoding/json"
	"strconv"
)

// Match the reference forms consumed by the sheet. A malformed status must
// not hide the rest of the public turn order or resolve to a rounded ID.
func displayStateID(value any) int64 {
	if ref, ok := value.(map[string]any); ok {
		value = ref["id"]
	}
	switch v := value.(type) {
	case string:
		if n, err := strconv.ParseInt(v, 10, 64); err == nil && n > 0 {
			return n
		}
	case float64:
		if v > 0 && v <= 9007199254740991 && float64(int64(v)) == v {
			return int64(v)
		}
	case int64:
		if v > 0 {
			return v
		}
	case int:
		if v > 0 {
			return int64(v)
		}
	}
	return 0
}

type publicStateRefs []int64

func (ids *publicStateRefs) UnmarshalJSON(raw []byte) error {
	var entries []any
	if err := json.Unmarshal(raw, &entries); err != nil {
		return err
	}
	*ids = nil
	for _, entry := range entries {
		if id := displayStateID(entry); id > 0 {
			*ids = append(*ids, id)
		}
	}
	return nil
}

func displayEffectIDs(rows []any) []int64 {
	ids := make([]int64, 0, len(rows))
	for _, entry := range rows {
		status, _ := entry.(map[string]any)
		if id := displayStateID(status["effect_id"]); id > 0 {
			ids = append(ids, id)
		}
	}
	return ids
}

// The display is anonymous. Never pass through player-entered text, private
// drugs, injury details or automation fields from the health document.
func redDisplayConditions(health map[string]any) []publicEncounterState {
	rows, _ := health["conditions"].([]any)
	out := []publicEncounterState{}
	seen := map[string]bool{}
	for _, entry := range rows {
		row, _ := entry.(map[string]any)
		label := ""
		key := stringValue(row, "key")
		switch key {
		case "grappled":
			label = "В захвате"
		case "prone":
			label = "Лёжа"
		case "unconscious":
			label = "Без сознания"
		case "fire2", "fire4", "fire6":
			label = "Горение"
			key = "fire"
		}
		if label != "" && !seen[label] {
			out = append(out, publicEncounterState{Name: label, Code: "red:" + key})
			seen[label] = true
		}
	}
	return out
}
