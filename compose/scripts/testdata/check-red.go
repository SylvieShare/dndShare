// Validate the real Kotlin exports against the existing Go server rules without touching an account.
package main

import (
	"dndshare/internal/cyberpunkred"
	"fmt"
	"os"
	"path/filepath"
)

func main() {
	paths, err := filepath.Glob("rules/build/test-red/character-*.json")
	if err != nil || len(paths) != 30 {
		panic("expected 30 RED fixtures from SystemContractsTest")
	}
	for _, path := range paths {
		data, err := os.ReadFile(path)
		if err != nil {
			panic(err)
		}
		if err = cyberpunkred.ValidateDocument(data); err != nil {
			panic(fmt.Errorf("%s: %w", filepath.Base(path), err))
		}
	}
	fmt.Printf("%d generated RED sheets accepted by Go\n", len(paths))
}
