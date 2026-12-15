package store

import (
	"context"
	"encoding/json"
	"fmt"
	"strconv"

	"dndshare/internal/sheetrules"
	"github.com/jackc/pgx/v5"
)

func castingAbility(value any) int {
	if id := number(value); id > 0 {
		return id
	}
	return number(object(value)["id"])
}

// Resolve a single row once. Different classes can contain the same spell ID.
func spellCastingReference(values map[string]any, id int64, key string) (map[string]any, sheetrules.Entry) {
	book := object(values["spells"])
	matches := func(row map[string]any) bool {
		return number(row["id"]) == int(id) && (key == "" || textValue(row["key"]) == key)
	}
	makeEntry := func(ref, tab map[string]any) sheetrules.Entry {
		ability := castingAbility(ref["casting_ability"])
		if ability == 0 {
			ability = castingAbility(tab["casting_ability"])
		}
		return sheetrules.Entry{Ability: ability, SaveBonus: number(tab["save_bonus"]), AttackBonus: number(tab["attack_bonus"])}
	}
	for _, raw := range array(book["tabs"]) {
		tab := object(raw)
		for _, value := range array(tab["spells"]) {
			row := object(value)
			if matches(row) {
				return row, makeEntry(row, tab)
			}
		}
	}
	for _, value := range array(book["grants"]) {
		row := object(value)
		if !matches(row) {
			continue
		}
		for _, raw := range array(book["tabs"]) {
			tab := object(raw)
			if textValue(row["tab_key"]) != "" && row["tab_key"] == tab["key"] {
				return row, makeEntry(row, tab)
			}
		}
		return row, makeEntry(row, nil)
	}
	return nil, sheetrules.Entry{}
}

// Called under the caster document lock. A request never supplies derived rules
// or a calculated result. Fetch one batch, even when several states share an effect.
func calculateCasting(ctx context.Context, tx pgx.Tx, values map[string]any, entry sheetrules.Entry) (sheetrules.Spell, error) {
	ids := []int64{}
	seen := map[int]bool{}
	for _, v := range array(values["states"]) {
		state := object(v)
		id := number(state["effect_id"])
		if state["external_only"] != true && id > 0 && !seen[id] {
			ids = append(ids, int64(id))
			seen[id] = true
		}
	}
	effects := map[string]map[string]any{}
	if len(ids) > 0 {
		// A state may outlive its deleted definition. A successful lookup in the
		// active catalogue confirms those IDs have no active rules. A failed
		// query must still abort the cast and roll back all changes.
		for _, id := range ids {
			effects[strconv.FormatInt(id, 10)] = map[string]any{}
		}
		rows, err := tx.Query(ctx, `SELECT id,data FROM dndshare.active_item WHERE type_id=15 AND id=ANY($1::bigint[])`, ids)
		if err != nil {
			return sheetrules.Spell{}, err
		}
		defer rows.Close()
		for rows.Next() {
			var id int64
			var raw json.RawMessage
			if err := rows.Scan(&id, &raw); err != nil {
				return sheetrules.Spell{}, err
			}
			var effect map[string]any
			if err := json.Unmarshal(raw, &effect); err != nil {
				return sheetrules.Spell{}, err
			}
			effects[strconv.FormatInt(id, 10)] = effect
		}
		if err := rows.Err(); err != nil {
			return sheetrules.Spell{}, err
		}
	}
	caster, err := sheetrules.Evaluate(values, effects)
	if err != nil {
		return sheetrules.Spell{}, fmt.Errorf("%w: недоступно активное состояние заклинателя", ErrApplication)
	}
	return caster.Spell(entry), nil
}

func bindRepeatSave(ctx context.Context, tx pgx.Tx, plan *ApplicationPlan, values map[string]any) error {
	for _, effect := range plan.Effects {
		if repeat := object(effect.Data["repeat_save"]); len(repeat) > 0 && number(repeat["dc"]) == 0 {
			_, entry := spellCastingReference(values, plan.ItemID, "")
			rating, err := calculateCasting(ctx, tx, values, entry)
			if err != nil {
				return err
			}
			freezeRepeatSaveDC(plan, rating.Calculated)
			break
		}
	}
	return nil
}
