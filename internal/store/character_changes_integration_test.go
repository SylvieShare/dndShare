package store

import (
	"context"
	"dndshare/internal/documentpatch"
	"encoding/json"
	"errors"
	"testing"
)

func testCharacterDocumentHistory(t *testing.T, s *Store) {
	ctx := WithDocumentActor(context.Background(), 1)
	if _, err := s.pool.Exec(ctx, `INSERT INTO dndshare."char"(id,user_id,data) VALUES(7701,1,'{"values":{"hp":{"current":10},"items":[{"uid":"stable","count":2}]}}'),(7702,2,'{"values":{"hp":{"current":20}}}')`); err != nil {
		t.Fatal(err)
	}
	defer s.pool.Exec(ctx, `DELETE FROM dndshare."char" WHERE id IN(7701,7702)`)
	before := json.RawMessage(`{"values":{"hp":{"current":10},"items":[{"uid":"stable","count":2}]}}`)
	after := json.RawMessage(`{"values":{"hp":{"current":8},"items":[{"uid":"stable","count":1}]}}`)
	id := "71000000-0000-4000-8000-000000000001"
	mutation := WithDocumentMutation(ctx, id, "request-hash", json.RawMessage(`[{"action":"health"}]`))
	beforeDoc, _ := decodeTransferDocument(before)
	otherDoc, _ := decodeTransferDocument(json.RawMessage(`{"values":{"hp":{"current":19}}}`))
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	version := int64(1)
	if _, err = persistCharacterDocument(mutation, tx, 7701, after, &version); err != nil {
		t.Fatal(err)
	}
	if err = tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	change, err := s.CharacterMutation(ctx, 7701, id)
	if err != nil {
		t.Fatal(err)
	}
	if change.Version != 2 || change.FromVersion != 1 || change.AuthorUserID == nil || *change.AuthorUserID != 1 || change.RequestHash != "request-hash" {
		t.Fatalf("invalid receipt: %+v", change)
	}
	restored, err := documentpatch.Apply(after, change.Inverse)
	if err != nil {
		t.Fatal(err)
	}
	a, _ := documentpatch.Decode(before)
	b, _ := documentpatch.Decode(restored)
	if !documentpatch.Equal(a, b) {
		t.Fatalf("inverse: %s", restored)
	}
	tx, err = s.pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if _, err = persistCharacterDocument(ctx, tx, 7701, before, &version); !errors.Is(err, ErrCharacterVersion) {
		t.Fatalf("stale version: %v", err)
	}
	_ = tx.Rollback(ctx)
	// Both sides of a domain command carry one transaction ID and roll back together.
	tx, err = s.pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if err = saveTransferDocument(ctx, tx, 7701, beforeDoc); err != nil {
		t.Fatal(err)
	}
	if err = saveTransferDocument(ctx, tx, 7702, otherDoc); err != nil {
		t.Fatal(err)
	}
	_ = tx.Rollback(ctx)
	changes, err := s.CharacterHistory(ctx, 7701, 0)
	if err != nil || len(changes) != 1 {
		t.Fatalf("rollback history: %d %v", len(changes), err)
	}
	tx, err = s.pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if err = saveTransferDocument(ctx, tx, 7701, beforeDoc); err != nil {
		t.Fatal(err)
	}
	if err = saveTransferDocument(ctx, tx, 7702, otherDoc); err != nil {
		t.Fatal(err)
	}
	if err = tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	left, err := s.CharacterHistory(ctx, 7701, 0)
	if err != nil {
		t.Fatal(err)
	}
	right, err := s.CharacterHistory(ctx, 7702, 0)
	if err != nil {
		t.Fatal(err)
	}
	if len(left) != 2 || len(right) != 1 || left[0].TransactionID != right[0].TransactionID {
		t.Fatal("domain changes did not share their transaction")
	}
	replay, err := s.CharacterChanges(ctx, 7701, 1)
	if err != nil || len(replay) != 2 {
		t.Fatalf("replay: %d %v", len(replay), err)
	}
	// Metadata-only commands also occupy a version and a position in the history.
	// Interleave another document so a version number cannot be used as an ID cursor.
	tx, err = s.pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	defer tx.Rollback(ctx)
	for i := 0; i < 55; i++ {
		for _, id := range []int64{7701, 7702} {
			if err = bumpCharacterVersion(ctx, tx, id, "publicVisible", i%2 == 0, i%2 != 0); err != nil {
				t.Fatal(err)
			}
		}
	}
	if err = tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	firstPage, err := s.CharacterHistory(ctx, 7701, 0)
	if err != nil || len(firstPage) != 50 {
		t.Fatalf("first page: %d %v", len(firstPage), err)
	}
	cursor := firstPage[49].ID
	secondPage, err := s.CharacterHistory(ctx, 7701, cursor)
	if err != nil || len(secondPage) != 7 || secondPage[0].ID >= cursor || secondPage[6].ID != left[1].ID {
		t.Fatalf("exclusive cursor: %d %v", len(secondPage), err)
	}
	versions := append(firstPage, secondPage...)
	for i := 1; i < len(versions); i++ {
		if versions[i].Version != versions[i-1].FromVersion || versions[i].ID >= versions[i-1].ID {
			t.Fatalf("gap or duplicate at row %d", i)
		}
	}
}

func TestMasterCharacterWriteRechecksMembershipPostgres(t *testing.T) {
	for _, scenario := range []struct {
		name   string
		revoke func(context.Context, *Store) error
	}{
		{"participant leaves", func(ctx context.Context, s *Store) error {
			return s.RemoveSessionParticipantByCharID(ctx, 1, 2)
		}},
		{"session closes", func(ctx context.Context, s *Store) error {
			return s.DeleteGameSession(ctx, 1)
		}},
	} {
		t.Run(scenario.name, func(t *testing.T) {
			f := newTransferFixture(t)
			ctx := t.Context()
			current := f.current(t, 2)
			character := CharacterItem{ID: current.ID, UserID: current.UserID, Version: current.Version}
			const masterID int64 = 3
			saved := json.RawMessage(`{"values":{"name":"Торин","hp":{"current":9}}}`)
			if err := f.store.UpdateCharacterDataWithEvents(WithDocumentActor(ctx, masterID), masterID, character, saved, nil); err != nil {
				t.Fatalf("master with a current membership: %v", err)
			}
			current = f.current(t, 2)
			character.Version = current.Version
			if err := scenario.revoke(ctx, f.store); err != nil {
				t.Fatal(err)
			}
			next := json.RawMessage(`{"values":{"name":"Торин","hp":{"current":8}}}`)
			if err := f.store.UpdateCharacterDataWithEvents(WithDocumentActor(ctx, masterID), masterID, character, next, nil); !errors.Is(err, ErrNotFound) {
				t.Fatalf("expected the transaction to reject a revoked grant, got %v", err)
			}
			after := f.current(t, 2)
			history, err := f.store.CharacterHistory(ctx, 2, 0)
			if err != nil || after.Version != current.Version || string(after.Data) != string(current.Data) || len(history) != 1 {
				t.Fatalf("revoked operation changed the current document or history: %d, %d, %v", after.Version, len(history), err)
			}
			if err := f.store.UpdateCharacterDataWithEvents(WithDocumentActor(ctx, current.UserID), current.UserID, character, next, nil); err != nil {
				t.Fatalf("owner cannot edit after leaving: %v", err)
			}
		})
	}
}
