package web

import (
	"encoding/json"
	"errors"
	"net/http"
	"strings"

	"dndshare/internal/store"
)

func init() { registerRoutes((*Server).routesCharacters) }

func (s *Server) routesCharacters(mux *http.ServeMux) {
	mux.HandleFunc("GET /api/chars", s.handleGetChars)
	mux.HandleFunc("POST /api/chars", s.handleCreateChar)
	mux.HandleFunc("PUT /api/chars/creation/{action}", s.handleCreateChar)
	mux.HandleFunc("POST /api/chars/poll", s.handlePollChars)
	mux.HandleFunc("GET /api/templates", s.handleGetTemplates)
	mux.HandleFunc("GET /api/char/{uuid}", s.handleGetChar)
	mux.HandleFunc("GET /api/char/{uuid}/version", s.handleGetCharVersion)
	mux.HandleFunc("GET /api/char/{uuid}/sessions", s.handleGetCharSessions)
	mux.HandleFunc("PUT /api/char/{uuid}/public", s.handleUpdatePublicChar)
	mux.HandleFunc("DELETE /api/char/{uuid}", s.handleDeleteChar)
	mux.HandleFunc("POST /api/char/{uuid}/clone", s.handleCloneChar)
	mux.HandleFunc("POST /api/char/{uuid}/snapshot-copy", s.handleSnapshotCopy)
}

// --- GET /api/chars ---

type charactersResponse struct {
	Chars          []store.CharacterItem               `json:"chars"`
	SessionsByChar map[string][]store.CharSessionBrief `json:"sessionsByChar"`
}

func (s *Server) handleGetChars(w http.ResponseWriter, r *http.Request) {
	uid, ok := mustUser(w, r)
	if !ok {
		return
	}
	chars, err := s.store.GetCharacters(r.Context(), uid)
	if err != nil {
		serverError(w, err)
		return
	}
	uuids := make([]string, 0, len(chars))
	for _, c := range chars {
		uuids = append(uuids, c.UUID)
	}
	sessionsByChar, err := s.store.SessionsByCharUUIDs(r.Context(), uuids, uid)
	if err != nil {
		serverError(w, err)
		return
	}
	if sessionsByChar == nil {
		sessionsByChar = map[string][]store.CharSessionBrief{}
	}
	writeJSON(w, http.StatusOK, charactersResponse{Chars: nonNil(chars), SessionsByChar: sessionsByChar})
}

// --- POST /api/chars ---

type characterCreatedResponse struct {
	UUID   string `json:"uuid"`
	CharID *int64 `json:"charId,omitempty"`
}

func (s *Server) handleCreateChar(w http.ResponseWriter, r *http.Request) {
	uid, ok := mustUser(w, r)
	if !ok {
		return
	}
	action := r.PathValue("action")
	if r.Method == http.MethodPut && !isUUID(action) {
		badRequest(w, "Некорректный идентификатор создания")
		return
	}
	var req store.CharacterCreation
	if err := decodeJSON(r, &req); err != nil {
		badRequest(w, "Некорректный запрос")
		return
	}
	if !json.Valid(req.Data) {
		badRequest(w, "Некорректные данные персонажа")
		return
	}
	_, err := s.store.GetTemplate(r.Context(), req.TemplateID)
	if err != nil {
		if errors.Is(err, store.ErrNotFound) {
			notFound(w, "")
			return
		}
		serverError(w, err)
		return
	}
	if req.SourceVersionID == nil {
		badRequest(w, "Версия системы обязательна")
		return
	}
	exists, err := s.store.CharacterEditionMatchesTemplate(r.Context(), req.TemplateID, *req.SourceVersionID)
	if err != nil {
		serverError(w, err)
		return
	}
	if !exists {
		badRequest(w, "Неизвестная версия системы")
		return
	}
	uuid, err := s.store.CreateCharacterRequest(r.Context(), uid, action, req)
	if errors.Is(err, store.ErrCharacterCreation) {
		conflict(w, "Запрос создания изменился или персонаж удалён")
		return
	}
	if err != nil {
		if errors.Is(err, store.ErrNotFound) {
			badRequest(w, "Неизвестная иконка персонажа")
			return
		}
		serverError(w, err)
		return
	}
	resp := characterCreatedResponse{UUID: uuid}
	if char, err := s.store.GetCharacter(r.Context(), uuid); err == nil {
		id := char.ID
		resp.CharID = &id
	}
	writeJSON(w, http.StatusOK, resp)
}

// --- GET /api/templates ---

type templatesResponse struct {
	Templates []store.CharacterTemplate `json:"templates"`
}

func (s *Server) handleGetTemplates(w http.ResponseWriter, r *http.Request) {
	templates, err := s.store.GetTemplates(r.Context())
	if err != nil {
		serverError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, templatesResponse{Templates: nonNil(templates)})
}

// --- GET /api/char/{uuid} ---

type characterResponse struct {
	TemplateName    string          `json:"templateName"`
	SourceVersionID *int64          `json:"sourceVersionId,omitempty"`
	SourceID        *int64          `json:"sourceId,omitempty"`
	SourceName      *string         `json:"sourceName,omitempty"`
	SourceVersion   *string         `json:"sourceVersion,omitempty"`
	IconImageID     *int64          `json:"iconImageId,omitempty"`
	IconImageURL    *string         `json:"iconImageUrl,omitempty"`
	Data            json.RawMessage `json:"data"`
	PublicVisible   bool            `json:"publicVisible"`
	UserID          int64           `json:"userId"`
	Version         int64           `json:"version"`
}

func (s *Server) handleGetChar(w http.ResponseWriter, r *http.Request) {
	char, ok := s.loadCharReadable(w, r)
	if !ok {
		return
	}
	s.writeCharacterResponse(w, r, char)
}

func (s *Server) writeCharacterResponse(w http.ResponseWriter, r *http.Request, char store.CharacterItem) {
	template, err := s.store.GetTemplate(r.Context(), char.TemplateID)
	if err != nil {
		if errors.Is(err, store.ErrNotFound) {
			notFound(w, "")
			return
		}
		serverError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, characterResponse{
		TemplateName:    template.Name,
		SourceVersionID: char.SourceVersionID,
		SourceID:        char.SourceID,
		SourceName:      char.SourceName,
		SourceVersion:   char.SourceVersion,
		IconImageID:     char.IconImageID,
		IconImageURL:    char.IconImageURL,
		Data:            char.Data,
		PublicVisible:   char.PublicVisible,
		UserID:          char.UserID,
		Version:         char.Version,
	})
}

// --- GET /api/char/{uuid}/version ---

type charVersionResponse struct {
	Version int64 `json:"version"`
}

func (s *Server) handleGetCharVersion(w http.ResponseWriter, r *http.Request) {
	char, ok := s.loadCharReadable(w, r)
	if !ok {
		return
	}
	writeJSON(w, http.StatusOK, charVersionResponse{Version: char.Version})
}

// --- GET /api/char/{uuid}/sessions ---

type charSessionsResponse struct {
	Sessions []store.CharSessionBrief `json:"sessions"`
}

func (s *Server) handleGetCharSessions(w http.ResponseWriter, r *http.Request) {
	uid, ok := mustUser(w, r)
	if !ok {
		return
	}
	char, ok := s.loadChar(w, r)
	if !ok {
		return
	}
	if char.UserID != uid {
		unauthorized(w)
		return
	}
	sessions, err := s.store.SessionsByCharUUID(r.Context(), char.UUID, uid)
	if err != nil {
		serverError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, charSessionsResponse{Sessions: nonNil(sessions)})
}

// --- PUT /api/char/{uuid}/public ---

type publicUpdateRequest struct {
	PublicVisible bool `json:"publicVisible"`
}

func (s *Server) handleUpdatePublicChar(w http.ResponseWriter, r *http.Request) {
	uid, ok := mustUser(w, r)
	if !ok {
		return
	}
	char, ok := s.loadChar(w, r)
	if !ok {
		return
	}
	if char.UserID != uid {
		unauthorized(w)
		return
	}
	var req publicUpdateRequest
	if err := decodeJSON(r, &req); err != nil {
		badRequest(w, "Некорректный запрос")
		return
	}
	if err := s.store.UpdatePublicVisible(r.Context(), char.UUID, req.PublicVisible); err != nil {
		serverError(w, err)
		return
	}
	if sessionID, attached, err := s.store.SessionIDForCharacter(r.Context(), char.ID); err == nil && attached {
		s.publishSessionParticipants(sessionID)
	}
	w.WriteHeader(http.StatusNoContent)
}

// --- DELETE /api/char/{uuid} ---

func (s *Server) handleDeleteChar(w http.ResponseWriter, r *http.Request) {
	uid, ok := mustUser(w, r)
	if !ok {
		return
	}
	char, ok := s.loadChar(w, r)
	if !ok {
		return
	}
	if char.UserID != uid {
		unauthorized(w)
		return
	}
	if err := s.store.DeleteCharacter(r.Context(), char.UUID); err != nil {
		serverError(w, err)
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// --- POST /api/char/{uuid}/clone ---

func (s *Server) handleCloneChar(w http.ResponseWriter, r *http.Request) {
	uid, ok := mustUser(w, r)
	if !ok {
		return
	}
	char, ok := s.loadCharReadable(w, r)
	if !ok {
		return
	}
	var dataCopy map[string]any
	if len(char.Data) > 0 {
		if err := json.Unmarshal(char.Data, &dataCopy); err != nil {
			serverError(w, err)
			return
		}
	}
	if dataCopy == nil {
		dataCopy = map[string]any{}
	}
	if template, err := s.store.GetTemplate(r.Context(), char.TemplateID); err == nil {
		if namePath := templateNamePath(template); namePath != "" {
			currentName, _ := getByPath(dataCopy, namePath).(string)
			setByPath(dataCopy, namePath, currentName+" (копия)")
		}
	}
	data, err := json.Marshal(dataCopy)
	if err != nil {
		serverError(w, err)
		return
	}
	var newUUID string
	if char.UserID == uid {
		newUUID, err = s.store.CloneOwnCharacter(r.Context(), uid, char.ID, data)
	} else {
		newUUID, err = s.store.CreateCharacter(r.Context(), uid, char.TemplateID, char.SourceVersionID, nil, data)
	}
	if err != nil {
		serverError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, characterCreatedResponse{UUID: newUUID})
}

// --- POST /api/chars/poll ---

func (s *Server) handlePollChars(w http.ResponseWriter, r *http.Request) {
	uid, ok := mustUser(w, r)
	if !ok {
		return
	}
	var items []store.PollItem
	if err := decodeJSON(r, &items); err != nil {
		badRequest(w, "Некорректный запрос")
		return
	}
	results, err := s.store.PollChars(r.Context(), items, uid)
	if err != nil {
		serverError(w, err)
		return
	}
	writeJSON(w, http.StatusOK, nonNil(results))
}

// --- helpers ---

// loadChar грузит персонажа по {uuid} либо пишет 404.
func (s *Server) loadChar(w http.ResponseWriter, r *http.Request) (store.CharacterItem, bool) {
	uuid := r.PathValue("uuid")
	if !isUUID(uuid) {
		notFound(w, "")
		return store.CharacterItem{}, false
	}
	char, err := s.store.GetCharacter(r.Context(), uuid)
	if err != nil {
		if errors.Is(err, store.ErrNotFound) {
			notFound(w, "")
			return store.CharacterItem{}, false
		}
		serverError(w, err)
		return store.CharacterItem{}, false
	}
	return char, true
}

// loadCharReadable — чтение публичного/своего листа или листа участника своей сессии.
func (s *Server) loadCharReadable(w http.ResponseWriter, r *http.Request) (store.CharacterItem, bool) {
	char, ok := s.loadChar(w, r)
	if !ok {
		return store.CharacterItem{}, false
	}
	uid, authed := optionalUser(r)
	readable, err := canReadCharacter(r.Context(), s.store, char, uid, authed)
	if err != nil {
		serverError(w, err)
		return store.CharacterItem{}, false
	}
	if !readable {
		unauthorized(w)
		return store.CharacterItem{}, false
	}
	return char, true
}

// loadCharWritable — доступ на запись (@UserParam): владелец либо ГМ сессии с этим персонажем, иначе 401.
func (s *Server) loadCharWritable(w http.ResponseWriter, r *http.Request) (int64, store.CharacterItem, bool) {
	uid, ok := mustUser(w, r)
	if !ok {
		return 0, store.CharacterItem{}, false
	}
	char, ok := s.loadChar(w, r)
	if !ok {
		return 0, store.CharacterItem{}, false
	}
	isOwner := char.UserID == uid
	if !isOwner {
		isDm, err := s.store.IsCharInSessionOwnedBy(r.Context(), char.UUID, uid)
		if err != nil {
			serverError(w, err)
			return 0, store.CharacterItem{}, false
		}
		if !isDm {
			unauthorized(w)
			return 0, store.CharacterItem{}, false
		}
	}
	return uid, char, true
}

// templateNamePath is the code-backed identity contract for registered systems.
func templateNamePath(t store.CharacterTemplate) string {
	switch strings.ToUpper(t.Name) {
	case "DND5", "DND5E":
		return "values.name"
	case "VTM20":
		return "values.char_name"
	case "CYBERPUNK_RED":
		return "values.identity.handle"
	default:
		return ""
	}
}

// getByPath читает значение по «a.b.c» из вложенных map (порт CharacterController.getByPath).
func getByPath(data map[string]any, path string) any {
	var cur any = data
	for _, key := range strings.Split(path, ".") {
		m, ok := cur.(map[string]any)
		if !ok {
			return nil
		}
		cur = m[key]
	}
	return cur
}

// setByPath записывает значение по «a.b.c», создавая промежуточные map (порт CharacterController.setByPath).
func setByPath(data map[string]any, path string, value any) {
	parts := strings.Split(path, ".")
	cur := data
	for i := 0; i < len(parts)-1; i++ {
		next, ok := cur[parts[i]].(map[string]any)
		if !ok {
			next = map[string]any{}
			cur[parts[i]] = next
		}
		cur = next
	}
	cur[parts[len(parts)-1]] = value
}

func (s *Server) handleSnapshotCopy(w http.ResponseWriter, r *http.Request) {
	owner, ok := mustUser(w, r)
	if !ok {
		return
	}
	source := r.PathValue("uuid")
	var req struct {
		Version *int64          `json:"baseVersion"`
		Action  string          `json:"clientActionId"`
		Data    json.RawMessage `json:"data"`
	}
	if !isUUID(source) || decodeJSON(r, &req) != nil || req.Version == nil || *req.Version < 0 || !isUUID(req.Action) {
		badRequest(w, "Проверьте параметры снимка")
		return
	}
	id, err := s.store.CopyCharacterSnapshot(r.Context(), owner, source, *req.Version, req.Action, req.Data)
	switch {
	case errors.Is(err, store.ErrNotFound):
		notFound(w, "Лист недоступен")
	case errors.Is(err, store.ErrSnapshotData):
		badRequest(w, "Снимок не соответствует листу")
	case errors.Is(err, store.ErrSnapshotRequest), errors.Is(err, store.ErrCharacterVersion):
		conflict(w, "Лист или запрос изменился")
	case err != nil:
		serverError(w, err)
	default:
		writeJSON(w, http.StatusOK, characterCreatedResponse{UUID: id})
	}
}
