package web

import (
	"io"
	"net/http"
	"net/http/httptest"
	"sync"
	"testing"

	"dndshare/internal/config"
	"dndshare/internal/storage"
)

func TestComposeCataloguePostgres(t *testing.T) {
	var mu sync.Mutex
	objects := map[string][]byte{}
	uploads := 0
	endpoint := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		defer mu.Unlock()
		switch r.Method {
		case http.MethodPut:
			data, err := io.ReadAll(r.Body)
			if err != nil {
				t.Error(err)
				w.WriteHeader(500)
				return
			}
			objects[r.URL.Path] = data
			uploads++
		case http.MethodDelete:
			if _, exists := objects[r.URL.Path]; !exists {
				t.Error("removed an unknown image")
			}
			delete(objects, r.URL.Path)
			w.WriteHeader(http.StatusNoContent)
		case http.MethodGet:
			data, ok := objects[r.URL.Path]
			if !ok {
				http.NotFound(w, r)
				return
			}
			w.Header().Set("Content-Type", "image/png")
			w.Write(data)
		default:
			t.Errorf("unexpected storage request %s", r.Method)
			w.WriteHeader(405)
		}
	}))
	defer endpoint.Close()
	t.Setenv("DND_FIXTURE_BUCKET", endpoint.URL+"/test")
	media := storage.New(config.StorageConfig{
		Endpoint: endpoint.URL, Region: "test", Bucket: "test", KeyPrefix: "media",
		PublicURL: "https://storage.yandexcloud.net/dndshare", AccessKey: "test", SecretKey: "test",
	})
	f := runComposeWithStorage(t, "catalogue-postgres.mjs", dndReleaseSheet, func(t *testing.T, f authHTTPFixture) {
		_, err := f.pool.Exec(t.Context(), `INSERT INTO dndshare.role(name) VALUES ('HANDBOOK_ADMIN') ON CONFLICT DO NOTHING;
 INSERT INTO dndshare.users_role(user_id,role_id) SELECT u.id,r.id FROM dndshare.users u CROSS JOIN dndshare.role r WHERE u.login='release-guest' AND r.name='HANDBOOK_ADMIN';
 INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(8,'Расы',1,'[]');
 INSERT INTO dndshare.item(id,user_id,custom_source_id,name,type_id,data)
 SELECT 117,u.id,s.id,'Гном',8,'{}' FROM dndshare.users u JOIN dndshare.custom_item_source s ON s.user_id=u.id AND s.is_default WHERE u.login='release-owner';
 INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status) VALUES(117,1,'native');`)
		if err != nil {
			t.Fatal(err)
		}
	}, media, "peer")
	var ok bool
	err := f.pool.QueryRow(t.Context(), `SELECT name='Гном леса' AND cover_image_id IS NOT NULL AND icon_image_id IS NULL FROM dndshare.item WHERE id=117`).Scan(&ok)
	mu.Lock()
	defer mu.Unlock()
	if err != nil || !ok || uploads != 2 || len(objects) != 1 {
		t.Fatalf("catalogue after retry: row=%v uploads=%d objects=%d err=%v", ok, uploads, len(objects), err)
	}
}
