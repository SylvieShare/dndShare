package sheetrules

import (
	"dndshare/internal/cyberpunkred"
	"encoding/json"
)

// Input is a projection. Never send a complete character to the mobile or web bridge.
type Input struct {
	Red         *cyberpunkred.SheetInput  `json:"red,omitempty"`
	Advancement *AdvancementInput         `json:"advance,omitempty"`
	System      string                    `json:"system"`
	Profile     *Profile                  `json:"profile,omitempty"`
	Version     int                       `json:"version"`
	Values      map[string]any            `json:"values"`
	Effects     map[string]map[string]any `json:"effects"`
	Tabs        map[string]Entry          `json:"tabs,omitempty"`
	Entries     map[string]Entry          `json:"entries"`
}

type Result struct {
	Metrics *Metrics         `json:"metrics,omitempty"`
	Version int              `json:"version"`
	Caster  Caster           `json:"caster"`
	Tabs    map[string]Spell `json:"tabs,omitempty"`
	Spells  map[string]Spell `json:"spells"`
}

// Dispatch is the only byte boundary. The server calls Evaluate directly.
func Dispatch(input []byte) []byte {
	var req Input
	if json.Unmarshal(input, &req) != nil || req.Version != Version || req.Values == nil {
		return []byte(`{"error":"invalid_input"}`)
	}
	if req.System == "CYBERPUNK_RED" && req.Red != nil {
		sheet, ok := cyberpunkred.Project(req.Values, *req.Red)
		if !ok {
			return []byte(`{"error":"invalid_stats"}`)
		}
		data, _ := json.Marshal(struct {
			Version int                `json:"version"`
			Red     cyberpunkred.Sheet `json:"red"`
		}{Version, sheet})
		return data
	}
	if req.System == "DND5" && req.Advancement != nil {
		data, _ := json.Marshal(struct {
			Version int         `json:"version"`
			Advance Advancement `json:"advance"`
		}{Version, Advance(req.Values, *req.Advancement)})
		return data
	}
	if req.System == "VTM20" {
		data, _ := json.Marshal(struct {
			Version int     `json:"version"`
			Vampire Vampire `json:"vampire"`
		}{Version, EvaluateVampire(req.Values)})
		return data
	}
	if req.System != "DND5" || req.Entries == nil {
		return []byte(`{"error":"invalid_input"}`)
	}
	caster, err := Evaluate(req.Values, req.Effects)
	if err != nil {
		return []byte(`{"error":"missing_effect"}`)
	}
	result := Result{Version: Version, Caster: caster, Spells: make(map[string]Spell, len(req.Entries))}
	if req.Profile != nil {
		metrics := caster.Metrics(req.Values, *req.Profile)
		result.Metrics = &metrics
	}
	if len(req.Tabs) > 0 {
		result.Tabs = make(map[string]Spell, len(req.Tabs))
		for key, entry := range req.Tabs {
			entry.Fixed = 0
			result.Tabs[key] = caster.Spell(entry)
		}
	}
	for key, entry := range req.Entries {
		result.Spells[key] = caster.Spell(entry)
	}
	data, _ := json.Marshal(result)
	return data
}
