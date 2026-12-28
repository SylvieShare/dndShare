package web

import (
	"io/fs"
	"mime"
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
		switch name {
		case "compose.html", "legacy.html":
			http.NotFound(w, r)
			return
		case "dnd-worker.js":
			w.Header().Set("Cache-Control", "no-cache")
			if entry == "compose.html" {
				serveAsset(w, r, current, name)
			} else {
				serveRetiredWorker(w, r)
			}
			return
		case "index.html":
			serveIndex(w, current, entry)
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
		serveIndex(w, current, entry)
	})
}

func serveAsset(w http.ResponseWriter, r *http.Request, files fs.FS, name string) {
	if strings.HasPrefix(name, "static/") {
		w.Header().Set("Cache-Control", "public, max-age=31536000, immutable")
	}
	if ext := path.Ext(name); ext == ".js" || ext == ".css" || ext == ".wasm" {
		w.Header().Set("Vary", "Accept-Encoding")
		if acceptsGzip(r.Header.Get("Accept-Encoding")) && fileExists(files, name+".gz") {
			w.Header().Set("Content-Encoding", "gzip")
			w.Header().Set("Content-Type", mime.TypeByExtension(ext))
			copy := r.Clone(r.Context())
			copy.URL.Path = "/" + name + ".gz"
			r = copy
		}
	}
	http.FileServer(http.FS(files)).ServeHTTP(w, r)
}

func acceptsGzip(header string) bool {
	for _, entry := range strings.Split(header, ",") {
		parts := strings.Split(strings.TrimSpace(entry), ";")
		if !strings.EqualFold(strings.TrimSpace(parts[0]), "gzip") {
			continue
		}
		quality := 1.0
		for _, parameter := range parts[1:] {
			pair := strings.SplitN(strings.TrimSpace(parameter), "=", 2)
			if len(pair) == 2 && strings.EqualFold(pair[0], "q") {
				value, err := strconv.ParseFloat(pair[1], 64)
				if err != nil {
					return false
				}
				quality = value
			}
		}
		return quality > 0
	}
	return false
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

func serveIndex(w http.ResponseWriter, fsys fs.FS, entry string) {
	data, err := fs.ReadFile(fsys, entry)
	if err != nil {
		apiError(w, http.StatusInternalServerError, "ServerException", "index.html not found")
		return
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-cache")
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(data)
}
