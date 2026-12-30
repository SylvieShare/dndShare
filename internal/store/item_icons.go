package store

import (
	"context"
	"errors"
	"time"

	"github.com/jackc/pgx/v5"
)

// ItemIconRefs contains storage rows that stopped being referenced by an item
// mutation. Callers may remove them after the transaction commits.
type ItemIconRefs struct {
	SVGID        *int64
	ImageID      *int64
	CoverImageID *int64
}

// CheckItemImageEdit rejects a stale or unauthorized request before uploading to S3.
// ChangeItemImage repeats the check under row lock to close the race window.
func (s *Store) CheckItemImageEdit(ctx context.Context, itemID, actorUserID int64, isAdmin bool, expected *time.Time) error {
	var stamp time.Time
	err := s.pool.QueryRow(ctx,
		`SELECT changed_at FROM dndshare.active_item WHERE id = $1 AND ($2 OR user_id = $3)`,
		itemID, isAdmin, actorUserID,
	).Scan(&stamp)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrNotFound
	}
	if err == nil && expected != nil && !stamp.Equal(*expected) {
		return ErrEditConflict
	}
	return err
}

// ItemImageUpload is already in object storage. Only the transaction may
// attach it to the catalogue and return references eligible for cleanup.
type ItemImageUpload struct {
	Key, URL, FileName, MimeType string
	Size                         int64
}

// ChangeItemImage sets or clears exactly one slot. Both the authorization
// and revision are checked on the locked row after any remote upload.
func (s *Store) ChangeItemImage(ctx context.Context, itemID, actorUserID int64, isAdmin bool,
	slot string, upload *ItemImageUpload, expected *time.Time) (int64, ItemIconRefs, error) {
	var empty ItemIconRefs
	if slot != "icon" && slot != "cover" {
		return 0, empty, errors.New("invalid item image slot")
	}
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return 0, empty, err
	}
	defer tx.Rollback(ctx)
	// Keep the lock order used by catalogue updates and the sync trigger.
	if _, err = tx.Exec(ctx, `SELECT pg_advisory_xact_lock(1145980229)`); err != nil {
		return 0, empty, err
	}
	var owner *int64
	var stamp time.Time
	var old ItemIconRefs
	err = tx.QueryRow(ctx, `SELECT user_id,changed_at,icon_svg_id,icon_image_id,cover_image_id
        FROM dndshare.active_item WHERE id=$1 AND ($2 OR user_id=$3) FOR UPDATE`,
		itemID, isAdmin, actorUserID).Scan(&owner, &stamp, &old.SVGID, &old.ImageID, &old.CoverImageID)
	if errors.Is(err, pgx.ErrNoRows) {
		return 0, empty, ErrNotFound
	}
	if err != nil {
		return 0, empty, err
	}
	if expected != nil && !stamp.Equal(*expected) {
		return 0, empty, ErrEditConflict
	}

	var imageID int64
	if upload != nil {
		err = tx.QueryRow(ctx, `INSERT INTO dndshare.storage_image (user_id,"key",url,"type",file_name,mime_type,file_size)
            VALUES ($1,$2,$3,$4,NULLIF($5,''),NULLIF($6,''),$7) RETURNING id`,
			owner, upload.Key, upload.URL, "item_"+slot, upload.FileName, upload.MimeType, upload.Size).Scan(&imageID)
		if err != nil {
			return 0, empty, err
		}
	}
	var replacement *int64
	if upload != nil {
		replacement = &imageID
	}
	if slot == "cover" {
		old.SVGID, old.ImageID = nil, nil
		_, err = tx.Exec(ctx, `UPDATE dndshare.item SET cover_image_id=$1 WHERE id=$2`, replacement, itemID)
	} else {
		old.CoverImageID = nil
		_, err = tx.Exec(ctx, `UPDATE dndshare.item SET icon_svg_id=NULL,icon_image_id=$1 WHERE id=$2`, replacement, itemID)
	}
	if err != nil {
		return 0, empty, err
	}
	if err = tx.Commit(ctx); err != nil {
		return 0, empty, err
	}
	return imageID, old, nil
}
