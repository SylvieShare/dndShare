package store

import (
	"context"
	"crypto/sha256"
	"encoding/json"
	"errors"
	"fmt"

	"github.com/jackc/pgx/v5"
)

var ErrCatalogueCreation = errors.New("catalogue creation changed or no longer available")

type ItemCreation struct {
	ItemMetadataPatch
	TypeID           int64           `json:"typeId"`
	Name             string          `json:"name"`
	Data             json.RawMessage `json:"data"`
	ParentID         *int64          `json:"parentId"`
	ContentSourceIDs *[]int64        `json:"contentSourceIds"`
}

type SuggestCreation struct {
	Value string  `json:"value"`
	Code  *string `json:"code"`
	Color *string `json:"color"`
	Desc  *string `json:"desc"`
}

// Only the account owns the receipt. A removed or published record must not
// become another private copy on late delivery, so the receipt outlives the row.
type catalogueReceipt struct {
	owner                int64
	action, kind, digest string
	existing             int64
}

func beginCatalogueCreation(ctx context.Context, tx pgx.Tx, owner int64, action, kind string, input any) (catalogueReceipt, error) {
	receipt := catalogueReceipt{owner: owner, action: action, kind: kind}
	if action == "" {
		return receipt, nil
	}
	body, err := json.Marshal(input)
	if err != nil {
		return receipt, err
	}
	receipt.digest = fmt.Sprintf("%x", sha256.Sum256(body))
	// Serialize the first insert as well as retries. The primary key remains
	// authoritative even if two unrelated actions share a lock bucket.
	_, err = tx.Exec(ctx, `SELECT pg_advisory_xact_lock(hashtextextended('catalogue:'||$1::uuid::text,$2::bigint))`, action, owner)
	if err != nil {
		return receipt, err
	}
	var previousKind, previousDigest string
	err = tx.QueryRow(ctx, `SELECT entity_kind,entity_id,request_hash FROM dndshare.catalogue_creation_receipt
        WHERE user_id=$1 AND client_action_id=$2::uuid`, owner, action).Scan(&previousKind, &receipt.existing, &previousDigest)
	if errors.Is(err, pgx.ErrNoRows) {
		return receipt, nil
	}
	if err != nil {
		return receipt, err
	}
	if previousKind != kind || previousDigest != receipt.digest {
		return receipt, ErrCatalogueCreation
	}
	return receipt, nil
}

func (r catalogueReceipt) save(ctx context.Context, tx pgx.Tx, id int64) error {
	if r.action == "" {
		return nil
	}
	_, err := tx.Exec(ctx, `INSERT INTO dndshare.catalogue_creation_receipt
        (user_id,client_action_id,entity_kind,entity_id,request_hash) VALUES ($1,$2::uuid,$3,$4,$5)`,
		r.owner, r.action, r.kind, id, r.digest)
	return err
}

func (s *Store) CreateSuggest(ctx context.Context, owner, typeID int64, action string, req SuggestCreation) (Suggest, error) {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return Suggest{}, err
	}
	defer tx.Rollback(ctx)
	receipt, err := beginCatalogueCreation(ctx, tx, owner, action, "suggest", struct {
		Type int64
		SuggestCreation
	}{typeID, req})
	if err != nil {
		return Suggest{}, err
	}
	if receipt.existing != 0 {
		word, err := scanSuggest(tx.QueryRow(ctx, suggestSelect+` WHERE s.id=$1 AND s.type_id=$2 AND s.user_id=$3 FOR SHARE OF s`, receipt.existing, typeID, owner))
		if errors.Is(err, pgx.ErrNoRows) {
			return Suggest{}, ErrCatalogueCreation
		}
		if err != nil {
			return Suggest{}, err
		}
		return word, tx.Commit(ctx)
	}
	var id int64
	err = tx.QueryRow(ctx, `INSERT INTO dndshare.suggest(type_id,user_id,value,code,color,"desc")
        VALUES ($1,$2,$3,$4,$5,$6) RETURNING id`, typeID, owner, req.Value, req.Code, req.Color, req.Desc).Scan(&id)
	if err != nil {
		return Suggest{}, err
	}
	if err = receipt.save(ctx, tx, id); err != nil {
		return Suggest{}, err
	}
	return Suggest{ID: id, TypeID: typeID, UserID: &owner, Value: req.Value, Code: req.Code, Color: req.Color, Desc: req.Desc}, tx.Commit(ctx)
}
