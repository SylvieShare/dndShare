package store

import (
	"slices"
	"testing"

	"dndshare/internal/testdb"
)

func TestCatalogueSearchPostgres(t *testing.T) {
	ctx := t.Context()
	pool := testdb.Pool(t)
	if err := applySchema(ctx, pool); err != nil {
		t.Fatal(err)
	}
	_, err := pool.Exec(ctx, `INSERT INTO dndshare.source(id,name) VALUES (1,'DND5e'),(2,'Other');
 INSERT INTO dndshare.source_version(id,source_id,version) VALUES(1,1,'2014'),(2,1,'2024');
 INSERT INTO dndshare.users(id,login,password) VALUES(101,'catalogue-reader','test');
 INSERT INTO dndshare.item_type(id,name,source_id,fields) VALUES(9,'Class',1,'[]');
 INSERT INTO dndshare.item(id,type_id,name,name_en,data,hidden) VALUES
 (15,9,'Ежовый щит','Guard','{}',false),(11,9,'Ёжовый щит','Ward','{}',false),
 (12,9,'Ежовый шлем','Ward_100%','{}',false),(13,9,'Ёжовый посох','WardA1000','{}',true),
 (14,9,'Ежовый жезл','WardA1000','{}',false),(16,9,'Копьё','WardB1000','{}',false);
 INSERT INTO dndshare.item(id,type_id,name,data,user_id,custom_source_id)
 SELECT 21,9,'Ёжовый амулет','{}',user_id,id FROM dndshare.custom_item_source WHERE user_id=101 AND is_default;
 INSERT INTO dndshare.item_version_compatibility(item_id,source_version_id,status)
 SELECT id, CASE WHEN id=14 THEN 2 ELSE 1 END,'native' FROM dndshare.item;
 INSERT INTO dndshare.suggest_type(id,name,source_id) VALUES(4,'Words',1),(5,'Foreign',2);
 INSERT INTO dndshare.suggest(type_id,id,value,code,user_id) VALUES
 (4,3,'Ёжовый щит','light_armor',NULL),(4,1,'Ежовый шлем','lightXarmor',NULL),
 (4,2,'Ёжовый плащ','light_armor_own',101),(5,4,'Ёжовый меч','light_armor_other',NULL);`)
	if err != nil {
		t.Fatal(err)
	}
	s := &Store{pool: pool}
	edition := int64(1)
	scope := ContentScope{SourceVersionID: &edition}
	for _, test := range []struct {
		q           string
		list, quick []int64
	}{
		{"  ёЖОВЫЙ  ", []int64{12, 11, 15}, []int64{11, 12, 15}},
		{"еЖовый", []int64{12, 11, 15}, []int64{11, 12, 15}},
		{"WARD_", []int64{12}, []int64{12}},
		{"100%", []int64{12}, []int64{12}},
		{"КОПЬЕ", []int64{16}, []int64{16}},
	} {
		t.Run(test.q, func(t *testing.T) {
			for i, want := range [][]int64{test.list, test.quick} {
				var rows []Item
				var e error
				if i == 0 {
					rows, e = s.SearchByTypeAndName(ctx, 9, test.q, nil, 20, 0, nil, scope)
				} else {
					rows, e = s.SearchByTypesAndName(ctx, []int64{9}, test.q, nil, scope)
				}
				if e != nil {
					t.Fatal(e)
				}
				ids := make([]int64, len(rows))
				for j, item := range rows {
					ids[j] = item.ID
				}
				if !slices.Equal(ids, want) {
					t.Errorf("mode %d: got %v, want %v", i, ids, want)
				}
			}
		})
	}
	owner := int64(101)
	quick, err := s.SearchByTypesAndName(ctx, []int64{9}, "ежовый", &owner, scope)
	if err != nil || len(quick) != 4 || quick[0].ID != 21 {
		t.Fatalf("personal priority: %v %v", quick, err)
	}
	for offset, id := range []int64{21, 12, 11, 15} {
		page, err := s.SearchByTypeAndName(ctx, 9, "ежовый", &owner, 1, offset, nil, scope)
		if err != nil || len(page) != 1 || page[0].ID != id {
			t.Fatalf("page %d: %v %v", offset, page, err)
		}
	}
	for _, test := range []struct {
		term string
		user *int64
		want []int64
	}{
		{"light_", nil, []int64{3}},
		{"LIGHT_", &owner, []int64{2, 3}},
		{" ежовый ", nil, []int64{1, 3}},
		{"ЁЖОВЫЙ", &owner, []int64{2, 1, 3}},
	} {
		rows, e := s.SearchSuggestsByName(ctx, test.term, test.user, 8, &edition)
		if e != nil {
			t.Fatal(e)
		}
		ids := make([]int64, len(rows))
		for j, row := range rows {
			ids[j] = row.ID
		}
		if !slices.Equal(ids, test.want) {
			t.Errorf("word %q: got %v, want %v", test.term, ids, test.want)
		}
	}
}
