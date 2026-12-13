// Validate a Kotlin map with the server's actual patch, geometry and placement code.
package main

import (
	"dndshare/internal/battlemap"
	"dndshare/internal/documentpatch"
	"encoding/json"
	"fmt"
	"os"
	"reflect"
)

func check(err error) {
	if err != nil {
		panic(err)
	}
}

func main() {
	input, err := os.ReadFile("data/build/test-maps/structure.json")
	check(err)
	var scene struct {
		Before   json.RawMessage
		Patches  []documentpatch.Operation
		Models   map[string]battlemap.ModelMetadata
		Document battlemap.Document
	}
	check(json.Unmarshal(input, &scene))
	applied, err := documentpatch.Apply(scene.Before, scene.Patches)
	check(err)
	var actual struct{ Document battlemap.Document }
	check(json.Unmarshal(applied, &actual))
	if !reflect.DeepEqual(actual.Document, scene.Document) {
		panic("Kotlin and Go patches differ")
	}
	d := actual.Document
	check(battlemap.ValidateDocument(&d))
	planes, err := battlemap.ResolveTilePlacements(d, scene.Models)
	check(err)
	if len(planes) != 2 || planes[d.Tiles[1].ID].Elevation != .875 {
		panic("unexpected elevation")
	}
	check(battlemap.ValidateObjectModels(d, scene.Models))
	fmt.Printf("Map accepted by Go (%d patches, %d levels)\n", len(scene.Patches), len(planes))
}
