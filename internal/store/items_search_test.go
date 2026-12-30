package store

import (
	"strings"
	"testing"
)

func TestItemNameSearchPredicateUsesRussianAndEnglishNames(t *testing.T) {
	predicate := itemNameSearchPredicate("i", "$4")
	for _, fragment := range []string{
		catalogueContainsSQL("i.name", "$4"),
		catalogueContainsSQL("i.name_en", "$4"),
		" OR ",
	} {
		if !strings.Contains(predicate, fragment) {
			t.Fatalf("item search predicate must contain %q: %s", fragment, predicate)
		}
	}
}

func TestCatalogueTermIsLiteral(t *testing.T) {
	if got := catalogueTerm("  Ёж_%ABC  "); got != "еж_%abc" {
		t.Fatal(got)
	}
	if strings.Contains(itemNameSearchPredicate("i", "$4"), "LIKE") {
		t.Fatal("wildcards should be literal")
	}
}
