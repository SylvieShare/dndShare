package store

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
)

// SessionEvent is a user-facing event in a game session timeline.
// Transfers and player challenges update in place; other events are append-only.
type SessionEvent struct {
	RecipientImageURL    *string         `json:"recipientImageUrl,omitempty"`
	SessionOwnerUserID   int64           `json:"sessionOwnerUserId"`
	RecipientUserID      *int64          `json:"recipientUserId,omitempty"`
	ClientActionID       *string         `json:"clientActionId,omitempty"`
	ID                   int64           `json:"id"`
	SessionID            int64           `json:"-"`
	AuthorName           string          `json:"authorName"`
	AuthorUserID         int64           `json:"authorUserId"`
	AuthorIsSessionOwner bool            `json:"authorIsSessionOwner"`
	ActorCharID          *int64          `json:"actorCharId,omitempty"`
	ActorCharUUID        *string         `json:"actorCharUuid,omitempty"`
	ActorTemplateID      *int64          `json:"actorTemplateId,omitempty"`
	ActorData            json.RawMessage `json:"actorData,omitempty"`
	ActorItemID          *int64          `json:"actorItemId,omitempty"`
	ActorImageURL        *string         `json:"actorImageUrl,omitempty"`
	ActorSVG             *string         `json:"actorSvg,omitempty"`
	ActorName            *string         `json:"actorName,omitempty"`
	EventType            string          `json:"type"`
	Action               string          `json:"action"`
	Data                 json.RawMessage `json:"data"`
	Visibility           string          `json:"visibility"`
	CreatedAt            time.Time       `json:"createdAt"`
}

// CharacterSessionEvent is written atomically with a character data update.
type CharacterSessionEvent struct {
	SessionUUID    string
	EventType      string
	Action         string
	Data           json.RawMessage
	Visibility     string
	ClientActionID string
}

const sessionEventSelect = `
	SELECT e.id, e.session_id, e.author_user_id, event_author.login,
	       event_session.owner_user_id = e.author_user_id,
	       e.actor_char_id, c.uuid::text, c.template_id,
	       CASE WHEN c.id IS NOT NULL THEN jsonb_build_object('values',
             jsonb_build_object('name',c.data#>'{values,name}','char_name',c.data#>'{values,char_name}','ava',c.data#>'{values,ava}')) ELSE NULL END,
	       e.actor_item_id,
	       COALESCE(character_icon.url, actor_icon.url, actor_cover.url), actor_svg.data,
	       e.actor_name, e.event_type, e.action, COALESCE(e.data, '{}'::jsonb), e.visibility, e.created_at, e.client_action_id::text, event_session.owner_user_id, COALESCE(transfer_recipient.user_id, interaction_recipient.user_id, money_recipient.user_id, CASE WHEN event_transfer.id IS NOT NULL AND event_transfer.recipient_char_id IS NULL THEN event_session.owner_user_id END), COALESCE(recipient_icon.url, interaction_recipient_icon.url, interaction_recipient.data #>> '{values,ava,url}', transfer_recipient.data #>> '{values,ava,url}', money_recipient_icon.url, money_recipient.data #>> '{values,ava,url}')
	FROM dndshare.session_event e
	JOIN dndshare.users event_author ON event_author.id = e.author_user_id
	JOIN dndshare."session" event_session ON event_session.id = e.session_id
	LEFT JOIN dndshare."char" c ON c.id = e.actor_char_id
	LEFT JOIN dndshare.storage_image character_icon ON character_icon.id = c.icon_image_id AND character_icon.deleted = false
	LEFT JOIN dndshare.active_item actor_item ON actor_item.id = e.actor_item_id
	LEFT JOIN dndshare.storage_image actor_icon ON actor_icon.id = actor_item.icon_image_id AND actor_icon.deleted = false
	LEFT JOIN dndshare.storage_image actor_cover ON actor_cover.id = actor_item.cover_image_id AND actor_cover.deleted = false
	LEFT JOIN dndshare.svg_storage actor_svg ON actor_svg.id = actor_item.icon_svg_id
	LEFT JOIN dndshare.item_transfer event_transfer ON event_transfer.event_id = e.id
	LEFT JOIN dndshare."char" transfer_recipient ON transfer_recipient.id = event_transfer.recipient_char_id
	LEFT JOIN dndshare.storage_image recipient_icon ON recipient_icon.id = transfer_recipient.icon_image_id AND recipient_icon.deleted = false
	LEFT JOIN dndshare.session_interaction interaction ON interaction.event_id = e.id
	LEFT JOIN dndshare."char" interaction_recipient ON interaction_recipient.id = interaction.recipient_char_id
	LEFT JOIN dndshare.storage_image interaction_recipient_icon ON interaction_recipient_icon.id = interaction_recipient.icon_image_id AND interaction_recipient_icon.deleted = false
	LEFT JOIN dndshare."char" money_recipient ON money_recipient.uuid=CASE WHEN e.event_type='money_transfer' THEN (e.data->>'recipientCharUuid')::uuid END
	LEFT JOIN dndshare.storage_image money_recipient_icon ON money_recipient_icon.id=money_recipient.icon_image_id AND money_recipient_icon.deleted=false
	WHERE e.deleted = false`

func scanSessionEvent(row pgx.Row) (SessionEvent, error) {
	var event SessionEvent
	var actorData []byte
	var data []byte
	err := row.Scan(
		&event.ID, &event.SessionID, &event.AuthorUserID, &event.AuthorName, &event.AuthorIsSessionOwner,
		&event.ActorCharID, &event.ActorCharUUID, &event.ActorTemplateID, &actorData,
		&event.ActorItemID, &event.ActorImageURL, &event.ActorSVG,
		&event.ActorName, &event.EventType, &event.Action, &data, &event.Visibility, &event.CreatedAt, &event.ClientActionID, &event.SessionOwnerUserID, &event.RecipientUserID, &event.RecipientImageURL,
	)
	if len(actorData) > 0 {
		event.ActorData = json.RawMessage(actorData)
	}
	event.Data = json.RawMessage(data)
	return event, err
}

// UserCanAccessSession reports whether a user is the DM or owns a participant in the session.
func (s *Store) UserCanAccessSession(ctx context.Context, sessionID, userID int64) (bool, error) {
	var allowed bool
	err := s.pool.QueryRow(ctx, `
		SELECT EXISTS(
			SELECT 1 FROM dndshare."session" session
			WHERE session.id = $1 AND session.deleted = false
			  AND (session.owner_user_id = $2 OR EXISTS (
				SELECT 1 FROM dndshare.session_participant participant
				WHERE participant.session_id = session.id AND participant.user_id = $2
			  ))
		)`, sessionID, userID).Scan(&allowed)
	return allowed, err
}

// ResolveSessionActor resolves the character whose page produced an event.
// Players may use only their own participant; the DM may use any participant in the session.
func (s *Store) ResolveSessionActor(ctx context.Context, sessionID, userID int64, charUUID *string) (*int64, *string, error) {
	var ownerUserID int64
	if err := s.pool.QueryRow(ctx, `SELECT owner_user_id FROM dndshare."session" WHERE id = $1`, sessionID).Scan(&ownerUserID); err != nil {
		return nil, nil, err
	}
	if charUUID == nil || *charUUID == "" {
		if ownerUserID != userID {
			return nil, nil, ErrNotFound
		}
		return nil, nil, nil
	}
	var charID int64
	var actorName string
	query := `
		SELECT c.id, left(COALESCE(
			NULLIF(btrim(c.data #>> '{values,name}'), ''),
			NULLIF(btrim(c.data #>> '{values,char_name}'), ''),
			'(без имени)'
		), 160)
		FROM dndshare."char" c
		JOIN dndshare.session_participant participant
		  ON participant.char_id = c.id AND participant.session_id = $1
		WHERE c.uuid = $2::uuid AND c.deleted = false`
	args := []any{sessionID, *charUUID}
	if ownerUserID != userID {
		query += ` AND c.user_id = $3 AND participant.user_id = $3`
		args = append(args, userID)
	}
	err := s.pool.QueryRow(ctx, query, args...).Scan(&charID, &actorName)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, nil, ErrNotFound
	}
	if err != nil {
		return nil, nil, err
	}
	return &charID, &actorName, nil
}

// ResolveSessionActorItem resolves a bestiary creature used by a DM action.
// System creatures are available to every DM; custom creatures must belong to
// the current user. The returned name is only a fallback because actor_name is
// still stored as the immutable event label.
func (s *Store) ResolveSessionActorItem(ctx context.Context, userID int64, itemID *int64) (*int64, *string, error) {
	if itemID == nil {
		return nil, nil, nil
	}
	var id int64
	var name string
	err := s.pool.QueryRow(ctx, `
		SELECT id, name
		FROM dndshare.active_item
		WHERE id = $1 AND type_id = 6 AND (user_id IS NULL OR user_id = $2)`, *itemID, userID).Scan(&id, &name)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil, nil, ErrNotFound
	}
	if err != nil {
		return nil, nil, err
	}
	return &id, &name, nil
}

// CreateSessionEvent appends an event and returns its complete projection.
func (s *Store) CreateSessionEvent(ctx context.Context, sessionID, userID int64, actorCharID, actorItemID *int64, actorName *string, eventType, action string, data json.RawMessage, visibility string, clientActionID *string) (SessionEvent, error) {
	if len(data) == 0 {
		data = json.RawMessage("{}")
	}
	var id int64
	err := s.pool.QueryRow(ctx, `
		INSERT INTO dndshare.session_event
		  (session_id, author_user_id, actor_char_id, actor_item_id, actor_name, event_type, action, data, visibility, client_action_id)
		VALUES ($1, $2, $3, $4, $5, $6, $7, CAST($8 AS jsonb), $9, $10::uuid)
		ON CONFLICT (session_id, client_action_id) WHERE client_action_id IS NOT NULL
		DO UPDATE SET client_action_id = EXCLUDED.client_action_id
		RETURNING id`, sessionID, userID, actorCharID, actorItemID, actorName, eventType, action, string(data), visibility, clientActionID).Scan(&id)
	if err != nil {
		return SessionEvent{}, err
	}
	return scanSessionEvent(s.pool.QueryRow(ctx, sessionEventSelect+` AND e.id = $1`, id))
}

// Players receive their own spell choices, offers, transfers and conversations.
const sessionEventReadAccess = ` AND (event_session.owner_user_id = $2 OR
 (e.author_user_id=$2 AND ` + authorSequence + `) OR
 (e.event_type = 'item_transfer' AND transfer_recipient.user_id = $2) OR
 (e.event_type = 'money_transfer' AND (c.user_id = $2 OR money_recipient.user_id = $2)) OR
 (interaction.event_id IS NOT NULL AND (c.user_id = $2 OR interaction_recipient.user_id = $2)))`

// GetSessionEvents returns the newest page for afterID=0, otherwise events after the cursor.
func (s *Store) GetSessionEvents(ctx context.Context, sessionID, userID, afterID int64, limit int) ([]SessionEvent, error) {
	if limit < 1 || limit > 100 {
		limit = 50
	}
	query := sessionEventSelect + ` AND e.session_id = $1` + sessionEventReadAccess
	args := []any{sessionID, userID}
	if afterID > 0 {
		query += ` AND e.id > $3 ORDER BY e.id ASC LIMIT $4`
		args = append(args, afterID, limit)
	} else {
		query += ` ORDER BY e.id DESC LIMIT $3`
		args = append(args, limit)
	}
	rows, err := s.pool.Query(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	events := []SessionEvent{}
	for rows.Next() {
		event, err := scanVisibleSessionEvent(rows, userID, "")
		if err != nil {
			return nil, err
		}
		events = append(events, event)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	if afterID == 0 {
		for left, right := 0, len(events)-1; left < right; left, right = left+1, right-1 {
			events[left], events[right] = events[right], events[left]
		}
	}
	return events, nil
}

// UpdateCharacterDataWithEvents makes character state and its semantic session history one commit.
func (s *Store) UpdateCharacterDataWithEvents(ctx context.Context, userID int64, character CharacterItem, data json.RawMessage, events []CharacterSessionEvent) error {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx)

	if userID != character.UserID {
		// Transfer locks the character before its membership, in the same order.
		var lockedID int64
		err = tx.QueryRow(ctx, `SELECT id FROM dndshare."char" WHERE id=$1 AND NOT deleted FOR UPDATE`, character.ID).Scan(&lockedID)
		if errors.Is(err, pgx.ErrNoRows) {
			return ErrNotFound
		}
		if err != nil {
			return err
		}

		// A kick, transfer or session deletion removes this row. Hold the
		// current grant until the character and its history commit together.
		var sessionID int64
		err = tx.QueryRow(ctx, `
			SELECT p.session_id
			FROM dndshare.session_participant p
			JOIN dndshare."session" s ON s.id=p.session_id AND NOT s.deleted
			WHERE p.char_id=$1 AND s.owner_user_id=$2
			FOR KEY SHARE OF p`, lockedID, userID).Scan(&sessionID)
		if errors.Is(err, pgx.ErrNoRows) {
			return ErrNotFound
		}
		if err != nil {
			return err
		}
	}

	_, err = persistCharacterDocument(ctx, tx, character.ID, data, &character.Version)
	if err != nil {
		return err
	}

	for _, event := range events {
		var sessionID, ownerUserID int64
		err := tx.QueryRow(ctx, `
			SELECT id, owner_user_id
			FROM dndshare."session"
			WHERE uuid = $1::uuid AND deleted = false`, event.SessionUUID).Scan(&sessionID, &ownerUserID)
		if errors.Is(err, pgx.ErrNoRows) {
			return ErrNotFound
		}
		if err != nil {
			return err
		}

		var participantUserID int64
		err = tx.QueryRow(ctx, `
			SELECT participant.user_id
			FROM dndshare.session_participant participant
			WHERE participant.session_id = $1 AND participant.char_id = $2
			FOR KEY SHARE OF participant`,
			sessionID, character.ID).Scan(&participantUserID)
		if errors.Is(err, pgx.ErrNoRows) {
			return ErrNotFound
		}
		if err != nil {
			return err
		}
		if ownerUserID != userID && (participantUserID != userID || character.UserID != userID || event.Visibility == "gm") {
			return ErrNotFound
		}
		actorCharID := character.ID
		actorName := characterName(data)

		if _, err := tx.Exec(ctx, `
			INSERT INTO dndshare.session_event
			  (session_id, author_user_id, actor_char_id, actor_name, event_type, action, data, visibility, client_action_id)
			VALUES ($1, $2, $3, $4, $5, $6, CAST($7 AS jsonb), $8, $9::uuid)
			ON CONFLICT (session_id, client_action_id) WHERE client_action_id IS NOT NULL
			DO NOTHING`, sessionID, userID, actorCharID, actorName, event.EventType, event.Action,
			string(event.Data), event.Visibility, event.ClientActionID); err != nil {
			return err
		}
	}

	return tx.Commit(ctx)
}

func characterName(data json.RawMessage) string {
	var character struct {
		Values struct {
			Identity struct {
				Handle string `json:"handle"`
			} `json:"identity"`
			Name     string `json:"name"`
			CharName string `json:"char_name"`
		} `json:"values"`
	}
	if json.Unmarshal(data, &character) == nil {
		if name := strings.TrimSpace(character.Values.Identity.Handle); name != "" {
			return truncateRunes(name, 160)
		}
		if name := strings.TrimSpace(character.Values.Name); name != "" {
			return truncateRunes(name, 160)
		}
		if name := strings.TrimSpace(character.Values.CharName); name != "" {
			return truncateRunes(name, 160)
		}
	}
	return "(без имени)"
}

func truncateRunes(value string, limit int) string {
	runes := []rune(value)
	if len(runes) <= limit {
		return value
	}
	return string(runes[:limit])
}
