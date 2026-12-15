// Validate the real Kotlin exports against the existing Go server rules without touching an account.
package main

import (
	"dndshare/internal/cyberpunkred"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
)

func main() {
	paths, err := filepath.Glob("rules/build/test-red/character-*.json")
	if err != nil || len(paths) != 30 {
		panic("expected 30 RED fixtures from SystemContractsTest")
	}
	played, err := filepath.Glob("rules/build/test-red/played-*.json")
	if err != nil || len(played) != 10 {
		panic("expected 10 edited RED sheets")
	}
	for _, path := range append(paths, played...) {
		data, err := os.ReadFile(path)
		if err != nil {
			panic(err)
		}
		if err = cyberpunkred.ValidateDocument(data); err != nil {
			panic(fmt.Errorf("%s: %w", filepath.Base(path), err))
		}
	}
	checkKnownRooms()
	checkSkill()
	fmt.Printf("%d generated and %d edited RED sheets accepted by Go\n", len(paths), len(played))
}

// Resolve a request produced by Kotlin with deterministic game dice, including
// the target, changed document and action cost. The API itself stays unchanged.
func checkKnownRooms() {
	var fixture struct {
		Document json.RawMessage
		Check    cyberpunkred.RollRequest
		Target   string
	}
	raw, err := os.ReadFile("rules/build/test-red/net-board.json")
	if err != nil {
		panic(err)
	}
	if err = json.Unmarshal(raw, &fixture); err != nil {
		panic(err)
	}
	if err = cyberpunkred.ValidateDocument(fixture.Document); err != nil {
		panic(err)
	}
	if fixture.Target == "" || fixture.Check.TargetNodeUID != fixture.Target || fixture.Check.Kind != "interface" {
		panic("missing selected game node")
	}
	updated, roll, err := cyberpunkred.Resolve(fixture.Document, fixture.Check, nil, func(int) int { return 6 })
	if err != nil {
		panic(err)
	}
	if err = cyberpunkred.ValidateDocument(updated); err != nil {
		panic(err)
	}
	var out struct {
		Values struct {
			Netrunning struct {
				ActionsRemaining int
				Nodes            []struct {
					UID      string
					Unlocked bool
				}
			}
		}
	}
	if err = json.Unmarshal(updated, &out); err != nil {
		panic(err)
	}
	board := out.Values.Netrunning
	if roll.Success == nil || !*roll.Success || board.ActionsRemaining != 1 || len(board.Nodes) != 2 ||
		board.Nodes[0].UID != fixture.Target || !board.Nodes[0].Unlocked || board.Nodes[1].Unlocked {
		panic("incorrect RED node or action cost")
	}
	fmt.Println("RED game board: selected node passed, one action spent")
}

// Exercise the resolver used by real sessions instead of a second client
// implementation of critical rolls. The same saved document is used each time.
func checkSkill() {
	doc, err := os.ReadFile("rules/build/test-red/character-netrunner-streetrat.json")
	if err != nil {
		panic(err)
	}
	payload, err := os.ReadFile("rules/build/test-red/skill-request.json")
	if err != nil {
		panic(err)
	}
	var request cyberpunkred.RollRequest
	if err = json.Unmarshal(payload, &request); err != nil {
		panic(err)
	}
	if request.SkillKey != "perception" || request.SkillUID == "" || request.Luck != 1 || request.Kind != "check" {
		panic("missing RED skill or luck")
	}
	roll := func(face int) cyberpunkred.RollResult {
		n := 0
		updated, result, err := cyberpunkred.Resolve(doc, request, nil, func(sides int) int {
			if sides != 10 {
				panic("expected d10")
			}
			n++
			return face
		})
		if err != nil {
			panic(err)
		}
		if err = cyberpunkred.ValidateDocument(updated); err != nil {
			panic(err)
		}
		if len(result.Dice) != n || result.LuckSpent != 1 {
			panic("incorrect roll or luck cost")
		}
		return result
	}
	normal := roll(5)
	if len(normal.Dice) != 1 || normal.Total != normal.Base+5 || normal.Success != nil {
		panic("incorrect normal roll")
	}
	target := normal.Base
	request.DV = &target
	high, low := roll(10), roll(1)
	if len(high.Dice) != 2 || high.Total != target+20 || high.Success == nil || !*high.Success ||
		len(low.Dice) != 2 || low.Total != target || low.Success == nil || *low.Success {
		panic("incorrect extra die or tie")
	}
	fmt.Println("RED skill: normal, critical success and tie verified")
}
