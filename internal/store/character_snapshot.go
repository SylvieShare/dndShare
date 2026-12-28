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

var ErrSnapshotData = errors.New("invalid snapshot data")
var ErrSnapshotRequest = errors.New("snapshot request changed")

// A copy never inherits visibility or party membership. The owner check, creation
// and receipt share the source row lock with edits, edition changes and deletion.
func (s *Store) CopyCharacterSnapshot(ctx context.Context, owner int64, source string, version int64, action string, data json.RawMessage) (string, error) {
	var doc struct {
		System string                     `json:"system"`
		Values map[string]json.RawMessage `json:"values"`
	}
	if json.Unmarshal(data, &doc) != nil || len(doc.Values) == 0 || cyberpunkred.ValidateDocument(data) != nil {
		return "", ErrSnapshotData
	}
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return "", err
	}
	defer tx.Rollback(ctx)
	var id, current, template int64
	var edition *int64
	var kind string
	err = tx.QueryRow(ctx, `SELECT c.id,c.version,c.template_id,c.source_version_id,t.name
        FROM dndshare."char" c JOIN dndshare.char_template t ON t.id=c.template_id
        WHERE c.uuid=$1::uuid AND c.user_id=$2 AND NOT c.deleted FOR UPDATE OF c`, source, owner).
		Scan(&id, &current, &template, &edition, &kind)
	if errors.Is(err, pgx.ErrNoRows) {
		return "", ErrNotFound
	}
	if err != nil {
		return "", err
	}
	digest := fmt.Sprintf("%x", sha256.Sum256([]byte(fmt.Sprintf("%d:%s", version, data))))
	var previous, uuid string
	var deleted bool
	err = tx.QueryRow(ctx, `SELECT r.request_hash,c.uuid::text,c.deleted FROM dndshare.character_snapshot_receipt r
        JOIN dndshare."char" c ON c.id=r.copy_id AND c.user_id=$3
        WHERE r.source_id=$1 AND r.client_action_id=$2::uuid`, id, action, owner).Scan(&previous, &uuid, &deleted)
	if err == nil {
		if previous != digest || deleted {
			return "", ErrSnapshotRequest
		}
		return uuid, tx.Commit(ctx)
	}
	if !errors.Is(err, pgx.ErrNoRows) {
		return "", err
	}
	if version != current || edition == nil {
		return "", ErrCharacterVersion
	}
	switch kind {
	case "DND5":
		if doc.System == "cyberpunk-red" || doc.Values["char_name"] != nil || doc.Values["identity"] != nil {
			return "", ErrSnapshotData
		}
	case "VTM20":
		if doc.Values["char_name"] == nil || doc.System == "cyberpunk-red" {
			return "", ErrSnapshotData
		}
	case "CYBERPUNK_RED":
		if doc.System != "cyberpunk-red" || doc.Values["identity"] == nil {
			return "", ErrSnapshotData
		}
	default:
		return "", ErrSnapshotData
	}
	var copyID int64
	err = tx.QueryRow(ctx, `INSERT INTO dndshare."char"(user_id,template_id,source_version_id,data,public_visible,cloned_from_char_id)
        VALUES($1,$2,$3,$4::jsonb,false,$5) RETURNING id,uuid::text`, owner, template, *edition, string(data), id).Scan(&copyID, &uuid)
	if err != nil {
		return "", err
	}
	_, err = tx.Exec(ctx, `INSERT INTO dndshare.character_snapshot_receipt(source_id,client_action_id,copy_id,request_hash)
        VALUES($1,$2::uuid,$3,$4)`, id, action, copyID, digest)
	if err != nil {
		return "", err
	}
	return uuid, tx.Commit(ctx)
}
