package web

import (
	"encoding/json"
	"fmt"
	"net/http"
	"regexp"
	"slices"
	"strconv"
)

const (
	androidAssociation = ".well-known/assetlinks.json"
	appleAssociation   = ".well-known/apple-app-site-association"
	mobileApplication  = "ru.dndshare.preview"
)

// Public release identities only. An absent platform stays unassociated.
// Keep the private Preview debug key out of the domain trust list.
var mobileRelease = appIdentities{}

type appIdentities struct {
	androidSHA256 []string
	appleAppID    string
}

var mobileHosts = []string{"dndshare.ru", "www.dndshare.ru", "new.dndshare.ru"}
var mobilePaths = []string{
	"/char/*", "/chars", "/chars/new", "/chars/new/*", "/sessions", "/sessions/*", "/join/*",
	"/screen/*", "/maps", "/maps/editor", "/maps/editor/*", "/map-screen/*",
	"/handbook", "/handbook/*", "/rules", "/rules/*", "/account", "/search", "/admin", "/music",
}

type linkFiles map[string][]byte

func associationFiles(ids appIdentities) (linkFiles, error) {
	files := linkFiles{}
	if len(ids.androidSHA256) > 0 {
		fingerprint := regexp.MustCompile("^[A-F0-9]{2}(:[A-F0-9]{2}){31}$")
		for _, id := range ids.androidSHA256 {
			if !fingerprint.MatchString(id) {
				return nil, fmt.Errorf("invalid Android app certificate fingerprint")
			}
		}
		data, err := json.Marshal([]any{map[string]any{
			"relation": []string{"delegate_permission/common.handle_all_urls"},
			"target":   map[string]any{"namespace": "android_app", "package_name": mobileApplication, "sha256_cert_fingerprints": ids.androidSHA256},
		}})
		if err != nil {
			return nil, err
		}
		files[androidAssociation] = data
	}
	if ids.appleAppID != "" {
		if !regexp.MustCompile("^[A-Z0-9]{10}[.]" + regexp.QuoteMeta(mobileApplication) + "$").MatchString(ids.appleAppID) {
			return nil, fmt.Errorf("invalid signed Apple application identifier")
		}
		components := make([]map[string]string, 0, len(mobilePaths))
		for _, route := range mobilePaths {
			components = append(components, map[string]string{"/": route})
		}
		data, err := json.Marshal(map[string]any{"applinks": map[string]any{"details": []any{
			map[string]any{"appIDs": []string{ids.appleAppID}, "components": components},
		}}})
		if err != nil {
			return nil, err
		}
		files[appleAssociation] = data
	}
	return files, nil
}

func (files linkFiles) serve(w http.ResponseWriter, r *http.Request, host, name string) {
	data, ok := files[name]
	if !ok || !slices.Contains(mobileHosts, host) || r.URL.EscapedPath() != "/"+name {
		w.Header().Set("Cache-Control", "no-store")
		http.NotFound(w, r)
		return
	}
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		w.Header().Set("Allow", "GET, HEAD")
		w.WriteHeader(http.StatusMethodNotAllowed)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "public, max-age=300")
	w.Header().Set("Content-Length", strconv.Itoa(len(data)))
	if r.Method == http.MethodGet {
		_, _ = w.Write(data)
	}
}
