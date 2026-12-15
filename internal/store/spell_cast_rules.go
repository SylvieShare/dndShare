package store

import (
	"context"
	"encoding/json"
	"fmt"
	"github.com/jackc/pgx/v5"

	"strings"
)

func spellHealFormula(data, values map[string]any, level, modifier int) string {
	heal := object(data["heal"])
	steps := 0
	base := number(data["lvl"])
	if heal["scaling"] == "slot" {
		steps = max(0, level-base) / max(1, number(heal["scaling_step"]))
		if rows := array(heal["scaling_levels"]); len(rows) > 0 {
			steps = 0
			for _, r := range rows {
				if level >= number(object(r)["level"]) {
					steps++
				}
			}
		}
		if n, ok := heal["scaling_max_steps"]; ok {
			steps = min(steps, max(0, number(n)))
		}
	}
	if heal["scaling"] == "cantrip" {
		hero := number(object(values["lvl"])["level"])
		for _, n := range []int{5, 11, 17} {
			if hero >= n {
				steps++
			}
		}
	}
	parts := []string{}
	bonus := 0
	add := func(rows []any, times int) {
		for _, r := range rows {
			row := object(r)
			count := max(1, number(row["count"])) * times
			die := textValue(row["dice_id"])
			if die != "" && count > 0 {
				parts = append(parts, fmt.Sprintf("%d%s", count, die))
			}
			bonus += number(row["bonus"]) * times
		}
	}
	add(array(heal["dices"]), 1)
	add(array(heal["addon"]), steps)
	if heal["add_mod"] == true {
		bonus += modifier
	}
	formula := strings.Join(parts, "+")
	if bonus > 0 {
		formula += fmt.Sprintf("+%d", bonus)
	} else if bonus < 0 {
		formula += fmt.Sprint(bonus)
	}
	return strings.TrimPrefix(formula, "+")
}
func spendSpellSlot(doc transferDocument, pool string, level int) error {
	if pool != "long_rest" && pool != "short_rest" {
		return ErrApplication
	}
	for _, raw := range array(object(object(doc.values()["spells"])["slot_pools"])[pool]) {
		slot := object(raw)
		if number(slot["level"]) == level && number(slot["used"]) < number(slot["total"]) {
			slot["used"] = number(slot["used"]) + 1
			return nil
		}
	}
	return fmt.Errorf("%w: нет доступной ячейки выбранного круга", ErrApplication)
}

// All targets of one health-granting spell share a roll. Generate it on the first
// acceptance, under the graph lock, and reuse it for subsequent recipients.
func prepareSpellHealth(ctx context.Context, tx pgx.Tx, p *ApplicationPlan) error {
	formula := p.Healing
	if formula == "" {
		formula = p.TemporaryHP
	}
	if p.CastID == "" || formula == "" {
		return nil
	}
	var raw json.RawMessage
	if err := tx.QueryRow(ctx, `SELECT health_roll FROM dndshare.spell_cast_receipt WHERE cast_id=$1::uuid`, p.CastID).Scan(&raw); err != nil {
		return err
	}
	var roll ApplicationRoll
	if len(raw) > 0 {
		if err := json.Unmarshal(raw, &roll); err != nil {
			return err
		}
	} else {
		var err error
		roll, err = rollApplication(formula, secureApplicationDie)
		if err != nil {
			return err
		}
		raw, _ = json.Marshal(roll)
		if _, err = tx.Exec(ctx, `UPDATE dndshare.spell_cast_receipt SET health_roll=CAST($2 AS jsonb) WHERE cast_id=$1::uuid`, p.CastID, raw); err != nil {
			return err
		}
	}
	p.healthRoll = &roll
	return nil
}
