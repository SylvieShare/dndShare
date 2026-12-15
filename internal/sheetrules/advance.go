package sheetrules

import (
	"strconv"
	"strings"
	"unicode"
)

// Plan every available class once. A change to a choice in the wizard does
// not read the catalogue again and never consumes a die.
type AdvancementInput struct {
	Classes  map[string]ClassRule `json:"classes"`
	Existing map[string]int       `json:"existing"`
}
type ClassRule struct {
	Name     string `json:"name"`
	Die      int    `json:"die"`
	Levels   string `json:"levels"`
	Subclass bool   `json:"subclass"`
}
type ClassOption struct {
	Level       int        `json:"level"`
	Improvement bool       `json:"improvement"`
	Missing     [][]string `json:"missing"`
	Die         int        `json:"die"`
}
type Advancement struct {
	Level   int                    `json:"level"`
	Classes map[string]ClassOption `json:"classes"`
	Health  map[string][]int       `json:"health"`
}

var requirements = map[string][][]string{
	"barbarian": {{"STR"}}, "bard": {{"CHA"}}, "cleric": {{"WIS"}}, "druid": {{"WIS"}},
	"fighter": {{"STR", "DEX"}}, "monk": {{"DEX"}, {"WIS"}}, "paladin": {{"STR"}, {"CHA"}},
	"ranger": {{"DEX"}, {"WIS"}}, "rogue": {{"DEX"}}, "sorcerer": {{"CHA"}},
	"warlock": {{"CHA"}}, "wizard": {{"INT"}}, "artificer": {{"INT"}},
}

func improvement(levels string, level int) bool {
	explicit := false
	for _, part := range strings.FieldsFunc(levels, func(r rune) bool { return r == ',' || r == ';' || unicode.IsSpace(r) }) {
		n, err := strconv.Atoi(part)
		if err != nil {
			continue
		}
		explicit = true
		if n == level {
			return true
		}
	}
	return !explicit && (level == 4 || level == 8 || level == 12 || level == 16 || level == 19)
}

func Advance(values map[string]any, request AdvancementInput) Advancement {
	// Permanent progression cannot depend on an expiring status or temporary
	// combat modifier. Read the stored scores and permanent bonuses only.
	base := map[string]any{"lvl": values["lvl"]}
	for _, key := range statKeys {
		base[key] = values[key]
	}
	caster, _ := Evaluate(base, nil)
	out := Advancement{Level: integer(object(values["lvl"])["level"], 1), Classes: map[string]ClassOption{}, Health: map[string][]int{}}
	scores := map[string]int{}
	for i, key := range statKeys {
		scores[key] = caster.Scores[i].Base
	}
	includeDie := func(face int) {
		if face < 1 || face > 1000 {
			return
		}
		key := strconv.Itoa(face)
		if _, ok := out.Health[key]; ok {
			return
		}
		gains := make([]int, face+1)
		for n := 1; n <= face; n++ {
			gains[n] = max(1, n+caster.Scores[2].Modifier)
		}
		gains[0] = gains[face/2+1]
		out.Health[key] = gains
	}
	includeDie(8)
	for id, class := range request.Classes {
		previous, owned := request.Existing[id]
		if owned && len(request.Existing) == 1 {
			previous = out.Level
		}
		row := ClassOption{Level: previous + 1, Missing: [][]string{}, Die: class.Die}
		if row.Die < 1 || row.Die > 1000 {
			row.Die = 0
		}
		if row.Die == 0 && !class.Subclass {
			row.Die = 8
		}
		includeDie(row.Die)
		if !class.Subclass {
			row.Improvement = improvement(class.Levels, row.Level)
			for _, group := range requirements[strings.ToLower(strings.TrimSpace(class.Name))] {
				met := false
				for _, key := range group {
					if scores[key] >= 13 {
						met = true
					}
				}
				if !met {
					row.Missing = append(row.Missing, group)
				}
			}
		}
		out.Classes[id] = row
	}
	return out
}
