package store

func spellSaveEvent(data map[string]any, dc int) map[string]any {
	rule := object(data["damage"])
	if rule["save_manual"] == true {
		return nil
	}
	id := map[string]int{"str": 1, "dex": 2, "con": 3, "int": 4, "wis": 5, "cha": 6}[textValue(rule["save_ability"])]
	if id == 0 {
		return nil
	}
	return map[string]any{"ability": id, "dc": dc, "onSuccess": rule["save_effect"], "condition": rule["save_condition"], "results": []any{}}
}
