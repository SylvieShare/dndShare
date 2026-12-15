// Command cli exercises the exact bridge used in Compose, without JNI.
package main

import (
	"dndshare/internal/sheetrules"
	"io"
	"os"
)

func main() {
	b, err := io.ReadAll(os.Stdin)
	if err != nil {
		panic(err)
	}
	if _, err = os.Stdout.Write(sheetrules.Dispatch(b)); err != nil {
		panic(err)
	}
}
