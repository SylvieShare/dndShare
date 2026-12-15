//go:build (android || ios) && cgo

package main

// #include <stdlib.h>
import "C"
import (
	"dndshare/internal/sheetrules"
	"unsafe"
)

//export DndSheetRules
func DndSheetRules(input unsafe.Pointer, length C.int) *C.char {
	return C.CString(string(sheetrules.Dispatch(C.GoBytes(input, length))))
}
func main() {}
