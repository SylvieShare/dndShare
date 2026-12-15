package sheetrules

import "math"

// Recovery describes changes available to this exact sheet revision. Dice
// are consumed only when the user confirms the action, never on a read.
type RestInput struct {
	Dice      []DicePool      `json:"dice"`
	Resources map[string]Pool `json:"resources"`
}

type DicePool struct {
	Total int `json:"total"`
	Used  int `json:"used"`
}

// A formula describes the permanent source of a limit. Current status bonuses
// affect checks and spells but cannot mint charges on activation.
type ResourceFormula struct {
	Ability    int     `json:"ability"`
	Multiplier float64 `json:"multiplier"`
	Bonus      float64 `json:"bonus"`
	Minimum    int     `json:"minimum"`
}

type Pool struct {
	Formula   *ResourceFormula `json:"formula,omitempty"`
	Level     int              `json:"level"`
	Total     int              `json:"total"`
	Value     int              `json:"value"`
	Short     bool             `json:"short"`
	Long      bool             `json:"long"`
	ShortAt   *int             `json:"shortAt"`
	Partial   int              `json:"partial"`
	PartialAt *int             `json:"partialAt"`
	Dawn      string           `json:"dawn"`
}

type Recovery struct {
	HitDice        int                     `json:"hitDice"`
	NextExhaustion int                     `json:"nextExhaustion"`
	Pools          map[string]PoolRecovery `json:"pools"`
}

type PoolRecovery struct {
	Maximum   int  `json:"maximum"`
	OnShort   int  `json:"onShort"`
	OnLong    int  `json:"onLong"`
	FullShort bool `json:"fullShort"`
	FullLong  bool `json:"fullLong"`
	AtDawn    int  `json:"atDawn"`
	DawnLimit int  `json:"dawnLimit"`
}

func (row Pool) maximum(values map[string]any) int {
	f := row.Formula
	if f == nil {
		return max(0, row.Total)
	}
	base := row.Level
	multiplier := f.Multiplier
	if f.Ability != 0 {
		if f.Ability < 1 || f.Ability > len(statKeys) {
			return 0
		}
		raw := object(values[statKeys[f.Ability-1]])["value"]
		score := integer(raw, 10)
		if value := object(raw); value != nil {
			score = integer(value["base"], 10) + bonuses(value["bonuses"])
		}
		base = int(math.Floor((float64(score) - 10) / 2))
		if multiplier == 0 {
			multiplier = 1
		}
	}
	value := math.Floor(float64(base)*multiplier + f.Bonus)
	return max(0, f.Minimum, int(min(value, float64(math.MaxInt32))))
}

func recovery(values map[string]any, profile Profile) Recovery {
	out := Recovery{Pools: map[string]PoolRecovery{}, NextExhaustion: max(0, number(object(values["exhaustion"])["level"])-1)}
	total, used := 0, 0
	for _, die := range profile.Rest.Dice {
		if die.Total > 0 {
			total += die.Total
			used += min(die.Total, max(0, die.Used))
		}
	}
	out.HitDice = used
	if profile.Edition != "2024" {
		out.HitDice = min(used, max(1, total/2))
	}
	for id, row := range profile.Rest.Resources {
		cap := row.maximum(values)
		value := max(0, min(cap, row.Value))
		r := PoolRecovery{Maximum: cap, OnShort: value, OnLong: value, AtDawn: value}
		r.FullShort = row.Short || row.ShortAt != nil && row.Level >= *row.ShortAt
		r.FullLong = r.FullShort || row.Long
		if r.FullLong {
			r.OnLong = cap
		}
		if r.FullShort {
			r.OnShort = cap
		} else if row.PartialAt == nil || row.Level >= *row.PartialAt {
			r.OnShort += min(cap-value, max(0, row.Partial))
		}
		switch row.Dawn {
		case "full":
			r.AtDawn = cap
		case "roll":
			r.DawnLimit = cap - value
		}
		out.Pools[id] = r
	}
	return out
}
