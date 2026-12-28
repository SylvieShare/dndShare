package web

import (
	"encoding/json"
	"encoding/xml"
	"io/fs"
	"net/http"
	"net/http/httptest"
	"os"
	"slices"
	"strconv"
	"strings"
	"testing"
	"testing/fstest"
)

func TestAppLinkDocuments(t *testing.T) {
	cert := strings.Repeat("AB:", 31) + "CD"
	appID := "TEST123456." + mobileApplication
	docs, err := associationFiles(appIdentities{[]string{cert}, appID})
	if err != nil {
		t.Fatal(err)
	}
	var android []struct {
		Relation []string
		Target   struct {
			Namespace    string
			Package      string   `json:"package_name"`
			Certificates []string `json:"sha256_cert_fingerprints"`
		}
	}
	if err = json.Unmarshal(docs[androidAssociation], &android); err != nil || len(android) != 1 {
		t.Fatal(err)
	}
	if a := android[0]; !slices.Equal(a.Relation, []string{"delegate_permission/common.handle_all_urls"}) ||
		a.Target.Namespace != "android_app" || a.Target.Package != mobileApplication || !slices.Equal(a.Target.Certificates, []string{cert}) {
		t.Fatal("wrong Android association")
	}
	var ios struct {
		Applinks struct {
			Details []struct {
				AppIDs     []string
				Components []map[string]string
			}
		}
	}
	if err = json.Unmarshal(docs[appleAssociation], &ios); err != nil || len(ios.Applinks.Details) != 1 {
		t.Fatal(err)
	}
	detail := ios.Applinks.Details[0]
	if !slices.Equal(detail.AppIDs, []string{appID}) || len(detail.Components) != len(mobilePaths) {
		t.Fatal("wrong iOS association")
	}
	for i, component := range detail.Components {
		if len(component) != 1 || component["/"] != mobilePaths[i] {
			t.Fatal(component)
		}
	}
	for _, root := range []fs.FS{
		fstest.MapFS{"index.html": {Data: []byte("vue")}},
		fstest.MapFS{"compose.html": {Data: []byte("compose")}, "legacy.html": {Data: []byte("vue")}},
		fstest.MapFS{"compose.html": {Data: []byte("compose")}, "index.html": {Data: []byte("vue")}},
		fstest.MapFS{"compose.html": {Data: []byte("compose")}},
	} {
		handler := siteHandler(root, nil, docs)
		for _, host := range mobileHosts {
			for name, data := range docs {
				for _, method := range []string{"GET", "HEAD"} {
					w := httptest.NewRecorder()
					handler.ServeHTTP(w, httptest.NewRequest(method, "https://"+host+"/"+name, nil))
					if w.Code != 200 || w.Header().Get("Content-Type") != "application/json" || w.Header().Get("Content-Length") != strconv.Itoa(len(data)) ||
						w.Header().Get("Location") != "" || method == "GET" && w.Body.String() != string(data) || method == "HEAD" && w.Body.Len() != 0 {
						t.Errorf("%s %s %s: %d %v", method, host, name, w.Code, w.Header())
					}
				}
			}
		}
		for _, tc := range []struct {
			host, name, method string
			status             int
		}{
			{"legacy.dndshare.ru", appleAssociation, "GET", 404},
			{"unknown.example", androidAssociation, "GET", 404},
			{"dndshare.ru", ".well-known/missing", "GET", 404},
			{"dndshare.ru", androidAssociation, "POST", 405},
			{"dndshare.ru", ".well-known/%61ssetlinks.json", "GET", 404},
		} {
			w := httptest.NewRecorder()
			handler.ServeHTTP(w, httptest.NewRequest(tc.method, "https://"+tc.host+"/"+tc.name, nil))
			if w.Code != tc.status {
				t.Errorf("%+v: %d", tc, w.Code)
			}
		}
		for name := range docs {
			w := httptest.NewRecorder()
			siteHandler(root, nil, nil).ServeHTTP(w, httptest.NewRequest(http.MethodGet, "https://dndshare.ru/"+name, nil))
			if w.Code != 404 || strings.Contains(w.Header().Get("Content-Type"), "html") {
				t.Fatal("missing identity served a web page")
			}
		}
	}
}

func TestAppLinkIdentities(t *testing.T) {
	if _, err := associationFiles(mobileRelease); err != nil {
		t.Fatal(err)
	}
	for _, bad := range []appIdentities{
		{androidSHA256: []string{"invalid"}}, {appleAppID: "TEST123456.other.id"},
		{appleAppID: "*." + mobileApplication}, {androidSHA256: []string{strings.Repeat("01:", 31) + "02", ""}},
	} {
		if _, err := associationFiles(bad); err == nil {
			t.Errorf("accepted %+v", bad)
		}
	}
}

// Compare the declarations that the operating systems actually consume with the
// server's public route list. The legacy browser and API must remain outside it.
func TestMobileLinkScopes(t *testing.T) {
	source := func(file string) string {
		t.Helper()
		data, err := os.ReadFile("../../compose/" + file)
		if err != nil {
			t.Fatal(err)
		}
		return string(data)
	}
	var manifest struct {
		Filters []struct {
			Verify bool `xml:"autoVerify,attr"`
			Data   []struct {
				Scheme string `xml:"scheme,attr"`
				Host   string `xml:"host,attr"`
				Path   string `xml:"path,attr"`
				Prefix string `xml:"pathPrefix,attr"`
			} `xml:"data"`
		} `xml:"application>activity>intent-filter"`
	}
	if err := xml.Unmarshal([]byte(source("androidApp/src/main/AndroidManifest.xml")), &manifest); err != nil {
		t.Fatal(err)
	}
	var schemes, hosts, paths []string
	for _, filter := range manifest.Filters {
		if !filter.Verify {
			continue
		}
		for _, value := range filter.Data {
			if value.Scheme != "" {
				schemes = append(schemes, value.Scheme)
			}
			if value.Host != "" {
				hosts = append(hosts, value.Host)
			}
			if value.Path != "" {
				paths = append(paths, value.Path)
			}
			if value.Prefix != "" {
				paths = append(paths, value.Prefix+"*")
			}
		}
	}
	check := func(label string, actual, expected []string) {
		t.Helper()
		want := slices.Clone(expected)
		slices.Sort(actual)
		slices.Sort(want)
		if !slices.Equal(actual, want) {
			t.Errorf("%s mismatch: %v vs %v", label, actual, want)
		}
	}
	check("Android schemes", schemes, []string{"http", "https"})
	check("Android domains", hosts, mobileHosts)
	check("Android paths", paths, mobilePaths)
	if !strings.Contains(source("androidApp/build.gradle.kts"), "applicationId = "+strconv.Quote(mobileApplication)) {
		t.Fatal("Android ID mismatch")
	}

	var entitlements struct {
		Key     string   `xml:"dict>key"`
		Domains []string `xml:"dict>array>string"`
	}
	if err := xml.Unmarshal([]byte(source("ios/DndShare/DndShare.entitlements")), &entitlements); err != nil {
		t.Fatal(err)
	}
	if entitlements.Key != "com.apple.developer.associated-domains" {
		t.Fatal(entitlements.Key)
	}
	var domains []string
	for _, host := range mobileHosts {
		domains = append(domains, "applinks:"+host)
	}
	check("Apple domains", entitlements.Domains, domains)
	config := source("ios/DndShare.xcconfig")
	if !strings.Contains(config, "PRODUCT_BUNDLE_IDENTIFIER = "+mobileApplication) ||
		!strings.Contains(config, "CODE_SIGN_ENTITLEMENTS = DndShare/DndShare.entitlements") {
		t.Fatal("Apple configuration mismatch")
	}
}
