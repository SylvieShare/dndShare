// Package sheetrules contains deterministic D&D calculations. It has no
// dependency on the store, transport, clock or user interface.
package sheetrules

import (
	"encoding/json"
	"fmt"
	"math"
	"strconv"
)

const Version = 1

var statKeys = [...]string{"STR", "DEX", "CON", "INT", "WIS", "CHA"}

// Input is a projection. Never send a complete character to the mobile or web bridge.
type Input struct {
	Profile *Profile                  `json:"profile,omitempty"`
	Version int                       `json:"version"`
	Values  map[string]any            `json:"values"`
	Effects map[string]map[string]any `json:"effects"`
	Entries map[string]Entry          `json:"entries"`
}

type Entry struct {
	Ability     int `json:"ability"`
	AttackBonus int `json:"attackBonus"`
	SaveBonus   int `json:"saveBonus"`
	Fixed       int `json:"fixed"`
}

type Score struct {
	Base     int `json:"base"`
	Bonus    int `json:"bonus"`
	Minimum  int `json:"minimum"`
	Total    int `json:"total"`
	Modifier int `json:"modifier"`
}

type Caster struct {
	Proficiency int      `json:"proficiency"`
	Scores      [6]Score `json:"scores"`
}

type Spell struct {
	Modifier   int `json:"modifier"`
	Attack     int `json:"attack"`
	Calculated int `json:"calculated"`
	Save       int `json:"save"`
}

type Result struct {
	Metrics *Metrics         `json:"metrics,omitempty"`
	Version int              `json:"version"`
	Caster  Caster           `json:"caster"`
	Spells  map[string]Spell `json:"spells"`
}

func object(v any) map[string]any { m, _ := v.(map[string]any); return m }
func list(v any) []any            { a, _ := v.([]any); return a }
func text(v any) string           { s, _ := v.(string); return s }
func integer(v any, def int) int {
	switch n := v.(type) {
	case int:
		return n
	case int64:
		return int(n)
	case float64:
		if math.Trunc(n) == n && math.Abs(n) <= math.MaxInt32 {
			return int(n)
		}
	case string:
		if i, err := strconv.ParseInt(n, 10, 32); err == nil {
			return int(i)
		}
	}
	return def
}
func number(v any) int { return integer(v, 0) }
func bonuses(v any) int {
	total := 0
	for _, b := range list(v) {
		if row := object(b); row != nil {
			b = row["value"]
		}
		total += number(b)
	}
	return total
}

func (c Caster) Spell(entry Entry) Spell {
	mod := 0
	if entry.Ability >= 1 && entry.Ability <= len(c.Scores) {
		mod = c.Scores[entry.Ability-1].Modifier
	}
	base := c.Proficiency + mod
	dc := 8 + base + entry.SaveBonus
	save := dc
	if entry.Fixed >= 1 && entry.Fixed <= 100 {
		save = entry.Fixed
	}
	return Spell{Modifier: mod, Attack: base + entry.AttackBonus, Calculated: dc, Save: save}
}

// Abilities are one-based in the catalogue. A derived minimum is a floor,
// never an additive bonus. Already applied permanent bonuses live in value.
func Evaluate(values map[string]any, effects map[string]map[string]any) (Caster, error) {
	var c Caster
	prof := object(values["prof_bonus"])
	level := min(20, max(1, number(object(values["lvl"])["level"])))
	c.Proficiency = 2 + (level-1)/4
	if prof["auto"] == false {
		c.Proficiency = integer(prof["v"], 2)
	}
	c.Proficiency += bonuses(prof["bonuses"])
	for i, key := range statKeys {
		raw := object(values[key])["value"]
		base := integer(raw, 10)
		if row := object(raw); row != nil {
			base = integer(row["base"], 10) + bonuses(row["bonuses"])
		}
		if raw == nil {
			base = 10 + 2*number(object(values["stats"])[strconv.Itoa(i+1)])
		}
		c.Scores[i].Base = base
	}
	for _, raw := range list(values["states"]) {
		state := object(raw)
		id := number(state["effect_id"])
		if state["external_only"] == true || id <= 0 {
			continue
		}
		item, ok := effects[strconv.Itoa(id)]
		if !ok || item == nil {
			return Caster{}, fmt.Errorf("missing effect %d", id)
		}
		params := object(state["params"])
		phase := text(params["damage_phase"])
		if item["ongoing_damage"] != nil && phase != "turn_damage" && phase != "turn_save" {
			continue
		}
		for _, v := range list(item["derived_effects"]) {
			rule := object(v)
			kind := text(rule["kind"])
			if kind != "ability_minimum" && kind != "ability_bonus" {
				continue
			}
			if name := text(rule["target_parameter"]); name != "" && (params[name] == nil || params[name] == "") {
				continue
			}
			value := number(rule["value"])
			if name := text(rule["value_parameter"]); name != "" {
				value = number(params[name])
			}
			var applied [6]bool
			for _, ability := range list(rule["ability_ids"]) {
				if ref := object(ability); ref != nil {
					ability = ref["id"]
				}
				index := number(ability) - 1
				if index < 0 || index >= len(c.Scores) || applied[index] {
					continue
				}
				applied[index] = true
				score := &c.Scores[index]
				if kind == "ability_minimum" {
					score.Minimum = max(score.Minimum, value)
				} else {
					score.Bonus += value
				}
			}
		}
	}
	for i := range c.Scores {
		s := &c.Scores[i]
		s.Total = s.Base + s.Bonus
		if s.Minimum > 0 {
			s.Total = max(s.Total, s.Minimum)
		}
		s.Modifier = int(math.Floor(float64(s.Total-10) / 2))
	}
	return c, nil
}

// Dispatch is the only byte boundary. The server calls Evaluate directly.
func Dispatch(input []byte) []byte {
	var req Input
	if json.Unmarshal(input, &req) != nil || req.Version != Version || req.Values == nil || req.Entries == nil {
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
	for key, entry := range req.Entries {
		result.Spells[key] = caster.Spell(entry)
	}
	data, _ := json.Marshal(result)
	return data
}
