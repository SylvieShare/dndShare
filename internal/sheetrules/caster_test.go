package sheetrules

import (
	"encoding/json"
	"os"
	"testing"
)

func TestCastingContract(t *testing.T) {
	var cases []struct {
		Label    string
		Values   map[string]any
		Effects  map[string]map[string]any
		Entry    Entry
		Expected [4]int
	}
	data, err := os.ReadFile("testdata/casting.json")
	if err != nil {
		t.Fatal(err)
	}
	if err = json.Unmarshal(data, &cases); err != nil || len(cases) == 0 {
		t.Fatal(err)
	}
	for _, test := range cases {
		t.Run(test.Label, func(t *testing.T) {
			for attempt := 0; attempt < 2; attempt++ {
				states := list(test.Values["states"])
				if len(states) > 1 {
					states[0], states[1] = states[1], states[0]
				}
				caster, err := Evaluate(test.Values, test.Effects)
				if err != nil {
					t.Fatal(err)
				}
				got := caster.Spell(test.Entry)
				if [4]int{got.Modifier, got.Attack, got.Calculated, got.Save} != test.Expected {
					t.Fatalf("got %+v, want %v", got, test.Expected)
				}
				req := Input{Version: Version, System: "DND5", Values: test.Values, Effects: test.Effects, Entries: map[string]Entry{"one": test.Entry, "two": {Ability: test.Entry.Ability, Fixed: 9}}}
				input, _ := json.Marshal(req)
				var res Result
				if err := json.Unmarshal(Dispatch(input), &res); err != nil || res.Spells["one"] != got || res.Spells["two"].Save != 9 || res.Version != Version {
					t.Fatalf("bad bridge result %+v %v", res, err)
				}
			}
		})
	}
}

func TestIncompleteInputNeverReturnsAValidDC(t *testing.T) {
	for _, raw := range []string{"{", `{"version":2,"values":{},"entries":{}}`, `{"version":1,"system":"DND5","values":{"states":[{"effect_id":6}]},"entries":{"one":{"ability":1}}}`} {
		var response map[string]any
		if err := json.Unmarshal(Dispatch([]byte(raw)), &response); err != nil || response["error"] == nil || response["spells"] != nil {
			t.Fatalf("invalid input %s resulted in %v", raw, response)
		}
	}
}
