package store

import (
	"context"
	"dndshare/internal/sheetrules"
	"github.com/jackc/pgx/v5"
)

func applicationOwnerLevel(data, values map[string]any) int {
	level := number(object(values["lvl"])["level"])
	mode := textValue(data["level_source"])
	if mode == "character" {
		return level
	}
	ids := map[int]bool{}
	subs := map[int]bool{}
	if mode == "class" {
		id := applicationRefID(data["level_class_id"])
		if id <= 0 {
			return 0
		}
		ids[id], subs[id] = true, true
	} else {
		for _, v := range array(data["class_ids"]) {
			if id := applicationRefID(v); id > 0 {
				ids[id] = true
			}
		}
		for _, v := range array(data["subclass_ids"]) {
			if id := applicationRefID(v); id > 0 {
				subs[id] = true
			}
		}
	}
	if len(ids)+len(subs) == 0 {
		return level
	}
	classes := array(values["classes"])
	found := 0
	for _, v := range classes {
		c := object(v)
		if ids[applicationRefID(c["id"])] || subs[applicationRefID(c["subclass"])] {
			if len(classes) == 1 && level > 0 {
				return level
			}
			found = max(found, number(c["level"]))
		}
	}
	return found
}

// Mirror the sheet's hp_bonuses contract, including class level and active
// magic equipment. The cap is calculated from the locked recipient document.
func applicationHPMaximum(ctx context.Context, tx pgx.Tx, owner int64, values map[string]any) (int, error) {
	sources, err := applicationRuleSources(ctx, tx, owner, values)
	if err != nil {
		return 0, err
	}
	return maximumWithSources(values, sources), nil
}

func maximumWithSources(values map[string]any, sources []applicationRuleSource) int {
	hp := object(values["hp"])
	var features []sheetrules.HitPointBonus
	for _, source := range sources {
		data, level := source.Data, source.Level
		for _, v := range array(data["hp_bonuses"]) {
			r := object(v)
			if source.grants(r) {
				features = append(features, sheetrules.HitPointBonus{Base: number(r["base"]), PerLevel: number(r["per_level"]), Level: level})
			}
		}
	}
	return sheetrules.MaximumHP(hp["max"], features)
}

func applyApplicationTx(ctx context.Context, tx pgx.Tx, owner int64, doc transferDocument, p ApplicationPlan, uid string) (ApplicationResult, error) {
	if err := prepareSpellHealth(ctx, tx, &p); err != nil {
		return ApplicationResult{}, err
	}
	if p.Healing != "" {
		maximum, err := applicationHPMaximum(ctx, tx, owner, doc.values())
		if err != nil {
			return ApplicationResult{}, err
		}
		p.maximumHP = &maximum
	}
	return applyApplication(doc, p, uid, secureApplicationDie)
}
