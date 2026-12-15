package sheetrules

import (
	"math"
	"strconv"
)

// Vampire is independent of D&D: the bridge receives counters only. Labels,
// notes and the rest of the character never cross this boundary.
type Vampire struct {
	Current   int       `json:"current"`
	Maximum   int       `json:"maximum"`
	Earned    *int64    `json:"earned"`
	Spent     *int64    `json:"spent"`
	Available *int64    `json:"available"`
	NextMarks [7]string `json:"nextMarks"`
	LastWound int       `json:"lastWound"`
}

func points(raw any) *int64 {
	var total int64
	add := func(v any) bool {
		if v == nil {
			return true
		}
		switch n := v.(type) {
		case float64:
			if math.Trunc(n) != n || n < math.MinInt32 || n > math.MaxInt32 {
				return false
			}
			total += int64(n)
		case int:
			total += int64(n)
		case string:
			i, err := strconv.ParseInt(n, 10, 32)
			if err != nil {
				return false
			}
			total += i
		default:
			return false
		}
		return true
	}
	if row := object(raw); row != nil {
		if !add(row["base"]) {
			return nil
		}
		if row["bonuses"] != nil && list(row["bonuses"]) == nil {
			return nil
		}
		for _, value := range list(row["bonuses"]) {
			if bonus := object(value); bonus != nil {
				var present bool
				value, present = bonus["value"]
				if !present {
					return nil
				}
			}
			if !add(value) {
				return nil
			}
		}
	} else if !add(raw) {
		return nil
	}
	return &total
}

func EvaluateVampire(values map[string]any) Vampire {
	pool := object(values["blood_pool"])
	result := Vampire{Maximum: max(1, integer(pool["max"], 20)), LastWound: -1,
		Earned: points(values["xp_total"]), Spent: points(values["xp_spent"])}
	result.Current = max(0, min(result.Maximum, number(pool["current"])))
	if result.Earned != nil && result.Spent != nil {
		available := *result.Earned - *result.Spent
		result.Available = &available
	}
	marks := list(values["health"])
	for i := range result.NextMarks {
		current := ""
		if i < len(marks) {
			current = text(marks[i])
		}
		switch current {
		case "":
			result.NextMarks[i] = "bashing"
		case "bashing":
			result.NextMarks[i] = "lethal"
		case "lethal":
			result.NextMarks[i] = "aggravated"
		case "aggravated":
			result.NextMarks[i] = ""
		default:
			continue
		}
		if current != "" {
			result.LastWound = i
		}
	}
	return result
}
