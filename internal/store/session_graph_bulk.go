package store

import (
	"context"
	"sort"
)

// GraphOrigin describes the last confirmed coordinates, before a local drag.
type GraphOrigin struct {
	X        *float64 `json:"x"`
	Y        *float64 `json:"y"`
	ParentID int64    `json:"parentId"`
}

// GraphNodePosition is one persisted node coordinate in a narrative canvas.
type GraphNodePosition struct {
	ID       int64        `json:"id"`
	X        float64      `json:"x"`
	Y        float64      `json:"y"`
	Expected *GraphOrigin `json:"expected,omitempty"`
}

func graphNodeQueries(level string) (membership, update string, ok bool) {
	switch level {
	case "chapters":
		return `SELECT count(*) FROM dndshare.session_chapter
			 WHERE session_id = $1 AND id = ANY($2)`,
			`UPDATE dndshare.session_chapter SET position_x = $2, position_y = $3 WHERE id = $1`, true
	case "scenes":
		return `SELECT count(*)
			 FROM dndshare.session_scene scene
			 JOIN dndshare.session_chapter chapter ON chapter.id = scene.chapter_id
			 WHERE chapter.session_id = $1 AND scene.id = ANY($2)`,
			`UPDATE dndshare.session_scene SET position_x = $2, position_y = $3 WHERE id = $1`, true
	case "blocks":
		return `SELECT count(*)
			 FROM dndshare.session_scene_item item
			 JOIN dndshare.session_scene scene ON scene.id = item.scene_id
			 JOIN dndshare.session_chapter chapter ON chapter.id = scene.chapter_id
			 WHERE chapter.session_id = $1 AND item.id = ANY($2)`,
			`UPDATE dndshare.session_scene_item SET position_x = $2, position_y = $3 WHERE id = $1`, true
	default:
		return "", "", false
	}
}

// UpdateGraphNodePositions atomically validates and persists a group movement.
func (s *Store) UpdateGraphNodePositions(ctx context.Context, sessionID int64, level string, positions []GraphNodePosition) error {
	membership, update, ok := graphNodeQueries(level)
	if !ok {
		return ErrNotFound
	}
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx)
	ids := make([]int64, len(positions))
	for index, position := range positions {
		ids[index] = position.ID
	}
	var count int
	if err := tx.QueryRow(ctx, membership, sessionID, ids).Scan(&count); err != nil {
		return err
	}
	if count != len(positions) {
		return ErrNotFound
	}
	// Lock overlapping groups in a stable order. Each conditional UPDATE rechecks
	// the current row after waiting for any concurrent writer.
	ordered := append([]GraphNodePosition(nil), positions...)
	sort.Slice(ordered, func(i, j int) bool { return ordered[i].ID < ordered[j].ID })
	parent := map[string]string{"chapters": "arc_id", "scenes": "chapter_id", "blocks": "scene_id"}[level]
	for _, position := range ordered {
		query := update
		args := []any{position.ID, position.X, position.Y}
		if origin := position.Expected; origin != nil {
			if origin.X == nil || origin.Y == nil || origin.ParentID <= 0 {
				return ErrEditConflict
			}
			query += " AND position_x=$4 AND position_y=$5 AND " + parent + "=$6"
			args = append(args, *origin.X, *origin.Y, origin.ParentID)
		}
		result, err := tx.Exec(ctx, query, args...)
		if err != nil {
			return err
		}
		if result.RowsAffected() != 1 {
			if position.Expected != nil {
				return ErrEditConflict
			}
			return ErrNotFound
		}
	}
	return tx.Commit(ctx)
}

// UpdateGraphNodeStatus atomically updates chapter or scene nodes after validating that
// every requested node belongs to the session.
func (s *Store) UpdateGraphNodeStatus(ctx context.Context, sessionID int64, level string, ids []int64, status string) error {
	if level != "chapters" && level != "scenes" {
		return ErrNotFound
	}
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx)
	query := `UPDATE dndshare.session_chapter SET status = $3
		 WHERE session_id = $1 AND id = ANY($2)`
	if level == "scenes" {
		query = `UPDATE dndshare.session_scene scene SET status = $3
			 FROM dndshare.session_chapter chapter
			 WHERE scene.chapter_id = chapter.id AND chapter.session_id = $1 AND scene.id = ANY($2)`
	}
	result, err := tx.Exec(ctx, query, sessionID, ids, status)
	if err != nil {
		return err
	}
	if result.RowsAffected() != int64(len(ids)) {
		return ErrNotFound
	}
	return tx.Commit(ctx)
}

// DeleteGraphNodes atomically deletes selected nodes. Chapters with scenes are
// intentionally rejected as a whole, matching single-chapter deletion.
func (s *Store) DeleteGraphNodes(ctx context.Context, sessionID int64, level string, ids []int64) (bool, error) {
	membership, _, ok := graphNodeQueries(level)
	if !ok {
		return false, ErrNotFound
	}
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return false, err
	}
	defer tx.Rollback(ctx)
	var count int
	if err := tx.QueryRow(ctx, membership, sessionID, ids).Scan(&count); err != nil {
		return false, err
	}
	if count != len(ids) {
		return false, ErrNotFound
	}

	var resultCount int64
	switch level {
	case "chapters":
		var scenes int
		if err := tx.QueryRow(ctx,
			`SELECT count(*) FROM dndshare.session_scene WHERE chapter_id = ANY($1)`, ids,
		).Scan(&scenes); err != nil {
			return false, err
		}
		if scenes > 0 {
			return false, nil
		}
		if _, err := tx.Exec(ctx,
			`UPDATE dndshare."session" SET current_chapter_id = NULL
			 WHERE id = $1 AND current_chapter_id = ANY($2)`, sessionID, ids); err != nil {
			return false, err
		}
		result, err := tx.Exec(ctx,
			`DELETE FROM dndshare.session_chapter WHERE session_id = $1 AND id = ANY($2)`, sessionID, ids)
		if err != nil {
			return false, err
		}
		resultCount = result.RowsAffected()
	case "scenes":
		if _, err := tx.Exec(ctx,
			`DELETE FROM dndshare.session_scene_item WHERE scene_id = ANY($1)`, ids); err != nil {
			return false, err
		}
		result, err := tx.Exec(ctx, `DELETE FROM dndshare.session_scene WHERE id = ANY($1)`, ids)
		if err != nil {
			return false, err
		}
		resultCount = result.RowsAffected()
	case "blocks":
		result, err := tx.Exec(ctx, `DELETE FROM dndshare.session_scene_item WHERE id = ANY($1)`, ids)
		if err != nil {
			return false, err
		}
		resultCount = result.RowsAffected()
	}
	if resultCount != int64(len(ids)) {
		return false, ErrNotFound
	}
	if err := tx.Commit(ctx); err != nil {
		return false, err
	}
	return true, nil
}
