package store

import "context"

// Legacy callers without a revision use the same locked write as the HTTP API.
func (s *Store) SetItemCoverImage(ctx context.Context, itemID, actorUserID int64, isAdmin bool, key, url, fileName, mimeType string, fileSize int64) (int64, ItemIconRefs, error) {
	return s.ChangeItemImage(ctx, itemID, actorUserID, isAdmin, "cover", &ItemImageUpload{
		Key: key, URL: url, FileName: fileName, MimeType: mimeType, Size: fileSize,
	}, nil)
}

func (s *Store) ClearItemCover(ctx context.Context, itemID, actorUserID int64, isAdmin bool) (ItemIconRefs, error) {
	_, refs, err := s.ChangeItemImage(ctx, itemID, actorUserID, isAdmin, "cover", nil, nil)
	return refs, err
}
