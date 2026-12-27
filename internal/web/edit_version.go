package web

import (
	"net/http"
	"net/url"
	"time"
)

// Clients predating conditional writes omit the parameter. Never treat a
// supplied empty or ambiguous version as an unconditional write.
func editVersion(r *http.Request) string {
	query, err := url.ParseQuery(r.URL.RawQuery)
	if err != nil {
		return "invalid"
	}
	values, ok := query["expectedVersion"]
	if !ok {
		return ""
	}
	if len(values) != 1 || values[0] == "" {
		return "invalid"
	}
	return values[0]
}

func itemEditVersion(w http.ResponseWriter, r *http.Request) (*time.Time, bool) {
	version := editVersion(r)
	if version == "" {
		return nil, true
	}
	stamp, err := time.Parse(time.RFC3339Nano, version)
	if err != nil {
		badRequest(w, "Некорректная версия записи")
		return nil, false
	}
	return &stamp, true
}
