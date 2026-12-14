// Validate a Kotlin map with the server's actual patch, geometry and placement code.
package main

import (
	"dndshare/internal/battlemap"
	"dndshare/internal/documentpatch"
	"dndshare/internal/globalmap"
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

func verifyBook(name string) {
	input, err := os.ReadFile("data/build/test-maps/" + name + ".json")
	check(err)
	var request struct {
		Before, Expected json.RawMessage
		Patches          []documentpatch.Operation
	}
	check(json.Unmarshal(input, &request))
	applied, err := documentpatch.Apply(request.Before, request.Patches)
	check(err)
	expected, err := documentpatch.Decode(request.Expected)
	check(err)
	actual, err := documentpatch.Decode(applied)
	check(err)
	if !documentpatch.Equal(expected, actual) {
		panic("Kotlin and Go edits differ for " + name)
	}
	var doc struct {
		Name     string
		Routes   []globalmap.Route
		Document battlemap.Document
		State    battlemap.State
	}
	check(json.Unmarshal(applied, &doc))
	if name == "world" {
		check(globalmap.Validate(doc.Name, doc.Routes))
	} else {
		check(battlemap.ValidateDocument(&doc.Document))
		check(battlemap.ValidateState(&doc.State, doc.Document))
	}
	fmt.Printf("%s accepted by Go (%d patches)\n", name, len(request.Patches))
}

func main() {
	verifyBook("world")
	verifyBook("tactical")
	verifyBook("image")
	verifyBook("camera")
	data, err := os.ReadFile("data/build/test-maps/display.json")
	check(err)
	var view battlemap.Camera
	check(json.Unmarshal(data, &view))
	if !battlemap.ValidateCamera(view) || view.SceneID == "" || view.View == nil {
		panic("Invalid camera sent to the player display")
	}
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
	if len(d.Decals) != 1 || d.Decals[0].Rotation != 35 || d.Decals[0].Opacity != .75 {
		panic("invalid decal edit")
	}
	planes, err := battlemap.ResolveTilePlacements(d, scene.Models)
	check(err)
	if len(planes) != 2 || planes[d.Tiles[1].ID].Elevation != .875 {
		panic("unexpected elevation")
	}
	check(battlemap.ValidateObjectModels(d, scene.Models))
	fmt.Printf("Map accepted by Go (%d patches, %d levels)\n", len(scene.Patches), len(planes))
}
