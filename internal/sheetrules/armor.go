package sheetrules

import "sort"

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

// Source indexes refer to Gear.Features. Only effective rules are returned,
// ordered as in the input, even when two groups have the same maximum.
type Movement struct {
	Bonuses    []int `json:"bonuses"`
	Multiplier int   `json:"multiplierIndex"`
	Exhaustion int   `json:"exhaustionPenalty"`
}

type Defense struct {
	Movement    Movement `json:"movement"`
	Body        int      `json:"body"`
	Shield      int      `json:"shield"`
	Formula     int      `json:"formula"`
	Base        int      `json:"base"`
	ShieldBonus int      `json:"shieldBonus"`
	Minimum     int      `json:"minimum"`
	Bonuses     []int    `json:"bonuses"`
	Penalty     int      `json:"penalty"`
	Total       int      `json:"total"`
}

func (c Caster) defense(values map[string]any, p Profile) (Defense, int) {
	g := p.Gear
	dex := c.Scores[1].Modifier
	d := Defense{Movement: Movement{Bonuses: []int{}, Multiplier: -1}, Body: -1, Shield: -1, Formula: -1, Base: 10 + dex, Bonuses: []int{}}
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
		d.Movement.Exhaustion = 5 * number(object(values["exhaustion"])["level"])
		movement -= d.Movement.Exhaustion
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
			if rule.Value > multiplier {
				multiplier = rule.Value
				d.Movement.Multiplier = i
			}
		case "speed_bonus":
			value := int(rule.Value)
			if rule.Group == "" {
				if value != 0 {
					d.Movement.Bonuses = append(d.Movement.Bonuses, i)
				}
			} else if previous, ok := groups[rule.Group]; value > 0 && (!ok || value > int(g.Features[previous].Value)) {
				groups[rule.Group] = i
			}
		}
	}
	for _, i := range groups {
		d.Movement.Bonuses = append(d.Movement.Bonuses, i)
	}
	sort.Ints(d.Movement.Bonuses)
	for _, i := range d.Movement.Bonuses {
		movement += int(g.Features[i].Value)
	}
	d.Total = max(d.Total, d.Minimum)
	return d, int(float64(max(0, movement)) * multiplier)
}
