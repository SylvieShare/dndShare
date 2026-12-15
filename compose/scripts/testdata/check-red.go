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
