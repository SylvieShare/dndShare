package store

import (
	"context"
	"strconv"

	"github.com/jackc/pgx/v5"
)

func canUseApplicationSpell(ctx context.Context, tx pgx.Tx, owner int64, values map[string]any, spellID int) (bool, error) {
	ref, _ := spellCastingReference(values, int64(spellID), "")
	_, allowed, err := applicationSpellAccess(ctx, tx, owner, values, spellID, ref)
	return allowed, err
}

// Resolve the actual spell row. An ID in a nested source, tab or slot is not a
// spell. Generated rows are projections and can outlive an expired instance.
func applicationSpellAccess(ctx context.Context, tx pgx.Tx, owner int64, values map[string]any, spellID int, ref map[string]any) (map[string]any, bool, error) {
	if spellID <= 0 {
		return nil, false, nil
	}
	origin := object(ref["source"])
	kind := textValue(origin["kind"])
	if ref != nil && kind != "magic_item" && kind != "ability" {
		return nil, true, nil
	}
	sources, err := applicationRuleSources(ctx, tx, owner, values)
	if err != nil {
		return nil, false, err
	}
	for _, s := range sources {
		if !s.active(nil) || s.Entry["requirements_met"] == false {
			continue
		}
		if ref != nil {
			if s.magic != (kind == "magic_item") || s.id != int64(applicationRefID(origin["item_id"])) {
				continue
			}
			uid := textValue(origin["entry_key"])
			if (s.magic && uid == "") || (uid != "" && textValue(s.Entry["uid"]) != uid) {
				continue
			}
		}
		if grant := s.spellGrant(spellID); grant != nil {
			return grant, true, nil
		}
	}
	return nil, false, nil
}

func (s applicationRuleSource) spellGrant(id int) map[string]any {
	unlocked := func(rule map[string]any) bool {
		level := rule["level"]
		if level == nil {
			level = s.Data["level"]
		}
		return s.Level >= max(1, number(level))
	}
	for _, raw := range array(s.Data["granted_spells"]) {
		grant := object(raw)
		if applicationRefID(grant["spell"]) == id && unlocked(grant) {
			return grant
		}
	}
	choices, multiple := s.Data["choices"].([]any)
	if !multiple {
		choices = []any{s.Data["choice"]}
	}
	entry := s.Entry
	if s.magic {
		entry = object(object(entry["params"])["magic"])
	}
	for i, raw := range choices {
		choice := object(raw)
		if choice["grant_spells"] != true || !unlocked(choice) {
			continue
		}
		key := textValue(choice["key"])
		if key == "" {
			key = "choice"
			if multiple {
				key += "_" + strconv.Itoa(i+1)
			}
		}
		for _, selected := range array(object(entry["choices"])[key]) {
			if applicationRefID(selected) == id {
				return map[string]any{"spell": id, "ability": choice["casting_ability"], "slotless": choice["slotless"], "cast_level": choice["cast_level"]}
			}
		}
	}
	return nil
}
