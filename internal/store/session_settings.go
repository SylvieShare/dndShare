package store

import (
	"context"
	"dndshare/internal/cyberpunkred"
	"encoding/json"
	"errors"
	"fmt"

	"github.com/jackc/pgx/v5"
)

type SessionSettings struct {
	Interactions SessionInteractionSettings `json:"interactions"`
	AutoAccept   SessionAutoAcceptSettings  `json:"autoAccept"`
	Players      SessionPlayerSettings      `json:"players"`
	Combat       SessionCombatSettings      `json:"combat"`
	KarmicDice   SessionKarmicDiceSettings  `json:"karmicDice"`
}

type SessionKarmicDiceSettings struct {
	Enabled  bool `json:"enabled"`
	Separate bool `json:"separate"`
}

type SessionInteractionSettings struct {
	Items   bool `json:"items"`
	Potions bool `json:"potions"`
	Spells  bool `json:"spells"`
}

type SessionAutoAcceptSettings struct {
	Items   bool `json:"items"`
	Potions bool `json:"potions"`
	Spells  bool `json:"spells"`
}

type SessionPlayerSettings struct {
	SeeClass   bool `json:"seeClass"`
	SeeRace    bool `json:"seeRace"`
	SeeHP      bool `json:"seeHp"`
	OpenSheets bool `json:"openSheets"`
}

type SessionCombatSettings struct {
	AutoRollNpcHP bool `json:"autoRollNpcHp"`
}

var sessionSettingPaths = map[string][]string{
	"interactions.items":   {"interactions", "items"},
	"interactions.potions": {"interactions", "potions"},
	"interactions.spells":  {"interactions", "spells"},
	"autoAccept.items":     {"autoAccept", "items"},
	"autoAccept.potions":   {"autoAccept", "potions"},
	"autoAccept.spells":    {"autoAccept", "spells"},
	"players.seeClass":     {"players", "seeClass"},
	"players.seeRace":      {"players", "seeRace"},
	"players.seeHp":        {"players", "seeHp"},
	"players.openSheets":   {"players", "openSheets"},
	"combat.autoRollNpcHp": {"combat", "autoRollNpcHp"},
	"karmicDice.enabled":   {"karmicDice", "enabled"},
	"karmicDice.separate":  {"karmicDice", "separate"},
}

func ValidSessionSetting(key string) bool { _, ok := sessionSettingPaths[key]; return ok }

// Update only the selected leaf, preserving other settings and future sections.
func (s *Store) UpdateSessionSetting(ctx context.Context, sessionID int64, key string, value bool) error {
	path, ok := sessionSettingPaths[key]
	if !ok {
		return fmt.Errorf("unknown session setting %q", key)
	}
	encoded, err := json.Marshal(value)
	if err != nil {
		return err
	}
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx)
	var current SessionSettings
	if err = tx.QueryRow(ctx, `SELECT settings FROM dndshare."session" WHERE id=$1 AND NOT deleted FOR UPDATE`, sessionID).Scan(&current); err != nil {
		if errors.Is(err, pgx.ErrNoRows) {
			return ErrNotFound
		}
		return err
	}
	tag, err := tx.Exec(ctx, `UPDATE dndshare."session"
 SET settings = jsonb_set(settings, $2::text[], CAST($3 AS jsonb)), changed_at = now()
 WHERE id = $1 AND deleted = false`, sessionID, path, json.RawMessage(encoded))
	if err == nil && tag.RowsAffected() == 0 {
		return ErrNotFound
	}
	if err != nil {
		return err
	}
	if (key == "karmicDice.enabled" && current.KarmicDice.Enabled != value) || (key == "karmicDice.separate" && current.KarmicDice.Separate != value) {
		if _, err = tx.Exec(ctx, `DELETE FROM dndshare.session_karmic_scale WHERE session_id=$1`, sessionID); err != nil {
			return err
		}
	}
	return tx.Commit(ctx)
}

// SessionParticipantView exposes only roster fields to other players. Nested
// handbook references are reduced to names so their mechanics cannot leak HP.
func SessionParticipantView(p SessionParticipantData, settings SessionSettings, viewerID int64, dm bool) SessionParticipantData {
	own := p.UserID == viewerID
	p.CanOpenSheet = dm || own || (settings.Players.OpenSheets && p.PublicVisible)
	if dm || own {
		return p
	}
	if !settings.Players.SeeHP {
		p.HPMaximum = nil
	}
	values, _ := p.Data["values"].(map[string]any)
	if p.TemplateName == "CYBERPUNK_RED" {
		identity := object(values["identity"])
		public := map[string]any{"handle": textValue(identity["handle"])}
		if url := textValue(object(identity["avatar"])["url"]); url != "" {
			public["avatar"] = map[string]any{"url": url}
		}
		compact := map[string]any{"identity": public}
		if settings.Players.SeeHP {
			if current, maximum, ok := cyberpunkred.HealthSummary(values); ok {
				compact["health"] = map[string]any{"current": current, "max": maximum}
			}
		}
		p.Data = map[string]any{"system": "cyberpunk-red", "values": compact}
		return p
	}
	visible := map[string]any{}
	for _, key := range []string{"name", "char_name", "persona"} {
		if value, ok := values[key].(string); ok {
			visible[key] = value
		}
	}
	if ava, ok := values["ava"].(map[string]any); ok {
		visible["ava"] = map[string]any{"url": ava["url"]}
	}
	if settings.Players.SeeRace {
		visible["race"] = participantReferenceName(values["race"])
	}
	if settings.Players.SeeClass {
		classes := []any{}
		if entries, ok := values["classes"].([]any); ok {
			for _, entry := range entries {
				classes = append(classes, participantReferenceName(entry))
			}
		}
		visible["classes"] = classes
	}
	if settings.Players.SeeHP {
		if hp, ok := values["hp"].(map[string]any); ok {
			// Preserve the canonical maximum calculation, but strip bonus descriptions.
			maximum := hp["max"]
			if raw, ok := maximum.(map[string]any); ok {
				bonuses := []any{}
				if entries, ok := raw["bonuses"].([]any); ok {
					for _, entry := range entries {
						if bonus, ok := entry.(map[string]any); ok {
							bonuses = append(bonuses, map[string]any{"value": bonus["value"]})
						}
					}
				}
				maximum = map[string]any{"base": raw["base"], "bonuses": bonuses}
			}
			visible["hp"] = map[string]any{"current": hp["current"], "max": maximum, "temp": hp["temp"]}
		}
	}
	p.Data = map[string]any{"values": visible}
	return p
}

func participantReferenceName(value any) map[string]any {
	if ref, ok := value.(map[string]any); ok {
		if name, ok := ref["name"].(string); ok {
			return map[string]any{"name": name}
		}
	}
	return nil
}
