package cyberpunkred

import (
	"math"
	"strings"
)

// Project receives only referenced catalogue facts. Server rolls always
// resolve the authoritative stat and skill from their own dictionaries.
type SheetInput struct {
	Facts  map[string]map[string]any `json:"facts"`
	Skills map[string]string         `json:"skills"`
}

type Sheet struct {
	Stats      map[string]int `json:"stats"`
	Bases      map[string]int `json:"bases"`
	Maximum    int            `json:"maximum"`
	Wound      string         `json:"wound"`
	Penalty    int            `json:"penalty"`
	Initiative int            `json:"initiative"`
}

func effectiveStats(v map[string]any, facts map[string]map[string]any, bonuses map[string]int) (map[string]int, bool) {
	stats := object(v["stats"])
	effective := map[string]int{}
	for k, x := range stats {
		n := num(x)
		if n < 0 || n > 100 {
			return nil, false
		}
		effective[k] = n
	}
	for key := range effective {
		if key != "BODY" {
			minimum := 0
			if key == "MOVE" && bonuses["stat:"+key] < 0 {
				minimum = 1 // Injury/NET loss precedes armor, which can immobilize at zero.
			}
			effective[key] = max(minimum, effective[key]+bonuses["stat:"+key])
		}
	}
	lace, frame := 0, 0
	for _, value := range array(object(v["cyberware"])["installations"]) {
		e := object(value)
		if e["disabled"] == true {
			continue
		}
		switch str(e["key"]) {
		case "cyberware-grafted-muscle-and-bone-lace":
			lace++
		case "cyberware-implanted-linear-frame-sigma":
			frame = max(frame, 12)
		case "cyberware-implanted-linear-frame-beta":
			frame = max(frame, 14)
		}
	}
	if lace > 0 {
		effective["BODY"] = min(10, effective["BODY"]+lace*2)
	}
	effective["BODY"] = max(effective["BODY"], frame)
	effective["EMP"] = max(0, min(effective["EMP"], int(math.Floor(float64(num(object(v["humanity"])["current"]))/10))))
	penalty := 0
	entries := array(object(v["inventory"])["entries"])
	for _, entry := range entries {
		e := object(entry)
		if e["equipped"] == true {
			f := facts[str(e["key"])]
			penalty = max(penalty, int(math.Abs(float64(num(f["penalty"])))))
		}
	}
	for _, key := range []string{"REF", "DEX", "MOVE"} {
		effective[key] = max(0, effective[key]-penalty)
	}

	return effective, true
}

func skillBase(v map[string]any, effective, bonuses map[string]int, key, stat string) int {
	solo := object(find(v["roles"], "key", "solo")["choices"])
	roleRank := func(id string) int { return num(find(v["roles"], "key", id)["rank"]) }
	base := effective[stat]
	base += bonuses[key]
	if key == "perception" {
		base += num(solo["threatDetection"]) + bonuses["perception-hearing"] + bonuses["perception-sight"]
	}
	if key == "trading" {
		base += roleRank("fixer")
	}
	if strings.Contains("|drive-land-vehicle|pilot-air-vehicle|pilot-sea-vehicle|air-vehicle-tech|land-vehicle-tech|sea-vehicle-tech|", "|"+key+"|") {
		base += roleRank("nomad")
	}

	return base
}

func woundPenalty(v map[string]any, bonuses map[string]int) int {
	current := num(object(v["health"])["current"])
	if current <= 0 {
		return 4
	}
	if current < (maximumHP(v, bonuses)+1)/2 && bonuses["pain-suppression"] <= 0 {
		return 2
	}
	return 0
}

func Project(v map[string]any, input SheetInput) (Sheet, bool) {
	bonuses := activeBonuses(v, input.Facts, "check")
	effective, ok := effectiveStats(v, input.Facts, bonuses)
	if !ok {
		return Sheet{}, false
	}
	out := Sheet{Stats: effective, Bases: map[string]int{}, Maximum: maximumHP(v, bonuses), Penalty: woundPenalty(v, bonuses)}
	current := num(object(v["health"])["current"])
	switch {
	case current <= 0:
		out.Wound = "mortal"
	case current < (out.Maximum+1)/2:
		out.Wound = "serious"
	case current < out.Maximum:
		out.Wound = "light"
	default:
		out.Wound = "healthy"
	}
	initBonuses := activeBonuses(v, input.Facts, "initiative")
	initStats, _ := effectiveStats(v, input.Facts, initBonuses)
	out.Initiative = initStats["REF"] + num(object(find(v["roles"], "key", "solo")["choices"])["initiative"]) + initBonuses["initiative"]
	for key, stat := range input.Skills {
		out.Bases[key] = skillBase(v, effective, bonuses, key, stat) + bonuses["all-actions"] - out.Penalty
	}
	return out, true
}
