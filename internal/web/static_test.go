package web

import (
	"bytes"
	"compress/gzip"
	"io"
	"net/http/httptest"
	"strings"
	"testing"
	"testing/fstest"
	"time"
)

func TestSPAReleaseAssets(t *testing.T) {
	var encoded bytes.Buffer
	writer := gzip.NewWriter(&encoded)
	_, _ = writer.Write([]byte("old chunk"))
	_ = writer.Close()
	current := fstest.MapFS{"index.html": {Data: []byte("new HTML")}, "static/current-abc.js": {Data: []byte("new chunk")}}
	retained := fstest.MapFS{
		"static/previous-def.js":    {Data: []byte("old chunk")},
		"static/previous-def.js.gz": {Data: encoded.Bytes()},
		"static/engine.wasm":        {Data: []byte("old chunk")},
		"static/engine.wasm.gz":     {Data: encoded.Bytes()},
		"static/current-abc.js":     {Data: []byte("incorrect archive copy")},
		"index.html":                {Data: []byte("old HTML")}, "private.txt": {Data: []byte("not an asset")},
	}
	handler := newSPAHandler(current, retained)
	for _, test := range []struct {
		url, encoding, body string
		status              int
		compressed          bool
	}{
		{"/", "", "new HTML", 200, false},
		{"/char/example", "", "new HTML", 200, false},
		{"/index.html", "", "new HTML", 200, false},
		{"/static/current-abc.js", "gzip", "new chunk", 200, false},
		{"/static/previous-def.js", "", "old chunk", 200, false},
		{"/static/previous-def.js", "br, gzip", "old chunk", 200, true},
		{"/static/engine.wasm", "gzip", "old chunk", 200, true},
		{"/static/previous-def.js", "gzip;q=0.0", "old chunk", 200, false},
		{"/static/missing.js", "", "", 404, false},
		{"/private.txt", "", "", 404, false},
		{"/static/../private.txt", "", "", 404, false},
	} {
		t.Run(test.url+test.encoding, func(t *testing.T) {
			request := httptest.NewRequest("GET", test.url, nil)
			request.Header.Set("Accept-Encoding", test.encoding)
			response := httptest.NewRecorder()
			handler.ServeHTTP(response, request)
			if response.Code != test.status {
				t.Fatalf("status = %d, want %d", response.Code, test.status)
			}
			if test.status != 200 {
				return
			}
			body := response.Body.Bytes()
			if test.compressed {
				if response.Header().Get("Content-Encoding") != "gzip" {
					t.Fatal("missing gzip header")
				}
				reader, err := gzip.NewReader(bytes.NewReader(body))
				if err != nil {
					t.Fatal(err)
				}
				body, _ = io.ReadAll(reader)
				_ = reader.Close()
				want := "javascript"
				if strings.HasSuffix(test.url, ".wasm") {
					want = "application/wasm"
				}
				if !strings.Contains(response.Header().Get("Content-Type"), want) {
					t.Fatal("wrong compressed MIME")
				}
			} else if response.Header().Get("Content-Encoding") != "" {
				t.Fatal("unexpected compression")
			}
			if string(body) != test.body {
				t.Fatalf("body = %q, want %q", body, test.body)
			}
			cache := response.Header().Get("Cache-Control")
			if strings.HasPrefix(test.url, "/static/") && !strings.Contains(cache, "immutable") {
				t.Fatal("asset is not immutable")
			}
			if !strings.HasPrefix(test.url, "/static/") && cache != "no-cache" {
				t.Fatal("HTML may be stale")
			}
		})
	}
}

func TestHostBoundWebEntries(t *testing.T) {
	site := fstest.MapFS{"index.html": {Data: []byte("vue")}, "compose.html": {Data: []byte("compose")}, "dnd-worker.js": {Data: []byte("worker")}}
	handle := newSPAHandler(site, nil)
	for _, tc := range []struct {
		host, path, body string
		status           int
	}{
		{"dndshare.ru", "/handbook?type=5", "vue", 200},
		{"www.dndshare.ru", "/index.html", "vue", 200},
		{"legacy.dndshare.ru", "/char/a?tab=spells", "vue", 200},
		{"new.dndshare.ru", "/char/a?tab=spells", "compose", 200},
		{"NEW.DNDSHARE.RU:443", "/index.html", "compose", 200},
		{"new.dndshare.ru.evil", "/", "vue", 200},
		{"dndshare.ru", "/compose.html", "", 404},
		{"new.dndshare.ru", "/compose.html", "", 404},
		{"new.dndshare.ru", "/dnd-worker.js", "worker", 200},
	} {
		req := httptest.NewRequest("GET", "https://"+tc.host+tc.path, nil)
		w := httptest.NewRecorder()
		handle.ServeHTTP(w, req)
		if w.Code != tc.status || (tc.status == 200 && w.Body.String() != tc.body) {
			t.Fatalf("%v: %d %q", tc, w.Code, w.Body.String())
		}
	}
}

func TestVueRetiresComposeWorker(t *testing.T) {
	site := fstest.MapFS{"index.html": {Data: []byte("vue")}}
	w := httptest.NewRecorder()
	newSPAHandler(site, nil).ServeHTTP(w, httptest.NewRequest("GET", "https://dndshare.ru/dnd-worker.js", nil))
	if w.Code != 200 || w.Header().Get("Cache-Control") != "no-cache" ||
		!strings.Contains(w.Body.String(), "registration.unregister()") {
		t.Fatalf("worker retirement unavailable: %d %q", w.Code, w.Body.String())
	}
}

func TestComposePrimaryAndStandalone(t *testing.T) {
	for _, legacy := range []bool{true, false} {
		site := fstest.MapFS{
			"compose.html":  {Data: []byte("shared")},
			"dnd-worker.js": {Data: []byte("active")},
		}
		if legacy {
			site["legacy.html"] = &fstest.MapFile{Data: []byte("old")}
		}
		handle := newSPAHandler(site, nil)
		for _, host := range []string{"dndshare.ru", "www.dndshare.ru", "new.dndshare.ru", "legacy.dndshare.ru", "LEGACY.DNDSHARE.RU.:443", "legacy.dndshare.ru.example.org"} {
			old := legacy && (host == "legacy.dndshare.ru" || host == "LEGACY.DNDSHARE.RU.:443")
			for _, route := range []string{"/", "/index.html", "/char/a?tab=spells", "/dnd-worker.js", "/legacy.html", "/compose.html", "/static/missing.js"} {
				w := httptest.NewRecorder()
				handle.ServeHTTP(w, httptest.NewRequest("GET", "https://"+host+route, nil))
				body := w.Body.String()
				switch route {
				case "/legacy.html", "/compose.html", "/static/missing.js":
					if w.Code != 404 {
						t.Fatalf("%s%s exposed %d", host, route, w.Code)
					}
					continue
				case "/dnd-worker.js":
					if old && !strings.Contains(body, "registration.unregister") || !old && body != "active" {
						t.Fatalf("%s wrong worker: %q", host, body)
					}
				default:
					if old && body != "old" || !old && body != "shared" {
						t.Fatalf("%s%s wrong shell: %q", host, route, body)
					}
				}
				if w.Code != 200 || w.Header().Get("Cache-Control") != "no-cache" {
					t.Fatalf("%s%s stale response", host, route)
				}
			}
		}
	}
}

func TestSPAEncodingNegotiation(t *testing.T) {
	files := fstest.MapFS{
		"static/app.wasm":     {Data: []byte("original")},
		"static/app.wasm.gz":  {Data: []byte("gzip")},
		"static/app.wasm.br":  {Data: []byte("br")},
		"static/font.ttf":     {Data: []byte("font")},
		"static/font.ttf.br":  {Data: []byte("font-br")},
		"static/data.json":    {Data: []byte("{}")},
		"static/data.json.gz": {Data: []byte("json-gzip")},
	}
	for _, retained := range []bool{false, true} {
		handler := newSPAHandler(files, nil)
		if retained {
			handler = newSPAHandler(fstest.MapFS{}, files)
		}
		for _, tc := range []struct {
			enc, expected string
			code          int
		}{
			{"", "", 200}, {"gzip, br", "br", 200}, {"BR;Q=1, GZIP", "br", 200},
			{"gzip;q=1, br;q=0.4", "gzip", 200}, {"br;q=0, gzip", "gzip", 200},
			{"br;q=0, gzip;q=0", "", 200}, {"br;q=NaN, gzip;q=2", "", 200},
			{"*;q=1, br;q=0", "gzip", 200}, {"gzip;q=0, br;q=0, *;q=1", "", 200},
			{"identity, br;q=0.4", "", 200}, {"identity;q=0", "", 406},
			{"*;q=0, gzip;q=0.3", "gzip", 200}, {"*;q=0", "", 406},
		} {
			r := httptest.NewRequest("GET", "/static/app.wasm", nil)
			r.Header.Set("Accept-Encoding", tc.enc)
			w := httptest.NewRecorder()
			handler.ServeHTTP(w, r)
			if w.Code != tc.code || w.Header().Get("Content-Encoding") != tc.expected || w.Header().Get("Vary") != "Accept-Encoding" {
				t.Errorf("retained=%t header=%q status=%d headers=%v", retained, tc.enc, w.Code, w.Header())
			}
			if tc.code != 200 {
				continue
			}
			want := tc.expected
			if want == "" {
				want = "original"
			}
			if w.Body.String() != want || w.Header().Get("Content-Type") != "application/wasm" {
				t.Errorf("%q body=%q type=%s", tc.enc, w.Body.String(), w.Header().Get("Content-Type"))
			}
		}
		for _, tc := range []struct{ path, enc, body, mime string }{
			{"/static/font.ttf", "gzip, br;q=0.8", "font-br", "font/ttf"},
			{"/static/data.json", "br, gzip", "json-gzip", "application/json"},
			{"/static/font.ttf", "gzip", "font", "font/ttf"},
		} {
			r := httptest.NewRequest("GET", tc.path, nil)
			r.Header.Set("Accept-Encoding", tc.enc)
			w := httptest.NewRecorder()
			handler.ServeHTTP(w, r)
			if w.Code != 200 || w.Body.String() != tc.body || !strings.HasPrefix(w.Header().Get("Content-Type"), tc.mime) {
				t.Errorf("path=%s status=%d type=%s body=%q", tc.path, w.Code, w.Header().Get("Content-Type"), w.Body.String())
			}
		}
	}
}

func TestSPAEncodedSiblingMustComeFromSameBuild(t *testing.T) {
	current := fstest.MapFS{"static/app.js": {Data: []byte("new")}}
	archive := fstest.MapFS{"static/app.js.br": {Data: []byte("old")}}
	r := httptest.NewRequest("GET", "/static/app.js", nil)
	r.Header.Set("Accept-Encoding", "br")
	w := httptest.NewRecorder()
	newSPAHandler(current, archive).ServeHTTP(w, r)
	if w.Body.String() != "new" || w.Header().Get("Content-Encoding") != "" {
		t.Fatal("mixed releases")
	}
}

func TestSPAWorkerRollbackIgnoresLaterModificationTime(t *testing.T) {
	site := fstest.MapFS{
		"compose.html":  {Data: []byte("page")},
		"dnd-worker.js": {Data: []byte("older worker"), ModTime: time.Unix(100, 0)},
	}
	handler := newSPAHandler(site, nil)
	for _, method := range []string{"GET", "HEAD"} {
		req := httptest.NewRequest(method, "https://new.dndshare.ru/dnd-worker.js", nil)
		req.Header.Set("If-Modified-Since", "Mon, 28 Dec 2026 13:17:16 GMT")
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, req)
		if w.Code != 200 || w.Header().Get("Cache-Control") != "no-cache" || w.Header().Get("Last-Modified") != "" ||
			w.Header().Get("Content-Length") != "12" || !strings.HasPrefix(w.Header().Get("Content-Type"), "text/javascript") {
			t.Fatalf("%s: %d %v", method, w.Code, w.Header())
		}
		if method == "GET" && w.Body.String() != "older worker" || method == "HEAD" && w.Body.Len() != 0 {
			t.Fatalf("%s: %q", method, w.Body.String())
		}
	}
}
