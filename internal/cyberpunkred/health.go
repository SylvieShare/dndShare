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
