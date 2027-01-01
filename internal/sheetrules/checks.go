package sheetrules

import "math"

// A profile contains eligible sources from a single character revision. The
// caller resolves ownership, choices and catalogue links before the batch.
type Profile struct {
	Rest       RestInput            `json:"rest"`
	Stats      map[string]StatInput `json:"stats"`
	Gear       Gear                 `json:"gear"`
	Initiative []Adjustment         `json:"initiative"`
	HP         []HitPointBonus      `json:"hp"`
	Edition    string               `json:"edition"`
}

type HitPointBonus struct {
	Base     int `json:"base"`
	PerLevel int `json:"perLevel"`
	Level    int `json:"level"`
}

type Adjustment struct {
	Value      int     `json:"value"`
	Modifier   int     `json:"modifier"`
	Multiplier float64 `json:"multiplier"`
	Minimum    *int    `json:"minimum"`
	Untrained  bool    `json:"untrained"`
}

type CheckInput struct {
	Granted         int          `json:"granted"`
	Adjustments     []Adjustment `json:"adjustments"`
	Modes           []string     `json:"modes"`
	ProficientModes []string     `json:"proficientModes"`
}

type StatInput struct {
	Check  []Adjustment          `json:"check"`
	Save   CheckInput            `json:"save"`
	Skills map[string]CheckInput `json:"skills"`
}

type TestValue struct {
	Rank    int `json:"rank"`
	Manual  int `json:"manual"`
	Effects int `json:"effects"`
	Total   int `json:"total"`
	Passive int `json:"passive"`
}

type Stat struct {
	Score
	Check  int                  `json:"check"`
	Save   TestValue            `json:"save"`
	Skills map[string]TestValue `json:"skills"`
}

type Metrics struct {
	ExhaustionRollPenalty int             `json:"exhaustionRollPenalty"`
	InitiativeEffects     []int           `json:"initiativeEffects"`
	Rest                  Recovery        `json:"rest"`
	Stats                 map[string]Stat `json:"stats"`
	Initiative            int             `json:"initiative"`
	Proficiency           int             `json:"proficiency"`
	Maximum               int             `json:"maximum"`
	Speed                 int             `json:"speed"`
	Defense               Defense         `json:"defense"`
}

func (c Caster) adjustments(rules []Adjustment, proficient bool) int {
	total := 0
	for _, row := range rules {
		if row.Untrained && proficient {
			continue
		}
		n := row.Value
		if row.Modifier >= 1 && row.Modifier <= 6 {
			n += c.Scores[row.Modifier-1].Modifier
		}
		n += int(math.Floor(float64(c.Proficiency) * row.Multiplier))
		if row.Minimum != nil {
			n = max(n, *row.Minimum)
		}
		total += n
	}
	return total
}

func (c Caster) check(modifier, rank int, manual any, src CheckInput) TestValue {
	rank = max(0, rank, src.Granted)
	out := TestValue{Rank: rank, Manual: bonuses(manual), Effects: c.adjustments(src.Adjustments, rank > 0)}
	out.Total = modifier + rank*c.Proficiency + out.Manual + out.Effects
	modes := src.Modes
	if rank > 0 {
		modes = src.ProficientModes
	}
	advantage, disadvantage := false, false
	for _, mode := range modes {
		advantage = advantage || mode == "advantage"
		disadvantage = disadvantage || mode == "disadvantage"
	}
	out.Passive = 10 + out.Total
	if advantage != disadvantage {
		if advantage {
			out.Passive += 5
		} else {
			out.Passive -= 5
		}
	}
	return out
}

func MaximumHP(raw any, features []HitPointBonus) int {
	base := number(raw)
	if data := object(raw); data != nil {
		base = number(data["base"]) + bonuses(data["bonuses"])
	}
	for _, bonus := range features {
		base += bonus.Base + bonus.PerLevel*bonus.Level
	}
	return max(0, base)
}

// Modern exhaustion caps penalties at the sixth rules level. Custom sheet
// levels are kept separately so a rest can still remove one stored level.
func modernExhaustion(values map[string]any, edition string) int {
	if edition != "2024" {
		return 0
	}
	return min(6, max(0, number(object(values["exhaustion"])["level"])))
}

func (c Caster) Metrics(values map[string]any, profile Profile) Metrics {
	out := Metrics{Rest: recovery(values, profile), Stats: make(map[string]Stat, 6), Proficiency: c.Proficiency}
	for i, key := range statKeys {
		raw := object(values[key])
		sources := profile.Stats[key]
		stat := Stat{Score: c.Scores[i], Skills: map[string]TestValue{}}
		stat.Check = stat.Modifier + c.adjustments(sources.Check, false)
		save := sources.Save
		if raw["save_up"] == true || save.Granted > 0 {
			save.Granted = 1
		}
		stat.Save = c.check(stat.Modifier, 0, raw["save_bonuses"], save)
		for id, src := range sources.Skills {
			skill := object(object(raw["skills"])[id])
			stat.Skills[id] = c.check(stat.Modifier, number(skill["up"]), skill["bonuses"], src)
		}
		out.Stats[key] = stat
	}
	initiative := object(values["initiative"])
	out.Initiative = integer(values["initiative"], number(initiative["base"])) + bonuses(initiative["bonuses"])
	out.InitiativeEffects = make([]int, len(profile.Initiative))
	for i := range profile.Initiative {
		value := c.adjustments(profile.Initiative[i:i+1], false)
		out.InitiativeEffects[i] = value
		out.Initiative += value
	}
	if initiative["use_dex"] == true {
		out.Initiative += c.Scores[1].Modifier
	}
	out.Maximum = MaximumHP(object(values["hp"])["max"], profile.HP)
	exhaustion := modernExhaustion(values, profile.Edition)
	out.ExhaustionRollPenalty = exhaustion * 2
	out.Defense, out.Speed = c.defense(values, profile, exhaustion)
	return out
}
