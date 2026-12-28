package store

import (
	"context"
	"encoding/json"
	"errors"
	"time"

	"github.com/jackc/pgx/v5"
)

// CreateBase — создать базовый (user_id NULL) предмет.
func (s *Store) CreateBase(ctx context.Context, name, nameEn string, data json.RawMessage, typeID int64, parentID *int64, automation ItemMetadataPatch) (Item, error) {
	if err := automation.Validate(); err != nil {
		return Item{}, err
	}
	meta := automation.Initial()
	hidden := automation.Hidden != nil && *automation.Hidden
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return Item{}, err
	}
	defer tx.Rollback(ctx)
	if automation.Compatibility != nil || automation.DerivedFromItemID != nil || automation.ParentID != nil || automation.Hidden != nil {
		if _, err = tx.Exec(ctx, `SELECT pg_advisory_xact_lock(1145980229)`); err != nil {
			return Item{}, err
		}
	}
	data = canonicalItemData(data)
	var id int64
	var createdAt, changedAt time.Time
	err = tx.QueryRow(ctx,
		"INSERT INTO dndshare.item (user_id, name, name_en, data, type_id, parent_id, automation_status, automation_note, requires_player_interaction, hidden) VALUES (NULL, $1, $2, CAST($3 AS jsonb), $4, $5, $6, $7, $8, $9) RETURNING id, created_at, changed_at",
		name, nameEn, string(data), typeID, parentID, meta.AutomationStatus, meta.AutomationNote, meta.RequiresPlayerInteraction, hidden,
	).Scan(&id, &createdAt, &changedAt)
	if err != nil {
		return Item{}, err
	}
	if err = setItemDerivation(ctx, tx, id, automation); err != nil {
		return Item{}, err
	}
	if automation.Compatibility != nil {
		if err = setItemCompatibility(ctx, tx, id, *automation.Compatibility); err != nil {
			return Item{}, err
		}
	}
	if err = tx.Commit(ctx); err != nil {
		return Item{}, err
	}

	en := nameEn
	return Item{Compatibility: initialCompatibility(automation), Hidden: hidden, ItemAutomation: meta, ID: id, Name: name, NameEn: &en, Data: data, TypeID: typeID, CreatedAt: createdAt, ChangedAt: changedAt, ParentID: parentID}, nil
}

// Create — создать пользовательский предмет в его default custom source.
func (s *Store) Create(ctx context.Context, userID int64, name string, data json.RawMessage, typeID int64, parentID *int64, automation ItemMetadataPatch) (Item, error) {
	return s.CreateCatalogueItem(ctx, userID, "", ItemCreation{ItemMetadataPatch: automation, TypeID: typeID, Name: name, Data: data, ParentID: parentID})
}

func (s *Store) CreateCatalogueItem(ctx context.Context, userID int64, action string, req ItemCreation) (Item, error) {
	automation, name, data, typeID, parentID := req.ItemMetadataPatch, req.Name, req.Data, req.TypeID, req.ParentID
	if err := automation.Validate(); err != nil {
		return Item{}, err
	}
	meta := automation.Initial()
	hidden := automation.Hidden != nil && *automation.Hidden
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return Item{}, err
	}
	defer tx.Rollback(ctx)
	req.ItemMetadataPatch = automation
	receipt, err := beginCatalogueCreation(ctx, tx, userID, action, "item", req)
	if err != nil {
		return Item{}, err
	}
	if receipt.existing != 0 {
		// The entity may since have been edited, published or deleted. Resolve
		// the current private row through the normal permission-aware reader.
		if err = tx.Commit(ctx); err != nil {
			return Item{}, err
		}
		rows, readErr := s.GetByIds(ctx, []int64{receipt.existing}, &userID)
		if readErr != nil {
			return Item{}, readErr
		}
		if len(rows) != 1 || rows[0].UserID == nil || *rows[0].UserID != userID || rows[0].TypeID != typeID {
			return Item{}, ErrCatalogueCreation
		}
		return rows[0], nil
	}
	if automation.Compatibility != nil || automation.DerivedFromItemID != nil || automation.ParentID != nil || automation.Hidden != nil {
		if _, err = tx.Exec(ctx, `SELECT pg_advisory_xact_lock(1145980229)`); err != nil {
			return Item{}, err
		}
	}
	data = canonicalItemData(data)
	var id, customSourceID int64
	var createdAt, changedAt time.Time
	err = tx.QueryRow(ctx,
		`WITH default_source AS (
		    INSERT INTO dndshare.custom_item_source (user_id, name, is_default)
		    VALUES ($1, 'Мои материалы', true)
		    ON CONFLICT (user_id) WHERE is_default
		    DO UPDATE SET name = dndshare.custom_item_source.name
		    RETURNING id
		)
		INSERT INTO dndshare.item (user_id, name, data, type_id, parent_id, custom_source_id, automation_status, automation_note, requires_player_interaction, hidden)
		SELECT $1, $2, CAST($3 AS jsonb), $4, $5, id, $6, $7, $8, $9 FROM default_source
		RETURNING id, custom_source_id, created_at, changed_at`,
		userID, name, string(data), typeID, parentID, meta.AutomationStatus, meta.AutomationNote, meta.RequiresPlayerInteraction, hidden,
	).Scan(&id, &customSourceID, &createdAt, &changedAt)
	if err != nil {
		return Item{}, err
	}
	if err = setItemDerivation(ctx, tx, id, automation); err != nil {
		return Item{}, err
	}
	if automation.Compatibility != nil {
		if err = setItemCompatibility(ctx, tx, id, *automation.Compatibility); err != nil {
			return Item{}, err
		}
	}
	if req.ContentSourceIDs != nil {
		if err = setItemContentSourcesTx(ctx, tx, id, userID, false, *req.ContentSourceIDs); err != nil {
			return Item{}, err
		}
	}
	if err = receipt.save(ctx, tx, id); err != nil {
		return Item{}, err
	}
	if err = tx.Commit(ctx); err != nil {
		return Item{}, err
	}

	uid := userID
	return Item{Compatibility: initialCompatibility(automation), Hidden: hidden, ItemAutomation: meta, ID: id, UserID: &uid, Name: name, Data: data, TypeID: typeID, CreatedAt: createdAt, ChangedAt: changedAt, ParentID: parentID, CustomSourceID: &customSourceID}, nil
}

// Update — обновить предмет; isAdmin снимает проверку владельца.
func (s *Store) Update(ctx context.Context, id, userID int64, isAdmin bool, name string, nameEn *string, data json.RawMessage, automation ItemMetadataPatch) error {
	return s.UpdateItemChecked(ctx, id, userID, isAdmin, name, nameEn, data, automation, nil, nil)
}

func (s *Store) UpdateItemChecked(ctx context.Context, id, userID int64, isAdmin bool, name string, nameEn *string,
	data json.RawMessage, automation ItemMetadataPatch, sources *[]int64, expected *time.Time) error {
	if err := automation.Validate(); err != nil {
		return err
	}
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx)
	if expected != nil || automation.Compatibility != nil || automation.DerivedFromItemID != nil || automation.ParentID != nil || automation.Hidden != nil {
		if _, err = tx.Exec(ctx, `SELECT pg_advisory_xact_lock(1145980229)`); err != nil {
			return err
		}
	}
	if err := checkItemEdit(ctx, tx, id, userID, isAdmin, expected); err != nil {
		return err
	}
	data = canonicalItemData(data)
	result, err := tx.Exec(ctx,
		`UPDATE dndshare.item SET name = $1, name_en = $2, data = CAST($3 AS jsonb),
            automation_status = COALESCE($7, automation_status),
            automation_note = COALESCE($8, automation_note),
            requires_player_interaction = COALESCE($9, requires_player_interaction),
            hidden = COALESCE($10, hidden)
         WHERE id = $4 AND NOT deleted AND ($6 OR user_id = $5)`,
		name, nameEn, jsonOrEmpty(data), id, userID, isAdmin,
		automation.AutomationStatus, automation.AutomationNote, automation.RequiresPlayerInteraction, automation.Hidden,
	)
	if err == nil && result.RowsAffected() == 0 {
		return ErrNotFound
	}
	if err != nil {
		return err
	}
	if automation.ParentID != nil {
		parent := automation.ParentID
		if *parent < 0 {
			parent = nil
		}
		if err = setItemParent(ctx, tx, id, parent); err != nil {
			return err
		}
	}
	if err = setItemDerivation(ctx, tx, id, automation); err != nil {
		return err
	}
	if automation.Compatibility != nil {
		if err = setItemCompatibility(ctx, tx, id, *automation.Compatibility); err != nil {
			return err
		}
	}
	if err = validateItemEditionGraph(ctx, tx, id); err != nil {
		return err
	}
	if sources != nil {
		if err := setItemContentSourcesTx(ctx, tx, id, userID, isAdmin, *sources); err != nil {
			return err
		}
	}
	return tx.Commit(ctx)
}

func setItemParent(ctx context.Context, tx pgx.Tx, id int64, parentID *int64) error {
	var err error
	if parentID != nil {
		var valid, cycle bool
		if err = tx.QueryRow(ctx, `SELECT EXISTS(SELECT 1 FROM dndshare.active_item i JOIN dndshare.active_item p ON p.id=$2 JOIN dndshare.item_type it ON it.id=i.type_id JOIN dndshare.item_type pt ON pt.id=p.type_id WHERE i.id=$1 AND it.source_id=pt.source_id AND (p.user_id IS NULL OR p.user_id=i.user_id) AND NOT p.hidden)`, id, *parentID).Scan(&valid); err != nil {
			return err
		}
		if !valid {
			return &RulesValidationError{Message: "Родитель недоступен или принадлежит другой системе"}
		}
		if err = tx.QueryRow(ctx, `WITH RECURSIVE chain(id,path) AS (SELECT $2::bigint,ARRAY[$2::bigint] UNION ALL SELECT i.parent_id,chain.path||i.parent_id FROM chain JOIN dndshare.active_item i ON i.id=chain.id WHERE i.parent_id IS NOT NULL AND NOT i.parent_id=ANY(chain.path)) SELECT EXISTS(SELECT 1 FROM chain WHERE id=$1)`, id, *parentID).Scan(&cycle); err != nil {
			return err
		}
		if cycle {
			return &RulesValidationError{Message: "Родительские связи образуют цикл"}
		}
	}
	result, err := tx.Exec(ctx, "UPDATE dndshare.item SET parent_id = $1 WHERE id = $2", parentID, id)
	if err != nil {
		return err
	}
	if result.RowsAffected() == 0 {
		return ErrNotFound
	}
	return nil
}

// MakeBase — сделать предмет базовым (user_id = NULL).
func (s *Store) MakeBase(ctx context.Context, id int64) error {
	return s.MakeBaseChecked(ctx, id, nil)
}

func (s *Store) MakeBaseChecked(ctx context.Context, id int64, expected *time.Time) error {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx)
	if _, err = tx.Exec(ctx, `SELECT pg_advisory_xact_lock(1145980229)`); err != nil {
		return err
	}
	if err := checkItemEdit(ctx, tx, id, 0, true, expected); err != nil {
		return err
	}
	var imageID, coverImageID *int64
	err = tx.QueryRow(ctx,
		`UPDATE dndshare.item
		    SET user_id = NULL, custom_source_id = NULL
		  WHERE id = $1 AND NOT deleted
		  RETURNING icon_image_id, cover_image_id`,
		id,
	).Scan(&imageID, &coverImageID)
	if errors.Is(err, pgx.ErrNoRows) {
		return ErrNotFound
	}
	if err != nil {
		return err
	}
	if err = validateItemEditionGraph(ctx, tx, id); err != nil {
		return err
	}
	if imageID != nil {
		if _, err := tx.Exec(ctx, `UPDATE dndshare.storage_image SET user_id = NULL WHERE id = $1`, *imageID); err != nil {
			return err
		}
	}
	if coverImageID != nil {
		if _, err := tx.Exec(ctx, `UPDATE dndshare.storage_image SET user_id = NULL WHERE id = $1`, *coverImageID); err != nil {
			return err
		}
	}
	return tx.Commit(ctx)
}

// Delete marks an item as deleted; retained rows keep their media references.
func (s *Store) Delete(ctx context.Context, id, userID int64, isAdmin bool) (ItemIconRefs, error) {
	return s.DeleteItemChecked(ctx, id, userID, isAdmin, nil)
}

func (s *Store) DeleteItemChecked(ctx context.Context, id, userID int64, isAdmin bool, expected *time.Time) (ItemIconRefs, error) {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return ItemIconRefs{}, err
	}
	defer tx.Rollback(ctx)
	if expected != nil {
		if _, err = tx.Exec(ctx, "SELECT pg_advisory_xact_lock(1145980229)"); err != nil {
			return ItemIconRefs{}, err
		}
		if err = checkItemEdit(ctx, tx, id, userID, isAdmin, expected); err != nil {
			return ItemIconRefs{}, err
		}
	}
	tag, err := tx.Exec(ctx, "UPDATE dndshare.item SET deleted=true WHERE id=$1 AND NOT deleted AND ($3 OR user_id=$2)", id, userID, isAdmin)
	if err != nil {
		return ItemIconRefs{}, err
	}
	if tag.RowsAffected() == 0 {
		return ItemIconRefs{}, ErrNotFound
	}
	// Soft-deleted items still own their media.
	return ItemIconRefs{}, tx.Commit(ctx)
}

func jsonOrEmpty(data json.RawMessage) string {
	return string(jsonOrEmptyRaw(data))
}

func jsonOrEmptyRaw(data json.RawMessage) json.RawMessage {
	if len(data) == 0 {
		return json.RawMessage("{}")
	}
	return data
}

func canonicalItemData(data json.RawMessage) json.RawMessage {
	data = jsonOrEmptyRaw(data)
	var object map[string]json.RawMessage
	if err := json.Unmarshal(data, &object); err != nil || object == nil {
		return data
	}
	delete(object, "customSourceId")
	delete(object, "custom_source_id")
	canonical, err := json.Marshal(object)
	if err != nil {
		return data
	}
	return canonical
}
