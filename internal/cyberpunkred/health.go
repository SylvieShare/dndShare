package cyberpunkred

func MaximumHP(v map[string]any) int {
	return maximumHP(v, activeBonuses(v, nil, "check"))
}

func maximumHP(v map[string]any, bonuses map[string]int) int {
	stats := object(v["stats"])
	body, will := num(stats["BODY"]), num(stats["WILL"])+bonuses["stat:WILL"]
	body = augmentedBody(v, body, true)
	return 10 + 5*((max(1, body)+max(1, will)+1)/2)
}

func augmentedBody(v map[string]any, body int, forHealth bool) int {
	lace, frame := 0, 0
	for _, raw := range array(object(v["cyberware"])["installations"]) {
		e := object(raw)
		key := str(e["key"])
		// An implanted frame still contributes to maximum HP while disabled.
		if e["disabled"] == true && !(forHealth && (key == "cyberware-implanted-linear-frame-sigma" || key == "cyberware-implanted-linear-frame-beta")) {
			continue
		}
		switch key {
		case "cyberware-grafted-muscle-and-bone-lace":
			lace++
		case "cyberware-implanted-linear-frame-sigma":
			frame = max(frame, 12)
		case "cyberware-implanted-linear-frame-beta":
			frame = max(frame, 14)
		}
	}
	if lace > 0 {
		body = min(10, body+2*lace)
	}
	return max(body, frame)
}

// HealthSummary computes the public numbers from the full sheet before the
// caller strips private stats, implants, medication, and injury records.
func HealthSummary(values map[string]any) (int, int, bool) {
	stats := object(values["stats"])
	health := object(values["health"])
	if stats["BODY"] == nil || stats["WILL"] == nil || health["current"] == nil {
		return 0, 0, false
	}
	current := num(health["current"])
	if health["dead"] == true {
		current = 0
	}
	return current, MaximumHP(values), true
}
