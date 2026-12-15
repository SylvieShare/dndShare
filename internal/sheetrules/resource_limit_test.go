package sheetrules

import "testing"

func TestResourceFormulaAtRest(t *testing.T) {
	for _, tc := range []struct {
		formula *ResourceFormula
		want    int
	}{
		{nil, 9},
		{&ResourceFormula{Multiplier: 0.5, Bonus: 0.5}, 3},
		{&ResourceFormula{Ability: 4, Multiplier: 0.5, Bonus: 1}, 2},
		{&ResourceFormula{Ability: 4}, 3},
		{&ResourceFormula{Ability: 1, Minimum: 1}, 1},
		{&ResourceFormula{Ability: 2, Minimum: 0}, 0},
	} {
		values := map[string]any{"INT": map[string]any{"value": map[string]any{"base": 14, "bonuses": []any{map[string]any{"value": 2}}}}, "STR": map[string]any{"value": 9}}
		profile := Profile{Rest: RestInput{Resources: map[string]Pool{"r": {Formula: tc.formula, Total: 9, Value: 0, Level: 5, Long: true, Partial: 1, Dawn: "roll"}}}}
		r := recovery(values, profile).Pools["r"]
		if r.Maximum != tc.want || r.OnLong != tc.want || r.OnShort != min(1, tc.want) || r.DawnLimit != tc.want {
			t.Fatalf("%+v => %+v", tc, r)
		}
	}
}
