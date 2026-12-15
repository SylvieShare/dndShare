package sheetrules

import "testing"

func TestRestBoundToEditionLevelAndPool(t *testing.T) {
	minLevel := 3
	p := Profile{Edition: "2014", Rest: RestInput{
		Dice: []DicePool{{Total: 3, Used: 2}, {Total: 2, Used: 2}},
		Resources: map[string]Pool{
			"partial": {Level: 3, Value: 1, Total: 6, Partial: 2, PartialAt: &minLevel, Long: true},
			"low":     {Level: 2, Value: 1, Total: 6, Partial: 2, PartialAt: &minLevel},
			"early":   {Level: 2, Value: 1, Total: 2, ShortAt: &minLevel, Dawn: "roll"},
			"late":    {Level: 3, Value: 0, Total: 2, ShortAt: &minLevel, Dawn: "full"},
			"capped":  {Value: 6, Total: 6, Dawn: "roll"},
		}}}
	r := recovery(map[string]any{"exhaustion": map[string]any{"level": 3}}, p)
	if r.HitDice != 2 || r.NextExhaustion != 2 {
		t.Fatal(r)
	}
	if partial := r.Pools["partial"]; partial.OnShort != 3 || partial.FullShort || partial.OnLong != 6 {
		t.Fatal(partial)
	}
	if r.Pools["low"].OnShort != 1 || r.Pools["early"].DawnLimit != 1 || r.Pools["early"].OnLong != 1 || r.Pools["capped"].DawnLimit != 0 {
		t.Fatal(r)
	}
	if late := r.Pools["late"]; late.OnShort != 2 || late.OnLong != 2 || late.AtDawn != 2 {
		t.Fatal(late)
	}
	p.Edition = "2024"
	if r = recovery(nil, p); r.HitDice != 4 || r.NextExhaustion != 0 {
		t.Fatal(r)
	}
}
