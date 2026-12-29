package web

import (
	"math"
	"strconv"
	"strings"

	"dndshare/internal/cyberpunkred"
	"dndshare/internal/store"
)

// Match the sheet's hpMaximum: nonnegative base plus signed integer bonuses.
func participantHP(participant store.SessionParticipantData) (float64, float64, bool) {
	if participant.TemplateName == "CYBERPUNK_RED" {
		current, maximum, known := cyberpunkred.HealthSummary(objectValue(participant.Data, "values"))
		return float64(current), float64(maximum), known
	}
	if participant.TemplateName != "DND5" {
		return 0, 0, false
	}
	hp := objectValue(objectValue(participant.Data, "values"), "hp")
	if participant.HPMaximum != nil {
		maximum := float64(*participant.HPMaximum)
		return healthInteger(hp["current"]), maximum, maximum > 0
	}
	maximumData, _ := hp["max"].(map[string]any)
	if maximumData == nil {
		maximum := math.Max(0, healthInteger(hp["max"]))
		return healthInteger(hp["current"]), maximum, maximum > 0
	}
	maximum := math.Max(0, healthInteger(maximumData["base"]))
	bonuses, _ := maximumData["bonuses"].([]any)
	for _, entry := range bonuses {
		bonus, _ := entry.(map[string]any)
		maximum += healthInteger(bonus["value"])
	}
	maximum = math.Max(0, maximum)
	return healthInteger(hp["current"]), maximum, maximum > 0
}

func healthInteger(value any) float64 {
	var number float64
	if text, ok := value.(string); ok {
		number, _ = strconv.ParseFloat(strings.TrimSpace(text), 64)
	} else {
		number, _ = numberValue(map[string]any{"value": value}, "value")
	}
	if math.IsNaN(number) || math.IsInf(number, 0) {
		return 0
	}
	return math.Trunc(number)
}
