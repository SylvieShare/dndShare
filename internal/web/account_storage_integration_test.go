package web

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestAccountStorageHTTPIsolation(t *testing.T) {
	f := newAuthHTTPFixture(t)
	owner, other := authClient(t), authClient(t)
	const path = "/api/account/storage"
	f.request(authClient(t), "GET", path, "", 401)
	f.request(owner, "POST", "/api/user/registration", `{"login":"first","password":"demo-first"}`, 200)
	f.request(other, "POST", "/api/user/registration", `{"login":"second","password":"demo-second"}`, 200)
	_, err := f.pool.Exec(t.Context(), `
 INSERT INTO dndshare.storage_image(id,user_id,file_name,file_size,type,deleted,created_at)
 SELECT n,u.id,label,size,kind,removed,now()-n*interval '1 minute'
 FROM (VALUES (501,'first','art',1034,'image',false),(502,'first','clip',NULL,'video',false),
 (503,'first','hidden-deleted',111,'image',true),(504,'second','other-owner',222,'image',false)) AS f(n,login,label,size,kind,removed)
 JOIN dndshare.users u ON u.login=f.login;
 INSERT INTO dndshare.svg_storage(id,user_id,data,file_name,file_size,created_at)
 SELECT 501,id,'private-drawing','icon.svg',0,now()-interval '2 days' FROM dndshare.users WHERE login='first';
 INSERT INTO dndshare.music_track(id,owner_user_id,name,file_key,file_name,mime_type,file_size,created_at)
 SELECT 501,id,'Theme','private-key','theme.ogg','audio/ogg',5242880,now()-interval '4 days' FROM dndshare.users WHERE login='first';
 INSERT INTO dndshare.music_track(id,is_system,system_key,name,file_key,file_name,mime_type,file_size)
 VALUES(502,true,'system','system-track','private-system','system-track.ogg','audio/ogg',222)`)
	if err != nil {
		t.Fatal(err)
	}
	data, _ := f.request(owner, "GET", path, "", 200)
	bytes, _ := json.Marshal(data)
	for _, secret := range []string{"private-", "other-owner", "hidden-deleted", "system-track"} {
		if strings.Contains(string(bytes), secret) {
			t.Fatal("unexpected file metadata", string(bytes))
		}
	}
	var summary accountStorageResponse
	if err = json.Unmarshal(bytes, &summary); err != nil {
		t.Fatal(err)
	}
	if summary.FileCount != 4 || len(summary.Files) != 4 || summary.UsedBytes != 5243914 || summary.UnknownFileCount != 1 {
		t.Fatal(string(bytes))
	}
	for i, name := range []string{"art", "clip", "icon.svg", "theme.ogg"} {
		if summary.Files[i].Name != name {
			t.Fatal("unexpected order", string(bytes))
		}
	}
	if summary.Files[1].FileSize != nil || summary.Files[2].FileSize == nil || *summary.Files[2].FileSize != 0 {
		t.Fatal("unknown size treated as zero")
	}
	data, _ = f.request(other, "GET", path, "", 200)
	bytes, _ = json.Marshal(data)
	if data["fileCount"] != float64(1) || data["usedBytes"] != float64(222) || !strings.Contains(string(bytes), "other-owner") {
		t.Fatal(string(bytes))
	}
	f.request(owner, "POST", "/api/user/logout", "", 200)
	f.request(owner, "GET", path, "", 401)
}
