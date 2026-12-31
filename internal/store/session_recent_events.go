package store

import "context"

// A timeline ID is assigned before its transaction commits. Rechecking the
// visible window also catches lower IDs committed after a later cursor.
func (s *Store) RecentSessionEvents(ctx context.Context, sessionID, userID int64) ([]SessionEvent, error) {
	rows, err := s.pool.Query(ctx, sessionEventSelect+sessionEventReadAccess+` AND e.session_id=$1 ORDER BY e.id DESC LIMIT 200`, sessionID, userID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	result := []SessionEvent{}
	for rows.Next() {
		event, err := scanVisibleSessionEvent(rows, userID, "")
		if err != nil {
			return nil, err
		}
		result = append(result, event)
	}
	return result, rows.Err()
}

// Older unresolved damage choices have their own bounded window. Keep the
// normal journal cursor and the actor visibility rules unchanged.
func (s *Store) EarlierSpellChoices(ctx context.Context, sessionID, userID, before int64) ([]SessionEvent, error) {
	rows, err := s.pool.Query(ctx, sessionEventSelect+sessionEventReadAccess+` AND e.session_id=$1 AND e.id<$3
        AND e.event_type='dice_roll' AND e.data#>>'{sequence,hits,-1,status}'='choice'
        AND e.data#>>'{sequence,finished}' IS DISTINCT FROM 'true'
        ORDER BY e.id DESC LIMIT 32`, sessionID, userID, before)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	result := []SessionEvent{}
	for rows.Next() {
		event, err := scanVisibleSessionEvent(rows, userID, "")
		if err != nil {
			return nil, err
		}
		result = append(result, event)
	}
	return result, rows.Err()
}
