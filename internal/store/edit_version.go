package store

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"time"

	"github.com/jackc/pgx/v5"
)

var ErrEditConflict = errors.New("record changed since it was read")

// A relation can be edited from either endpoint without touching this row.
// Hash only the editable edges, never derived names, URLs or scenario usages.
func worldEditVersion(changed time.Time, relations []SessionEntityRelation) string {
	payload, _ := json.Marshal(struct {
		Stamp int64
		Edges []SessionEntityRelation
	}{changed.UnixMicro(), normalizeSessionEntityRelations(relations)})
	sum := sha256.Sum256(payload)
	return hex.EncodeToString(sum[:])
}

// Serialize writers per session before acquiring any entity lock. A writer
// at the opposite end of an edge must not change it between check and replace.
func lockWorldWriter(ctx context.Context, tx pgx.Tx, sessionID int64) error {
	_, err := tx.Exec(ctx, "SELECT pg_advisory_xact_lock(hashtextextended('dndshare.world:' || $1::bigint::text, 0))", sessionID)
	return err
}

func checkWorldEdit(ctx context.Context, tx pgx.Tx, sessionID int64, kind string, id int64, expected string) error {
	if err := lockWorldWriter(ctx, tx, sessionID); err != nil {
		return err
	}
	if !validSessionEntityType(kind) {
		return ErrInvalidWorldReference
	}
	var stamp time.Time
	table := pgx.Identifier{"dndshare", "session_" + kind}.Sanitize()
	err := tx.QueryRow(ctx, "SELECT changed_at FROM "+table+" WHERE session_id=$1 AND id=$2 FOR UPDATE", sessionID, id).Scan(&stamp)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrNotFound
	}
	if err != nil || expected == "" {
		return err
	}
	rows, err := tx.Query(ctx, `SELECT left_type,left_id,right_type,right_id,note
        FROM dndshare.session_entity_relation WHERE session_id=$1 AND
        ((left_type=$2 AND left_id=$3) OR (right_type=$2 AND right_id=$3))`, sessionID, kind, id)
	if err != nil {
		return err
	}
	defer rows.Close()
	var edges []SessionEntityRelation
	for rows.Next() {
		var left, right SessionEntityRelation
		if err := rows.Scan(&left.Type, &left.ID, &right.Type, &right.ID, &left.Note); err != nil {
			return err
		}
		if left.Type == kind && left.ID == id {
			right.Note = left.Note
			edges = append(edges, right)
		} else {
			edges = append(edges, left)
		}
	}
	if err := rows.Err(); err != nil {
		return err
	}
	if worldEditVersion(stamp, edges) != expected {
		return ErrEditConflict
	}
	return nil
}

func checkItemEdit(ctx context.Context, tx pgx.Tx, id, userID int64, admin bool, expected *time.Time) error {
	if expected == nil {
		return nil
	}
	var stamp time.Time
	err := tx.QueryRow(ctx, "SELECT changed_at FROM dndshare.item WHERE id=$1 AND NOT deleted AND ($3 OR user_id=$2) FOR UPDATE", id, userID, admin).Scan(&stamp)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrNotFound
	}
	if err != nil {
		return err
	}
	if !stamp.Equal(*expected) {
		return ErrEditConflict
	}
	return nil
}
