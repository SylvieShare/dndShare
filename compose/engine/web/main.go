//go:build js && wasm

package main

import (
	"dndshare/internal/sheetrules"
	"syscall/js"
)

func main() {
	js.Global().Set("dndCalculate", js.FuncOf(func(_ js.Value, args []js.Value) any {
		return string(sheetrules.Dispatch([]byte(args[0].String())))
	}))
	select {}
}
