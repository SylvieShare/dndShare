package store

import (
	"context"
	"crypto/sha256"
	"encoding/json"
	"errors"
	"fmt"

	"dndshare/internal/cyberpunkred"
	"github.com/jackc/pgx/v5"
)

var ErrCharacterCreation = errors.New("character creation changed or no longer available")

type CharacterCreation struct {
	TemplateID        int64           `json:"templateId"`
	SourceVersionID   *int64          `json:"sourceVersionId"`
	IconImageUploadID *int64          `json:"iconImageUploadId,omitempty"`
	Data              json.RawMessage `json:"data"`
}

func (s *Store) CreateCharacter(ctx context.Context, userID, templateID int64, sourceVersionID, iconImageUploadID *int64, data json.RawMessage) (string, error) {
	return s.CreateCharacterRequest(ctx, userID, "", CharacterCreation{templateID, sourceVersionID, iconImageUploadID, data})
}

// The operation belongs to the owner, not to an installation. Never recreate a
// deleted or transferred character on a delayed retry, even after physical removal.
func (s *Store) CreateCharacterRequest(ctx context.Context, owner int64, action string, req CharacterCreation) (string, error) {
	if len(req.Data) == 0 {
		req.Data = json.RawMessage("{}")
	}
	if err := cyberpunkred.ValidateDocument(req.Data); err != nil {
		return "", fmt.Errorf("%w: %v", ErrApplication, err)
	}
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return "", err
	}
	defer tx.Rollback(ctx)
	var digest, uuid string
	if action != "" {
		encoded, err := json.Marshal(req)
		if err != nil {
			return "", err
		}
		digest = fmt.Sprintf("%x", sha256.Sum256(encoded))
		if _, err = tx.Exec(ctx, `SELECT pg_advisory_xact_lock(hashtextextended('character:'||$1::uuid::text,$2::bigint))`, action, owner); err != nil {
			return "", err
		}
		var previous string
		err = tx.QueryRow(ctx, `SELECT r.request_hash,COALESCE(c.uuid::text,'')
            FROM dndshare.character_creation_receipt r
            LEFT JOIN dndshare."char" c ON c.id=r.character_id AND c.user_id=r.user_id AND NOT c.deleted
            WHERE r.user_id=$1 AND r.client_action_id=$2::uuid`, owner, action).Scan(&previous, &uuid)
		if err == nil {
			if previous != digest || uuid == "" {
				return "", ErrCharacterCreation
			}
			return uuid, tx.Commit(ctx)
		}
		if !errors.Is(err, pgx.ErrNoRows) {
			return "", err
		}
	}
	if req.IconImageUploadID != nil {
		var id int64
		err = tx.QueryRow(ctx, `SELECT id FROM dndshare.storage_image
            WHERE id=$1 AND user_id=$2 AND NOT deleted AND "type"='character_icon' FOR SHARE`,
			*req.IconImageUploadID, owner).Scan(&id)
		if errors.Is(err, pgx.ErrNoRows) {
			return "", ErrNotFound
		}
		if err != nil {
			return "", err
		}
	}
	var id int64
	err = tx.QueryRow(ctx, `INSERT INTO dndshare."char" (user_id,template_id,source_version_id,icon_image_id,data,public_visible)
        VALUES ($1,$2,$3,$4,CAST($5 AS jsonb),true) RETURNING id,uuid::text`,
		owner, req.TemplateID, req.SourceVersionID, req.IconImageUploadID, string(req.Data)).Scan(&id, &uuid)
	if err != nil {
		return "", err
	}
	if action != "" {
		_, err = tx.Exec(ctx, `INSERT INTO dndshare.character_creation_receipt(user_id,client_action_id,character_id,request_hash)
            VALUES($1,$2::uuid,$3,$4)`, owner, action, id, digest)
		if err != nil {
			return "", err
		}
	}
	return uuid, tx.Commit(ctx)
}
