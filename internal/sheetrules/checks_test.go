package sheetrules

import (
	"encoding/json"
	"os"
	"slices"
	"testing"
)

func profileInput(t *testing.T) Input {
	t.Helper()
	buf, err := os.ReadFile("testdata/profile.json")
	if err != nil {
		t.Fatal(err)
	}
	var input Input
	if err = json.Unmarshal(buf, &input); err != nil {
		t.Fatal(err)
	}
	return input
}

func TestProfileSharesAbilitiesWithBook(t *testing.T) {
	input := profileInput(t)
	raw, _ := json.Marshal(input)
	var out Result
	if err := json.Unmarshal(Dispatch(raw), &out); err != nil || out.Metrics == nil {
		t.Fatalf("bad profile result %v", err)
	}
	m := out.Metrics
	dex := m.Stats["DEX"]
	if dex.Total != 18 || dex.Modifier != 4 || dex.Save.Total != 7 || dex.Check != 5 || dex.Save.Rank != 1 {
		t.Fatalf("bad dex %+v", dex)
	}
	if s := dex.Skills["4"]; s.Rank != 2 || s.Total != 15 || s.Passive != 25 || s.Effects != 4 {
		t.Fatalf("expertise, modes and condition %+v", s)
	}
	if s := m.Stats["WIS"].Skills["10"]; s.Rank != 0 || s.Total != 2 || s.Passive != 17 {
		t.Fatalf("passive %+v", s)
	}
	if movement := m.Defense.Movement; !slices.Equal(movement.Bonuses, []int{4}) || movement.Multiplier != 6 || movement.Exhaustion != 5 || !slices.Equal(m.InitiativeEffects, []int{1}) {
		t.Fatalf("unexpected movement or initiative sources: %+v %v", movement, m.InitiativeEffects)
	}
	if m.Initiative != 8 || m.Maximum != 34 || m.Speed != 60 {
		t.Fatalf("movement=%d hp=%d init=%d", m.Speed, m.Maximum, m.Initiative)
	}
	if ac := m.Defense; ac.Total != 18 || ac.Base != 16 || ac.ShieldBonus != 0 || ac.Penalty != 10 || ac.Formula != -1 {
		t.Fatalf("armor %+v", ac)
	}
	if out.Spells["spark"].Save != 16 || m.Stats["INT"].Modifier != 4 {
		t.Fatal("different spell and sheet")
	}
}

func TestExhaustionUsesOneLimitForModernRollsAndSpeed(t *testing.T) {
	for _, tt := range []struct {
		name, edition                               string
		level, rollPenalty, speedPenalty, afterRest int
	}{
		{"modern excess", "2024", 9, 12, 30, 8},
		{"modern standard", "2024", 3, 6, 15, 2},
		{"modern negative", "2024", -5, 0, 0, 0},
		{"legacy", "2014", 9, 0, 0, 8},
	} {
		t.Run(tt.name, func(t *testing.T) {
			values := map[string]any{
				"speed":      map[string]any{"base": 60},
				"exhaustion": map[string]any{"level": tt.level, "max": 12},
			}
			got := (Caster{}).Metrics(values, Profile{Edition: tt.edition})
			if got.ExhaustionRollPenalty != tt.rollPenalty || got.Defense.Movement.Exhaustion != tt.speedPenalty ||
				got.Speed != 60-tt.speedPenalty || got.Rest.NextExhaustion != tt.afterRest {
				t.Fatalf("unexpected exhaustion modifiers: d20=%d speed=%d rest=%d", got.ExhaustionRollPenalty, got.Speed, got.Rest.NextExhaustion)
			}
		})
	}
}

func TestProfileRemovalAndEdition(t *testing.T) {
	input := profileInput(t)
	delete(input.Values, "states")
	profile := *input.Profile
	profile.Edition = "2014"
	caster, err := Evaluate(input.Values, input.Effects)
	if err != nil {
		t.Fatal(err)
	}
	old := caster.Metrics(input.Values, profile)
	if old.Defense.ShieldBonus != 2 || old.Defense.Total != 19 || old.Speed != 70 || old.Initiative != 7 {
		t.Fatalf("%+v", old)
	}
	if old.Stats["INT"].Total != 12 || old.Stats["DEX"].Total != 16 || old.Stats["DEX"].Skills["4"].Total != 12 {
		t.Fatal("status survived removal")
	}
	profile.Gear.Items = nil
	plain := caster.Metrics(input.Values, profile)
	if plain.Defense.Base != 19 || plain.Defense.Total != 24 || plain.Speed != 100 || plain.Defense.Formula != 0 {
		t.Fatalf("unarmored %+v speed %d", plain.Defense, plain.Speed)
	}
	if MaximumHP(map[string]any{"base": -50}, profile.HP) != 0 || MaximumHP(31, nil) != 31 {
		t.Fatal("invalid max hp")
	}
}

func TestMovementSourcesSurviveTiesAndFilters(t *testing.T) {
	profile := Profile{Gear: Gear{Features: []EquipmentRule{
		{Kind: "speed_bonus", Value: 5, Group: "first"},
		{Kind: "speed_bonus", Value: 15, Group: "second"},
		{Kind: "speed_bonus", Value: 15, Group: "second"},
		{Kind: "speed_bonus", Value: -5},
		{Kind: "speed_bonus", Value: 20, Group: "first"},
		{Kind: "speed_bonus", Value: 100, Armor: true},
		{Kind: "speed_multiplier", Value: 1.5},
		{Kind: "speed_multiplier", Value: 2},
		{Kind: "speed_multiplier", Value: 3, Armor: true},
	}}}
	d, speed := (Caster{}).defense(nil, profile, 0)
	if speed != 60 || !slices.Equal(d.Movement.Bonuses, []int{1, 3, 4}) || d.Movement.Multiplier != 7 || d.Movement.Exhaustion != 0 {
		t.Fatalf("wrong speed or sources %d %+v", speed, d.Movement)
	}
}
