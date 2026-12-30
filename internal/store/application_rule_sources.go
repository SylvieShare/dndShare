package store

import (
	"context"
	"encoding/json"

	"github.com/jackc/pgx/v5"
)

type applicationRuleItem struct {
	owner *int64
	kind  int
	data  map[string]any
}

type applicationRuleSource struct {
	Data, Entry     map[string]any
	Level           int
	id              int64
	magic, equipped bool
}

// Apply the individual rule's activation only after checking the physical
// instance, attunement and level. A carried rule cannot revive a lost item.
func (s applicationRuleSource) active(rule map[string]any) bool {
	if !s.magic || s.equipped {
		return true
	}
	mode := textValue(rule["activation"])
	if mode == "" {
		mode = textValue(s.Data["activation"])
	}
	return mode == "carried"
}

func (s applicationRuleSource) grants(rule map[string]any) bool {
	return s.Level >= max(1, number(rule["level"])) && s.active(rule)
}

func applicationRefID(value any) int {
	if row, ok := value.(map[string]any); ok {
		return number(row["id"])
	}
	return number(value)
}

type ruleCandidate struct {
	id       int64
	magic    bool
	equipped bool
	entry    map[string]any
}

func ruleCandidates(values map[string]any) []ruleCandidate {
	candidates := []ruleCandidate{}
	for _, field := range []string{"abilities_race", "abilities_class", "abilities_story", "abilities_feats"} {
		for _, v := range array(values[field]) {
			e := object(v)
			if field == "abilities_feats" && e["requirements_met"] == false {
				continue
			}
			candidates = append(candidates, ruleCandidate{id: int64(applicationRefID(e["id"])), entry: e})
		}
	}
	add := func(entries []any, equipped bool) {
		for _, v := range entries {
			e := object(v)
			id := applicationRefID(e["magic_item_id"])
			if id <= 0 {
				id = applicationRefID(e["item_id"])
			}
			if id > 0 {
				candidates = append(candidates, ruleCandidate{int64(id), true, equipped, e})
			}
		}
	}
	add(array(values["weapon"]), true)
	items := object(values["items"])
	add(array(items["equipped"]), true)
	for _, s := range array(items["sections"]) {
		add(array(object(s)["items"]), false)
	}
	return candidates
}

func (c ruleCandidate) resolve(values, data map[string]any, kind int) (applicationRuleSource, bool) {
	if c.magic != (kind == 19) {
		return applicationRuleSource{}, false
	}
	level := applicationOwnerLevel(data, values)
	if c.magic {
		params := object(c.entry["params"])
		magic := object(params["magic"])
		if magic["lost"] == true || object(params["creation"])["expired"] == true ||
			(c.entry["count"] != nil && number(c.entry["count"]) <= 0) ||
			(data["attunement"] != "none" && magic["attuned"] != true) ||
			level < max(1, number(data["level"])) {
			return applicationRuleSource{}, false
		}
	}
	return applicationRuleSource{Data: data, Entry: c.entry, Level: level, id: c.id, magic: c.magic, equipped: c.equipped}, true
}

// Read each catalogue row once while preserving independent instance state and sheet order.
func applicationRuleSources(ctx context.Context, tx pgx.Tx, owner int64, values map[string]any) ([]applicationRuleSource, error) {
	candidates := ruleCandidates(values)
	ids := make([]int64, 0, len(candidates))
	for _, c := range candidates {
		if c.id > 0 {
			ids = append(ids, c.id)
		}
	}
	items, err := loadRuleItems(ctx, tx, ids, false)
	if err != nil {
		return nil, err
	}
	return resolveRuleSources(values, candidates, items, owner), nil
}

type ruleItemReader interface {
	Query(context.Context, string, ...any) (pgx.Rows, error)
}

func loadRuleItems(ctx context.Context, q ruleItemReader, ids []int64, hpOnly bool) (map[int64]applicationRuleItem, error) {
	if len(ids) == 0 {
		return nil, nil
	}
	query := `SELECT id,user_id,type_id,data FROM dndshare.active_item WHERE id=ANY($1)`
	if hpOnly {
		query += ` AND data ? 'hp_bonuses'`
	}
	rows, err := q.Query(ctx, query, ids)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	items := map[int64]applicationRuleItem{}
	for rows.Next() {
		var id int64
		var item applicationRuleItem
		var raw json.RawMessage
		if err := rows.Scan(&id, &item.owner, &item.kind, &raw); err != nil {
			return nil, err
		}
		if err := json.Unmarshal(raw, &item.data); err != nil {
			return nil, err
		}
		items[id] = item
	}
	return items, rows.Err()
}

func resolveRuleSources(values map[string]any, candidates []ruleCandidate, items map[int64]applicationRuleItem, owner int64) []applicationRuleSource {
	var sources []applicationRuleSource
	for _, c := range candidates {
		item, ok := items[c.id]
		if !ok || (item.owner != nil && *item.owner != owner) {
			continue
		}
		if source, ok := c.resolve(values, item.data, item.kind); ok {
			sources = append(sources, source)
		}
	}
	return sources
}
