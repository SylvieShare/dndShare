package ru.dndshare.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*

@Serializable
data class SavedMap(
    val draft: MapDraft,
    val title: String = draft.remote.text("name"),
    val sending: SheetPacket? = null,
    val conflict: Boolean = false,
) {
    val id get() = draft.remote.text("id")
    val dirty get() = draft.edits.isNotEmpty() || title != draft.remote.text("name")
    val editable get() = draft.remote["owned"] == JsonPrimitive(true) &&
        draft.remote["publishedAt"] in listOf(null, JsonNull)

    fun packet(): SheetPacket {
        require(editable && !conflict && title.isNotBlank())
        val name = title.trim()
        val edits = if (name == draft.remote.text("name")) draft.edits else
            draft.edits + SheetPatch(path = sheetPath("name"), value = JsonPrimitive(name))
        require(edits.isNotEmpty())
        return draft.packet.copy(patches = edits, mutationId = kotlin.uuid.Uuid.random().toString())
    }
}

class Maps internal constructor(private val http: Transport, private val local: LocalStore) {
    private val lock = Mutex()
    private val queue = DocumentQueue(local, "map-drafts")
    private fun path(id: String) = "/maps/" + segment(id)
    private fun key(id: String) = "map:" + segment(id)

    suspend fun cachedList(group: MapGroup): List<MapSummary>? =
        if (group == MapGroup.Mine) local.record("maps:own") else null

    suspend fun list(group: MapGroup): List<MapSummary> {
        val result = http.get<List<MapSummary>>("/maps?scope=" + group.key)
        if (group == MapGroup.Mine) local.cache("maps:own", result.filter { it.owned })
        return result
    }

    suspend fun cachedModels(): List<TileModel>? = local.record("maps:models")
    suspend fun publicModels(code: String): List<TileModel> =
        http.get("/public/sessions/" + segment(code) + "/map-models")

    suspend fun models(): List<TileModel> {
        val models = http.get<List<TileModel>>("/maps/models")
        local.cache("maps:models", models)
        return models
    }

    suspend fun create(name: String, width: Int, height: Int) =
        http.json("/maps", "POST", buildJsonObject {
            put("name", name.trim())
            put("document", newMapDocument(width, height))
        })
    suspend fun subscribe(id: String, follow: Boolean) {
        http.call("/maps/subscriptions/" + segment(id), if (follow) "PUT" else "DELETE")
    }
    suspend fun copy(id: String) = http.json(path(id) + "/copy", "POST")
    suspend fun display(code: String) = http.json("/public/sessions/" + segment(code) + "/map")
    suspend fun cached(id: String): SavedMap? = local.record(key(id))
    suspend fun pendingIds() = queue.ids().filterTo(mutableSetOf()) { cached(it)?.dirty == true }

    private suspend fun write(previous: SavedMap?, next: SavedMap) {
        val id = next.id
        if (next.dirty && previous?.dirty != true) queue.mark(id, true)
        local.commit(key(id), previous?.let { WireJson.encodeToString(it) }, WireJson.encodeToString(next))
        if (!next.dirty && previous?.dirty == true) queue.mark(id, false)
    }

    private suspend fun remote(id: String): SavedMap {
        val doc = http.json(path(id))
        require(doc.text("id") == id)
        return SavedMap(MapDraft(doc))
    }

    suspend fun open(id: String): SavedMap = lock.withLock {
        val previous = cached(id)
        val fresh = try { remote(id) } catch (error: Problem) {
            if (error.status == 0 && previous != null) return@withLock previous
            if (error.status == 403 || error.status == 404) forget(id, previous)
            throw error
        }
        if (!fresh.editable) {
            forget(id, previous)
            return@withLock fresh
        }
        if (previous != null && (previous.dirty || previous.draft.remote == fresh.draft.remote)) return@withLock previous
        write(previous, fresh)
        fresh
    }

    private suspend fun forget(id: String, previous: SavedMap?) {
        if (previous == null) return
        local.commit(key(id), WireJson.encodeToString(previous), null)
        queue.mark(id, false)
    }

    suspend fun stage(before: SavedMap, after: SavedMap) = lock.withLock {
        require(before.editable && !before.conflict && before.sending == null)
        require(after.draft.remote == before.draft.remote && after.sending == null && !after.conflict)
        if (before != after) write(before, after)
    }

    suspend fun discard(before: SavedMap): SavedMap = lock.withLock {
        require(before.sending == null)
        val fresh = remote(before.id)
        if (fresh.editable) write(before, fresh) else forget(before.id, before)
        fresh
    }

    /** Drafts remain private until the owner presses Save. Persist the exact packet before any I/O. */
    suspend fun save(before: SavedMap): SavedMap = lock.withLock {
        if (before != cached(before.id)) throw Problem(409, "Карта изменена в другом окне. Обновите страницу.")
        val queued = if (before.sending != null) before else before.copy(sending = before.packet()).also { write(before, it) }
        send(queued)
    }

    suspend fun retryPending(except: String? = null) = queue.retry(except) { id ->
        lock.withLock {
            val saved = cached(id)
            if (saved?.sending != null) send(saved)
        }
    }

    private suspend fun send(queued: SavedMap): SavedMap {
        val packet = requireNotNull(queued.sending)
        val result = try {
            http.submit(path(queued.id), packet)
        } catch (error: Problem) {
            when (error.status) {
                409 -> return reconcile(queued)
                400, 422 -> write(queued, queued.copy(sending = null))
                403, 404 -> forget(queued.id, queued)
            }
            throw error
        }
        val fields = applySheetPatches(queued.draft.remote, result.patches)
        val updated = JsonObject(fields + ("revision" to JsonPrimitive(result.version)))
        return SavedMap(MapDraft(updated)).also { write(queued, it) }
    }

    /** Disjoint title and scene edits can be combined. Never merge two scenes cell-by-cell. */
    private suspend fun reconcile(queued: SavedMap): SavedMap {
        val fresh = remote(queued.id)
        if (!fresh.editable) {
            forget(queued.id, queued)
            throw Problem(403, "Карта больше недоступна для изменения.")
        }
        val original = queued.draft.remote
        val scene = queued.draft.document
        val name = queued.title.trim()
        val keepScene = scene != original["document"] && scene != fresh.draft.document
        val keepName = name != original.text("name") && name != fresh.title
        val conflict = (keepScene && original["document"] != fresh.draft.document) ||
            (keepName && original.text("name") != fresh.title)
        val next = if (conflict) queued.copy(sending = null, conflict = true) else fresh.copy(
            draft = if (keepScene) fresh.draft.copy(edits = queued.draft.edits) else fresh.draft,
            title = if (keepName) name else fresh.title,
        )
        write(queued, next)
        return next
    }
}
