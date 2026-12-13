package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.CreationDraft
import ru.dndshare.client.model.*

@Serializable
data class SavedSheet(val sheet: CharacterSheet, val draft: SheetDraft = SheetDraft()) {
    val displayed get() = SheetSnapshot(sheet, draft).displayed
    val pending get() = draft.edits.isNotEmpty()
}

internal fun SheetPacket.payload(): JsonObject = buildJsonObject {
    put("baseVersion", baseVersion)
    put("mutationId", mutationId)
    put("patches", buildJsonArray {
        for (patch in patches) add(buildJsonObject {
            put("op", patch.op)
            put("path", JsonArray(patch.path))
            if (patch.op != "remove") put("value", patch.value)
            patch.idField?.let { put("idField", it) }
            patch.beforeId?.let { put("beforeId", it) }
        })
    })
    if (metadata.isNotEmpty()) put("metadata", JsonArray(metadata))
}

class Characters internal constructor(
    private val http: Transport, private val local: LocalStore, private val account: Account,
) {
    private val lock = Mutex()
    private suspend fun mark(id: String, pending: Boolean) {
        repeat(5) {
            val previous = local.read("pending")
            val ids = previous?.let { WireJson.decodeFromString<Set<String>>(it) }.orEmpty()
            val next = if (pending) ids + id else ids - id
            if (next == ids || local.replace("pending", previous,
                    next.takeIf { it.isNotEmpty() }?.let { WireJson.encodeToString(it) })) return
        }
        throw Problem(409, "Не удалось обновить очередь. Повторите попытку.")
    }

    /** Mark before storing the draft. A crash may leave an empty marker, never an untracked edit. */
    suspend fun retryPending(except: String? = null) {
        val ids = local.record<Set<String>>("pending").orEmpty()
        for (id in ids) {
            if (id == except) continue
            try {
                val current = cached(id)
                if (current?.pending != true) mark(id, false)
                else if (current.draft.blocked == null) flush(id)
            } catch (failure: Exception) {
                failure.explanation()
                if (failure is Problem && failure.status == 0) break
            }
        }
    }

    private fun path(id: String) = "/char/" + segment(id)

    suspend fun cachedList(): CharactersReply? = local.record("chars")
    suspend fun list(): CharactersReply {
        val reply = http.get<CharactersReply>("/chars")
        local.cache("chars", reply)
        account.charactersChanged(reply.chars.isNotEmpty())
        return reply
    }

    suspend fun templates(): List<CharacterTemplate> {
        val result = try {
            http.json("/templates")
        } catch (failure: Problem) {
            if (failure.status == 0) local.record<List<CharacterTemplate>>("templates")?.let { return it }
            throw failure
        }
        return WireJson.decodeFromJsonElement<List<CharacterTemplate>>(result.getValue("templates"))
            .also { local.cache("templates", it) }
    }

    suspend fun draft(edition: Long): CreationDraft? = local.record("wizard:$edition")

    suspend fun saveDraft(draft: CreationDraft) = local.cache("wizard:" + draft.editionId, draft)
    suspend fun clearDraft(edition: Long) {
        val key = "wizard:$edition"
        val current = local.read(key)
        local.replace(key, current, null)
    }

    suspend fun create(template: Long, edition: Long, document: JsonObject): String {
        val id = http.json("/chars", "POST", buildJsonObject {
            put("templateId", template)
            put("sourceVersionId", edition)
            put("data", document)
        }).text("uuid")
        account.charactersChanged(true)
        return segment(id)
    }

    suspend fun clone(id: String): String = segment(http.json(path(id) + "/clone", "POST").text("uuid"))
    suspend fun visibility(id: String, visible: Boolean) {
        http.call(path(id) + "/public", "PUT", buildJsonObject { put("publicVisible", visible) })
    }

    suspend fun history(id: String) = http.json(path(id) + "/history")
    suspend fun cached(id: String): SavedSheet? = local.record("sheet:$id")

    suspend fun open(id: String): SavedSheet = lock.withLock {
        val key = "sheet:$id"
        val prev = local.read(key)
        val saved = prev?.let { WireJson.decodeFromString<SavedSheet>(it) }
        if (saved?.pending == true) return@withLock saved
        val remote = try { http.get<CharacterSheet>(path(id)) } catch (e: Problem) {
            if (e.status == 403 || e.status == 404) local.replace(key, prev, null)
            throw e
        }
        val fresh = SavedSheet(remote, saved?.draft ?: SheetDraft())
        // Only owned sheets are available persistently. Guests and guests of a session retain no foreign copy.
        if (remote.userId == account.state.value.user?.id) local.commit(key, prev, WireJson.encodeToString(fresh))
        fresh
    }

    suspend fun edit(id: String, previous: SavedSheet, patches: List<SheetPatch>): SavedSheet =
        change(id, previous) { doc, draft ->
            val edit = createSheetEdit(doc, patches)
            val history = sheetHistoryStep(doc, patches)
            draft.copy(edits = draft.edits + edit, undo = (draft.undo + history).takeLast(50), redo = emptyList())
        }

    suspend fun undo(id: String, previous: SavedSheet, redo: Boolean): SavedSheet =
        change(id, previous) { doc, draft ->
            val step = (if (redo) draft.redo else draft.undo).last()
            draft.copy(
                edits = draft.edits + historyEdit(step, doc, redo),
                undo = if (redo) draft.undo + step else draft.undo.dropLast(1),
                redo = if (redo) draft.redo.dropLast(1) else draft.redo + step,
            )
        }

    private suspend fun change(id: String, previous: SavedSheet, amend: (JsonObject, SheetDraft) -> SheetDraft) =
        lock.withLock {
            require(previous.sheet.userId == account.state.value.user?.id && previous.draft.blocked == null)
            val next = previous.copy(draft = amend(previous.displayed.data, previous.draft))
            mark(id, true)
            write(id, previous, next)
            next
        }

    private suspend fun write(id: String, before: SavedSheet, after: SavedSheet) =
        local.commit("sheet:$id", WireJson.encodeToString(before), WireJson.encodeToString(after))

    suspend fun discardConflict(id: String): SavedSheet = lock.withLock {
        val previous = requireNotNull(cached(id))
        require(previous.draft.blocked != null)
        val fresh = SavedSheet(http.get<CharacterSheet>(path(id)))
        write(id, previous, fresh)
        mark(id, false)
        fresh
    }

    /** The immutable packet is persisted before I/O, including the original mutation id. */
    suspend fun flush(id: String): SavedSheet = lock.withLock {
        var saved = requireNotNull(cached(id))
        require(saved.sheet.userId == account.state.value.user?.id)
        var retries = 0
        while (saved.pending && saved.draft.blocked == null) {
            val edit = saved.draft.edits.first()
            val packet = saved.draft.sending ?: SheetPacket(saved.sheet.version, edit.id, edit.patches, edit.metadata)
            if (saved.draft.sending == null) {
                val marked = saved.copy(draft = saved.draft.copy(sending = packet))
                write(id, saved, marked)
                saved = marked
            }
            val next = try {
                val body = http.call(path(id) + "/data", "PATCH", packet.payload())
                val receipt = WireJson.decodeFromString<SheetChange>(body)
                require(receipt.mutationId == packet.mutationId && receipt.fromVersion == packet.baseVersion)
                val updated = saved.sheet.copy(
                    data = applySheetPatches(saved.sheet.data, receipt.patches), version = receipt.version,
                )
                SavedSheet(updated, saved.draft.copy(edits = saved.draft.edits.drop(1), sending = null))
            } catch (error: Problem) {
                if (error.status != 409 || retries++ >= 2) throw error
                val remote = http.get<CharacterSheet>(path(id))
                rebase(saved, remote)
            }
            write(id, saved, next)
            saved = next
        }
        if (!saved.pending) mark(id, false)
        saved
    }

    private fun rebase(saved: SavedSheet, remote: CharacterSheet): SavedSheet {
        var cursor = remote.data
        val remaining = mutableListOf<SheetEdit>()
        for (edit in saved.draft.edits) {
            val updated = runCatching {
                val moved = requireNotNull(rebaseSheetEdit(edit, cursor))
                cursor = applySheetPatches(cursor, moved.patches)
                moved
            }.getOrNull() ?: return saved.copy(draft = saved.draft.copy(
                blocked = "Эти же поля изменены на другом устройстве. Ваши правки сохранены локально.",
            ))
            if (updated.patches.isNotEmpty() || updated.metadata.isNotEmpty()) remaining.add(updated)
        }
        return SavedSheet(remote, saved.draft.copy(edits = remaining, sending = null))
    }
}
