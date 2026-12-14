// Check the common client's prepared d20 payload with the Go validation used on the live endpoint.
package main

import (
	"dndshare/internal/store"
	"encoding/json"
	"fmt"
	"os"
)

func main() {
	data, err := os.ReadFile("data/build/test-rolls/d20.json")
	if err != nil {
		panic(err)
	}
	var request store.CharacterRollRequest
	if err = json.Unmarshal(data, &request); err != nil {
		panic(err)
	}
	if !store.ValidCharacterRoll(request) || len(request.ClientActionID) != 36 || request.Prepared.Mode != "advantage" {
		panic("invalid session roll")
	}
	data, err = os.ReadFile("data/build/test-rolls/save.json")
	if err != nil {
		panic(err)
	}
	var save store.CharacterRollRequest
	if err = json.Unmarshal(data, &save); err != nil {
		panic(err)
	}
	if !store.ValidCharacterRoll(save) || save.StatusSave == nil || save.StatusSave.DC != 12 {
		panic("invalid status save")
	}
	fmt.Println("Prepared session roll and status save accepted by Go")
}
