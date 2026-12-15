package sheetrules

import "math"

// Indices refer to the immutable candidate arrays, never to persistent item IDs.
type Gear struct {
	Items          []ArmorItem     `json:"items"`
	Formulas       []Formula       `json:"formulas"`
	Features       []EquipmentRule `json:"features"`
	IgnoreStrength bool            `json:"ignoreStrength"`
	Manual         int             `json:"manual"`
}
type ArmorItem struct {
	Base     int  `json:"base"`
	UseDex   bool `json:"useDex"`
	Cap      *int `json:"cap"`
	Shield   bool `json:"shield"`
	Heavy    bool `json:"heavy"`
	Strength int  `json:"strength"`
	Trained  bool `json:"trained"`
}
type Formula struct {
	Base        int   `json:"base"`
	Abilities   []int `json:"abilities"`
	AllowShield bool  `json:"allowShield"`
}
type EquipmentRule struct {
	Kind     string  `json:"kind"`
	Value    float64 `json:"value"`
	Group    string  `json:"group"`
	NoArmor  bool    `json:"noArmor"`
	Armor    bool    `json:"armor"`
	NoHeavy  bool    `json:"noHeavy"`
	NoShield bool    `json:"noShield"`
}
type Defense struct {
	Body        int   `json:"body"`
	Shield      int   `json:"shield"`
	Formula     int   `json:"formula"`
	Base        int   `json:"base"`
	ShieldBonus int   `json:"shieldBonus"`
	Minimum     int   `json:"minimum"`
	Bonuses     []int `json:"bonuses"`
	Penalty     int   `json:"penalty"`
	Total       int   `json:"total"`
}

func (c Caster) defense(values map[string]any, p Profile) (Defense, int) {
	g := p.Gear
	dex := c.Scores[1].Modifier
	d := Defense{Body: -1, Shield: -1, Formula: -1, Base: 10 + dex, Bonuses: []int{}}
	for i, item := range g.Items {
		value := item.Base
		if item.Shield {
			if p.Edition == "2024" && !item.Trained {
				value = 0
			}
			if d.Shield < 0 || value > d.ShieldBonus {
				d.Shield = i
				d.ShieldBonus = value
			}
		} else {
			if item.UseDex {
				bonus := dex
				if item.Cap != nil {
					bonus = min(bonus, *item.Cap)
				}
				value += bonus
			}
			if d.Body < 0 || value > d.Base {
				d.Body = i
				d.Base = value
			}
		}
	}
	heavy := false
	if d.Body < 0 {
		for i, formula := range g.Formulas {
			if d.Shield >= 0 && !formula.AllowShield {
				continue
			}
			value := formula.Base
			for _, id := range formula.Abilities {
				if id > 0 && id <= 6 {
					value += c.Scores[id-1].Modifier
				}
			}
			if d.Formula < 0 || value > d.Base {
				d.Base = value
				d.Formula = i
			}
		}
	} else {
		item := g.Items[d.Body]
		heavy = item.Heavy
		if !g.IgnoreStrength && item.Strength > c.Scores[0].Total {
			d.Penalty = 10
		}
	}
	d.Total = d.Base + d.ShieldBonus + g.Manual
	speed := object(values["speed"])
	movement := number(speed["base"]) + bonuses(speed["bonuses"]) - d.Penalty
	if p.Edition == "2024" {
		movement -= 5 * number(object(values["exhaustion"])["level"])
	}
	groups := map[string]int{}
	multiplier := 1.0
	for i, rule := range g.Features {
		if rule.Armor && d.Body < 0 || rule.NoArmor && d.Body >= 0 || rule.NoHeavy && heavy || rule.NoShield && d.Shield >= 0 {
			continue
		}
		switch rule.Kind {
		case "armor_bonus":
			d.Bonuses = append(d.Bonuses, i)
			d.Total += int(rule.Value)
		case "armor_minimum":
			d.Minimum = max(d.Minimum, int(rule.Value))
		case "speed_multiplier":
			multiplier = math.Max(multiplier, rule.Value)
		case "speed_bonus":
			if rule.Group == "" {
				movement += int(rule.Value)
			} else {
				groups[rule.Group] = max(groups[rule.Group], int(rule.Value))
			}
		}
	}
	for _, value := range groups {
		movement += value
	}
	d.Total = max(d.Total, d.Minimum)
	return d, int(float64(max(0, movement)) * multiplier)
}
