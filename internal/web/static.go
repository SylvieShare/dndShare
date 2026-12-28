package web

import (
	"io/fs"
	"net"
	"net/http"
	"os"
	"path"
	"strconv"
	"strings"

	"dndshare/internal/assets"
)

func spaHandler(assetCacheDir string) http.Handler {
	var retained fs.FS
	if assetCacheDir != "" {
		retained = os.DirFS(assetCacheDir)
	}
	return newSPAHandler(assets.Dist(), retained)
}

// Current HTML always comes from the binary. Only immutable /static/ assets may
// fall back to the append-only release archive; missing assets must remain 404.
func newSPAHandler(current, retained fs.FS) http.Handler {
	links, err := associationFiles(mobileRelease)
	if err != nil {
		panic(err)
	}
	return siteHandler(current, retained, links)
}

func siteHandler(current, retained fs.FS, links linkFiles) http.Handler {
	// The embedded inventory is immutable for a release. Vue owns index.html in
	// vue/split, legacy.html in primary, and neither file in standalone.
	compose := fileExists(current, "compose.html")
	primary := compose && !fileExists(current, "index.html")
	legacy := primary && fileExists(current, "legacy.html")
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		name := strings.TrimPrefix(path.Clean(r.URL.Path), "/")
		host := r.Host
		if h, _, err := net.SplitHostPort(host); err == nil {
			host = h
		}
		host = strings.ToLower(strings.TrimSuffix(host, "."))
		entry := "index.html"
		switch {
		case legacy && host == "legacy.dndshare.ru":
			entry = "legacy.html"
		case primary || (compose && host == "new.dndshare.ru"):
			entry = "compose.html"
		}
		if strings.HasPrefix(name, ".well-known/") {
			links.serve(w, r, host, name)
			return
		}
		switch name {
		case "compose.html", "legacy.html":
			http.NotFound(w, r)
			return
		case "dnd-worker.js":
			w.Header().Set("Cache-Control", "no-cache")
			if entry == "compose.html" {
				serveReleaseEntry(w, r, current, name, "text/javascript; charset=utf-8")
			} else {
				serveRetiredWorker(w, r)
			}
			return
		case "index.html":
			serveReleaseEntry(w, r, current, entry, "text/html; charset=utf-8")
			return
		}
		if name != "" && fileExists(current, name) {
			serveAsset(w, r, current, name)
			return
		}
		if strings.HasPrefix(name, "static/") && retained != nil && fileExists(retained, name) {
			serveAsset(w, r, retained, name)
			return
		}
		if name != "" && strings.Contains(path.Base(name), ".") {
			http.NotFound(w, r)
			return
		}
		serveReleaseEntry(w, r, current, entry, "text/html; charset=utf-8")
	})
}

// Do not depend on host-specific file associations for fonts or WebAssembly.
var encodedAssetTypes = map[string]string{
	".wasm": "application/wasm",
	".ttf":  "font/ttf",
	".json": "application/json",
	".js":   "text/javascript; charset=utf-8",
	".css":  "text/css; charset=utf-8",
}

func serveAsset(w http.ResponseWriter, r *http.Request, files fs.FS, name string) {
	if strings.HasPrefix(name, "static/") {
		w.Header().Set("Cache-Control", "public, max-age=31536000, immutable")
	}
	ext := path.Ext(name)
	if media, compressible := encodedAssetTypes[ext]; compressible {
		w.Header().Set("Content-Type", media)
		w.Header().Set("Vary", "Accept-Encoding")
		encoding, suffix, ok := assetEncoding(files, name, r.Header.Values("Accept-Encoding"))
		if !ok {
			w.Header().Set("Cache-Control", "no-store")
			w.WriteHeader(http.StatusNotAcceptable)
			return
		}
		if suffix != "" {
			w.Header().Set("Content-Encoding", encoding)
			copy := r.Clone(r.Context())
			copy.URL.Path = "/" + name + suffix
			r = copy
		}
	}
	http.FileServer(http.FS(files)).ServeHTTP(w, r)
}

// Pick a representation in the same release as the original file. Never borrow
// an encoded sibling from another build. An absent header requests the original.
func assetEncoding(files fs.FS, name string, headers []string) (string, string, bool) {
	if len(headers) == 0 {
		return "", "", true
	}
	weights := map[string]float64{}
	for _, header := range headers {
		for _, entry := range strings.Split(header, ",") {
			parts := strings.Split(entry, ";")
			key := strings.ToLower(strings.TrimSpace(parts[0]))
			switch key {
			case "br", "gzip", "identity", "*":
			default:
				continue
			}
			q := 1.0
			if len(parts) > 1 {
				field, value, found := strings.Cut(parts[1], "=")
				parsed, err := strconv.ParseFloat(strings.TrimSpace(value), 64)
				if len(parts) != 2 || !found || !strings.EqualFold(strings.TrimSpace(field), "q") ||
					err != nil || !(parsed >= 0 && parsed <= 1) {
					q = 0
				} else {
					q = parsed
				}
			}
			weights[key] = q
		}
	}
	weight := func(key string) float64 {
		if q, ok := weights[key]; ok {
			return q
		}
		return weights["*"]
	}
	identity, explicit := weights["identity"]
	wildcard, hasWildcard := weights["*"]
	allowed := identity > 0 || (!explicit && (!hasWildcard || wildcard > 0))
	type variant struct {
		coding, suffix string
		q              float64
	}
	preferred := variant{"br", ".br", weight("br")}
	alternative := variant{"gzip", ".gz", weight("gzip")}
	if alternative.q > preferred.q {
		preferred, alternative = alternative, preferred
	}
	for _, v := range [...]variant{preferred, alternative} {
		if v.q > 0 && v.q >= identity && fileExists(files, name+v.suffix) {
			return v.coding, v.suffix, true
		}
	}
	return "", "", allowed
}

func fileExists(fsys fs.FS, name string) bool {
	f, err := fsys.Open(name)
	if err != nil {
		return false
	}
	defer f.Close()
	st, err := f.Stat()
	return err == nil && !st.IsDir()
}

// Replace the previous Compose worker on Vue origins. Remove only its
// application shell caches, leaving IndexedDB and local user data intact.
func serveRetiredWorker(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/javascript; charset=utf-8")
	if r.Method != http.MethodHead {
		_, _ = w.Write([]byte(`self.addEventListener('install', event => event.waitUntil(self.skipWaiting()))
self.addEventListener('activate', event => event.waitUntil((async () => {
    for (const key of await caches.keys()) {
        if (key.startsWith('dndshare-shell-')) await caches.delete(key)
    }
    await self.clients.claim()
    await self.registration.unregister()
})()))
`))
	}
}

// A rollback can select older bytes with an earlier mtime. The unversioned
// entry points must never infer equality from a filesystem timestamp.
func serveReleaseEntry(w http.ResponseWriter, r *http.Request, fsys fs.FS, entry, media string) {
	data, err := fs.ReadFile(fsys, entry)
	if err != nil {
		apiError(w, http.StatusInternalServerError, "ServerException", entry+" not found")
		return
	}
	w.Header().Set("Content-Type", media)
	w.Header().Set("Content-Length", strconv.Itoa(len(data)))
	w.Header().Set("Cache-Control", "no-cache")
	w.WriteHeader(http.StatusOK)
	if r.Method != http.MethodHead {
		_, _ = w.Write(data)
	}
}
