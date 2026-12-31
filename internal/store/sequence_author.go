package store

import (
	"encoding/json"
	"github.com/jackc/pgx/v5"
)

// A caster may choose the damage type for their own public attack, but cannot
// read another participant's rolls or the GM's target and damage records.
const authorSequence = `(e.event_type='dice_roll' AND e.visibility='public'
 AND e.author_user_id=c.user_id AND NOT c.deleted
 AND jsonb_typeof(e.data#>'{sequence,table}')='object'
 AND EXISTS(SELECT 1 FROM dndshare.session_participant ap
    WHERE ap.session_id=e.session_id AND ap.char_id=e.actor_char_id AND ap.user_id=e.author_user_id))`

// Share the projection between pages, SSE updates, and the original/replayed
// type receipt. Never return command signatures, which include GM snapshots.
func scanVisibleSessionEvent(row pgx.Row, userID int64, ack string) (SessionEvent, error) {
	event, err := scanSessionEvent(row)
	if err != nil || event.SessionOwnerUserID == userID || event.EventType != "dice_roll" {
		return event, err
	}
	if event.AuthorUserID != userID {
		return SessionEvent{}, ErrNotFound
	}
	event.Data, err = authorSequenceData(event.Data, ack)
	return event, err
}

func authorSequenceData(raw json.RawMessage, ack string) (json.RawMessage, error) {
	var data map[string]any
	if err := json.Unmarshal(raw, &data); err != nil {
		return nil, err
	}
	seq := object(data["sequence"])
	visible := map[string]any{}
	for _, key := range []string{"revision", "projectile", "instances", "finished"} {
		if value, ok := seq[key]; ok {
			visible[key] = value
		}
	}
	hits := []map[string]any{}
	for _, item := range array(seq["hits"]) {
		hit := object(item)
		safe := map[string]any{}
		for _, key := range []string{"status", "critical", "choices", "damageType", "result", "tableValues"} {
			if value, ok := hit[key]; ok {
				safe[key] = value
			}
		}
		if hit["target"] != nil {
			safe["target"] = map[string]any{"name": "Цель мастера"}
		}
		hits = append(hits, safe)
	}
	visible["hits"] = hits
	if ack != "" && object(seq["requests"])[ack] != nil {
		visible["requests"] = map[string]bool{ack: true}
	}
	return json.Marshal(map[string]any{"sequence": visible, "attackRoll": true, "source": data["source"]})
}
