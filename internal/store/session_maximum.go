package store

import (
	"context"
	"encoding/json"
)

type participantBonusItem struct {
	owner *int64
	kind  int
	data  map[string]any
}

// All player sheets share one lookup. No catalogue rows or source descriptions
// leave the store, and a private rule only applies to its owner's character.
func (s *Store) attachParticipantMaxima(ctx context.Context, players []SessionParticipantData) error {
	plans := make([][]ruleCandidate, len(players))
	ids := make(map[int64]bool)
	var keys []int64
	for i, player := range players {
		values := object(player.Data["values"])
		if player.TemplateName != "DND5" || object(values["hp"])["max"] == nil {
			continue
		}
		plans[i] = ruleCandidates(values)
		for _, c := range plans[i] {
			if c.id > 0 && !ids[c.id] {
				ids[c.id] = true
				keys = append(keys, c.id)
			}
		}
	}
	if len(keys) == 0 {
		return nil
	}
	rows, err := s.pool.Query(ctx, `SELECT id, user_id, type_id, data FROM dndshare.active_item
        WHERE id = ANY($1) AND data ? 'hp_bonuses'`, keys)
	if err != nil {
		return err
	}
	defer rows.Close()
	items := make(map[int64]participantBonusItem)
	for rows.Next() {
		var id int64
		var item participantBonusItem
		var raw []byte
		if err := rows.Scan(&id, &item.owner, &item.kind, &raw); err != nil {
			return err
		}
		if err := json.Unmarshal(raw, &item.data); err != nil {
			return err
		}
		items[id] = item
	}
	if err := rows.Err(); err != nil {
		return err
	}
	for i, plan := range plans {
		players[i].HPMaximum = participantMaximum(players[i], plan, items)
	}
	return nil
}

func participantMaximum(player SessionParticipantData, plan []ruleCandidate, items map[int64]participantBonusItem) *int {
	values := object(player.Data["values"])
	var active []applicationRuleSource
	for _, c := range plan {
		item, ok := items[c.id]
		if !ok || (item.owner != nil && *item.owner != player.UserID) {
			continue
		}
		if rule, ok := c.resolve(values, item.data, item.kind); ok {
			active = append(active, rule)
		}
	}
	if len(active) == 0 {
		return nil
	}
	total := maximumWithSources(values, active)
	return &total
}
