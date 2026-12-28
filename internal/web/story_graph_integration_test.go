package web

import (
	"encoding/json"
	"fmt"
	"net/http/httptest"
	"testing"
)

func testStoryGraphLevels(t *testing.T, request func(int64, string, string, string) *httptest.ResponseRecorder) {
	t.Helper()
	const base = "/api/sessions/" + documentTestSession + "/"
	call := func(user int64, method, path, body string, status int) map[string]any {
		t.Helper()
		w := request(user, method, base+path, body)
		if w.Code != status {
			t.Fatal(method, path, status, w.Code, w.Body.String())
		}
		result := map[string]any{}
		if status == 200 {
			if err := json.Unmarshal(w.Body.Bytes(), &result); err != nil {
				t.Fatal(err)
			}
		}
		return result
	}
	for _, tc := range []struct {
		level, rows, read, edges, group, kind string
		parent, first                         int
	}{
		{"chapters", "chapters", "chapter-graph", "chapter-edges", "arcId", "Chapter", 51, 71},
		{"scenes", "scenes", "chapters/71/scene-graph", "scene-edges", "chapterId", "Scene", 71, 81},
		{"blocks", "items", "scenes/81/block-graph", "block-edges", "sceneId", "Item", 81, 91},
	} {
		position := func(second int, x float64) string {
			return fmt.Sprintf(`{"level":"%s","positions":[{"id":%d,"x":%g,"y":32},{"id":%d,"x":61,"y":72}]}`, tc.level, tc.first, x, second)
		}
		edge := func(a, b int, both bool) string {
			return fmt.Sprintf(`{"%s":%d,"from%sId":%d,"to%sId":%d,"label":"Перевал","bidirectional":%t}`, tc.group, tc.parent, tc.kind, a, tc.kind, b, both)
		}
		const move = "graph-nodes/positions"
		a, b := tc.first, tc.first+1
		call(1, "PATCH", move, position(b, 19), 403)
		call(2, "PATCH", move, position(b, -22.25), 204)
		call(2, "PATCH", move, position(9999999, 666), 400)
		guarded := func(x, y int) string {
			return fmt.Sprintf(`{"level":"%s","positions":[
                {"id":%d,"x":%d,"y":32,"expected":{"x":-22.25,"y":32,"parentId":%d}},
                {"id":%d,"x":%d,"y":72,"expected":{"x":61,"y":%d,"parentId":%d}}]}`, tc.level, a, x, tc.parent, b, x+1, y, tc.parent)
		}
		// The second row conflicts after the first update. The whole batch must roll back.
		call(2, "PATCH", move, guarded(777, 71), 409)
		denied := 403
		if tc.level != "chapters" {
			denied = 401
		} // requireSceneDm uses the legacy unauthorized response.
		call(1, "POST", tc.edges, edge(a, b, false), denied)
		created := call(2, "POST", tc.edges, edge(a, b, false), 200)
		id := int(created["id"].(float64))
		path := fmt.Sprintf("%s/%d", tc.edges, id)
		call(2, "PATCH", path, edge(b, a, true), 200)
		graph := call(2, "GET", tc.read, "", 200)
		rows := graph[tc.rows].([]any)
		if len(rows) != 2 {
			t.Fatal(rows)
		}
		for _, raw := range rows {
			row := raw.(map[string]any)
			if row["id"] == float64(a) && row["positionX"] != -22.25 {
				t.Fatal("partial move", row)
			}
		}
		winners := make(chan int, 2)
		start := make(chan struct{})
		for _, x := range []int{120, 220} {
			go func() { <-start; winners <- request(2, "PATCH", base+move, guarded(x, 72)).Code }()
		}
		close(start)
		x, y := <-winners, <-winners
		if !((x == 204 && y == 409) || (x == 409 && y == 204)) {
			t.Fatal("competing moves", tc.level, x, y)
		}
		actualPoints := map[int]float64{}
		for _, raw := range call(2, "GET", tc.read, "", 200)[tc.rows].([]any) {
			item := raw.(map[string]any)
			actualPoints[int(item["id"].(float64))] = item["positionX"].(float64)
		}
		if actualPoints[b] != actualPoints[a]+1 || (actualPoints[a] != 120 && actualPoints[a] != 220) {
			t.Fatal("mixed move", actualPoints)
		}
		edges := graph["edges"].([]any)
		if len(edges) != 1 {
			t.Fatal(graph)
		}
		actual := edges[0].(map[string]any)
		if actual["from"+tc.kind+"Id"] != float64(b) || actual["to"+tc.kind+"Id"] != float64(a) ||
			actual["bidirectional"] != true || actual["label"] != "Перевал" {
			t.Fatal(actual)
		}
		call(2, "DELETE", path, "", 204)
		if len(call(2, "GET", tc.read, "", 200)["edges"].([]any)) != 0 {
			t.Fatal("edge remains", tc.level)
		}
	}
}
