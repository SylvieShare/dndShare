package store

import (
	"context"
	"crypto/sha256"
	"dndshare/internal/cyberpunkred"
	"encoding/hex"
	"encoding/json"
	"errors"
	"github.com/jackc/pgx/v5"
)

// The GM client projects turnIndex with the same stable ordering as every
// other board operation. No combatant or character document is accepted.
type EncounterRevival struct {
	ClientActionID   string `json:"clientActionId"`
	CharUUID         string `json:"charUuid"`
	UID              string `json:"uid"`
	BaseVersion      int64  `json:"baseVersion"`
	CharacterVersion int64  `json:"characterVersion"`
	HP               int    `json:"hp"`
	TurnIndex        int    `json:"turnIndex"`
}

type RevivalReceipt struct {
	ClientActionID   string `json:"clientActionId"`
	Version          int64  `json:"version"`
	CharacterVersion int64  `json:"characterVersion"`
	CharID           int64  `json:"-"`
}

func reviveHealth(ctx context.Context, tx pgx.Tx, characterOwner int64, doc transferDocument, amount int) (ImpactHP, ImpactHP, error) {
	v := doc.values()
	red := doc["system"] == "cyberpunk-red"
	hp := object(v["hp"])
	maximum := 0
	if red {
		hp = object(v["health"])
		maximum = cyberpunkred.MaximumHP(v)
	} else {
		var err error
		maximum, err = applicationHPMaximum(ctx, tx, characterOwner, v)
		if err != nil {
			return ImpactHP{}, ImpactHP{}, err
		}
	}
	before := ImpactHP{number(hp["current"]), number(hp["temp"]), maximum}
	after := before
	if hp["current"] == nil || maximum < 1 {
		return before, after, ErrApplication
	}
	if before.Current > 0 && (!red || hp["dead"] != true) {
		// A participant can be removed while still healthy, or healed off stage.
		if amount != 0 {
			return before, after, ErrCharacterVersion
		}
		return before, after, nil
	}
	if amount < 1 || amount > maximum {
		return before, after, ErrApplication
	}
	after.Current = amount
	hp["current"] = amount
	if red {
		hp["dead"] = false
		hp["deathSavePenalty"] = 0
	} else {
		hp["ds_success"] = 0
		hp["ds_failure"] = 0
	}
	return before, after, nil
}

func restoreCombatant(doc map[string]any, req EncounterRevival, charID int64) error {
	rows := array(doc["combatants"])
	if req.TurnIndex < 0 || req.TurnIndex >= len(rows) {
		return ErrApplication
	}
	var target map[string]any
	for _, raw := range rows {
		row := object(raw)
		if row["uid"] != req.UID && !(row["type"] == "player" && int64(number(row["charId"])) == charID) {
			continue
		}
		if target != nil || row["type"] != "player" || row["position"] != "dead" || row["uid"] != req.UID ||
			int64(number(row["charId"])) != charID || (textValue(row["charUuid"]) != "" && row["charUuid"] != req.CharUUID) {
			return ErrCharacterVersion
		}
		target = row
	}
	if target == nil {
		return ErrCharacterVersion
	}
	target["position"] = "reserve"
	if target["defeatedOnScene"] == true {
		target["position"] = "combat"
	}
	delete(target, "defeatedOnScene")
	doc["turnIndex"] = req.TurnIndex
	return nil
}

// Lock the room before looking up the receipt so simultaneous retries cannot
// both pass the version checks. Never write the character outside this transaction.
func (s *Store) ReviveParticipant(ctx context.Context, userID, sessionID int64, req EncounterRevival) (RevivalReceipt, error) {
	var out RevivalReceipt
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return out, err
	}
	defer tx.Rollback(ctx)
	var owner int64
	err = tx.QueryRow(ctx, `SELECT owner_user_id FROM dndshare."session" WHERE id=$1 AND NOT deleted FOR UPDATE`, sessionID).Scan(&owner)
	if errors.Is(err, pgx.ErrNoRows) || err == nil && owner != userID {
		return out, ErrNotFound
	}
	if err != nil {
		return out, err
	}
	var raw json.RawMessage
	var characterOwner int64
	err = tx.QueryRow(ctx, `SELECT c.id,c.user_id,c.data,c.version FROM dndshare."char" c JOIN dndshare.session_participant p ON p.char_id=c.id AND p.user_id=c.user_id
 JOIN dndshare.char_template t ON t.id=c.template_id
 WHERE p.session_id=$1 AND c.uuid=$2::uuid AND NOT c.deleted
 AND t.name=CASE WHEN c.data->>'system'='cyberpunk-red' THEN 'CYBERPUNK_RED' ELSE 'DND5' END FOR UPDATE OF c,p`, sessionID, req.CharUUID).Scan(&out.CharID, &characterOwner, &raw, &out.CharacterVersion)
	if errors.Is(err, pgx.ErrNoRows) {
		return out, ErrNotFound
	}
	if err != nil {
		return out, err
	}
	hash := sha256.Sum256(rawCharacterJSON(req))
	signature := hex.EncodeToString(hash[:])
	var prior json.RawMessage
	err = tx.QueryRow(ctx, `SELECT CASE WHEN author_user_id=$3 AND actor_char_id=$4 AND event_type='hp_changed' THEN data ELSE '{}'::jsonb END
 FROM dndshare.session_event WHERE session_id=$1 AND client_action_id=$2::uuid`, sessionID, req.ClientActionID, userID, out.CharID).Scan(&prior)
	if err == nil {
		var saved struct {
			Revival string         `json:"revival"`
			Receipt RevivalReceipt `json:"receipt"`
		}
		if json.Unmarshal(prior, &saved) != nil || saved.Revival != signature || saved.Receipt.ClientActionID != req.ClientActionID {
			return out, ErrCharacterVersion
		}
		saved.Receipt.CharID = out.CharID
		return saved.Receipt, nil
	}
	if !errors.Is(err, pgx.ErrNoRows) {
		return out, err
	}
	if out.CharacterVersion != req.CharacterVersion {
		return out, ErrCharacterVersion
	}
	var id int64
	var boardRaw json.RawMessage
	err = tx.QueryRow(ctx, `SELECT id,data,revision FROM dndshare.session_encounter WHERE session_id=$1 AND NOT deleted ORDER BY id DESC LIMIT 1 FOR UPDATE`, sessionID).Scan(&id, &boardRaw, &out.Version)
	if errors.Is(err, pgx.ErrNoRows) {
		return out, ErrNotFound
	}
	if err != nil {
		return out, err
	}
	if out.Version != req.BaseVersion {
		return out, ErrCharacterVersion
	}
	var board map[string]any
	if json.Unmarshal(boardRaw, &board) != nil {
		return out, ErrApplication
	}
	if err = projectSheetInitiatives(ctx, tx, sessionID, board, board); err != nil {
		return out, err
	}
	if err = restoreCombatant(board, req, out.CharID); err != nil {
		return out, err
	}
	doc, err := decodeTransferDocument(raw)
	if err != nil {
		return out, err
	}
	before, after, err := reviveHealth(ctx, tx, characterOwner, doc, req.HP)
	if err != nil {
		return out, err
	}
	if req.HP > 0 {
		out.CharacterVersion, err = persistCharacterDocument(WithDocumentActor(ctx, userID), tx, out.CharID, rawCharacterJSON(doc), &req.CharacterVersion)
		if err != nil {
			return out, err
		}
	}
	err = tx.QueryRow(ctx, `UPDATE dndshare.session_encounter SET data=$2::jsonb,changed_at=now() WHERE id=$1 RETURNING revision`, id, rawCharacterJSON(board)).Scan(&out.Version)
	if err != nil {
		return out, err
	}
	out.ClientActionID = req.ClientActionID
	event := rawCharacterJSON(map[string]any{"revival": signature, "receipt": out, "kind": "heal", "amount": req.HP, "applied": max(0, after.Current-before.Current), "before": before, "after": after})
	_, err = tx.Exec(ctx, `INSERT INTO dndshare.session_event(session_id,author_user_id,actor_char_id,event_type,action,data,visibility,client_action_id)
 VALUES($1,$2,$3,'hp_changed','Возвращение участника',$4::jsonb,'public',$5::uuid)`, sessionID, userID, out.CharID, event, req.ClientActionID)
	if err != nil {
		return out, err
	}
	return out, tx.Commit(ctx)
}
