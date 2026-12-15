package sheetrules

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

type Pool struct {
	Level     int    `json:"level"`
	Total     int    `json:"total"`
	Value     int    `json:"value"`
	Short     bool   `json:"short"`
	Long      bool   `json:"long"`
	ShortAt   *int   `json:"shortAt"`
	Partial   int    `json:"partial"`
	PartialAt *int   `json:"partialAt"`
	Dawn      string `json:"dawn"`
}

type Recovery struct {
	HitDice        int                     `json:"hitDice"`
	NextExhaustion int                     `json:"nextExhaustion"`
	Pools          map[string]PoolRecovery `json:"pools"`
}

type PoolRecovery struct {
	OnShort   int  `json:"onShort"`
	OnLong    int  `json:"onLong"`
	FullShort bool `json:"fullShort"`
	FullLong  bool `json:"fullLong"`
	AtDawn    int  `json:"atDawn"`
	DawnLimit int  `json:"dawnLimit"`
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
		cap := max(0, row.Total)
		value := max(0, min(cap, row.Value))
		r := PoolRecovery{OnShort: value, OnLong: value, AtDawn: value}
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
