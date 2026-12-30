package store

import "context"

// All player sheets share one lookup. No catalogue rows or source descriptions
// leave the store, and a private rule only applies to its owner's character.
func (s *Store) attachParticipantMaxima(ctx context.Context, players []SessionParticipantData) error {
	return attachMaxima(ctx, s.pool, players)
}

func attachMaxima(ctx context.Context, q ruleItemReader, players []SessionParticipantData) error {
	plans := make([][]ruleCandidate, len(players))
	ids := make(map[int64]bool)
	var keys []int64
	for i, player := range players {
		values := object(player.Data["values"])
		if (player.TemplateName != "" && player.TemplateName != "DND5") || object(values["hp"])["max"] == nil {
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
	items, err := loadRuleItems(ctx, q, keys, true)
	if err != nil {
		return err
	}
	for i, plan := range plans {
		players[i].HPMaximum = participantMaximum(players[i], plan, items)
	}
	return nil
}

func participantMaximum(player SessionParticipantData, plan []ruleCandidate, items map[int64]applicationRuleItem) *int {
	values := object(player.Data["values"])
	active := resolveRuleSources(values, plan, items, player.UserID)
	if len(active) == 0 {
		return nil
	}
	total := maximumWithSources(values, active)
	return &total
}
