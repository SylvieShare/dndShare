package store

import (
	"context"
	"errors"

	"github.com/jackc/pgx/v5"
)

type applicationRuleSource struct {
	Data, Entry map[string]any
	Level       int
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
			candidates = append(candidates, ruleCandidate{id: int64(number(e["id"])), entry: e})
		}
	}
	add := func(entries []any, equipped bool) {
		for _, v := range entries {
			e := object(v)
			id := number(e["magic_item_id"])
			if id == 0 {
				id = number(e["item_id"])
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
	level := applicationOwnerLevel(data, values)
	if c.magic {
		magic := object(object(c.entry["params"])["magic"])
		if kind != 19 || magic["lost"] == true || c.entry["count"] != nil && number(c.entry["count"]) <= 0 || data["activation"] != "carried" && !c.equipped || data["attunement"] != "none" && magic["attuned"] != true || level < max(1, number(data["level"])) {
			return applicationRuleSource{}, false
		}
	}
	return applicationRuleSource{data, c.entry, level}, true
}

func applicationRuleSources(ctx context.Context, tx pgx.Tx, values map[string]any) ([]applicationRuleSource, error) {
	sources := []applicationRuleSource{}
	for _, c := range ruleCandidates(values) {
		if c.id <= 0 {
			continue
		}
		_, data, kind, err := applicationItem(ctx, tx, c.id)
		if errors.Is(err, pgx.ErrNoRows) {
			// A removed catalogue entry cannot contribute rules to the sheet.
			continue
		}
		if err != nil {
			return nil, err
		}
		if source, ok := c.resolve(values, data, kind); ok {
			sources = append(sources, source)
		}
	}
	return sources, nil
}
