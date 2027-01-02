package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.maps.rows
import ru.dndshare.client.maps.reconcileMapEdit
import ru.dndshare.client.maps.reviewedAtlasMove

enum class MapBook(val endpoint: String, val roots: Set<String>) {
    World("global-maps", setOf("routes","name")),
    Table("maps", setOf("state","document","name")),
}

@Serializable
internal data class MapRequest(
    val id: String, val packet: SheetPacket,
    val before: List<SheetPrecondition> = emptyList(),
    val review: Boolean = false,
)

data class MapSnapshot(val data: JsonObject, val conflict: MapConflict? = null)

class MapConflict internal constructor(
    internal val raw: String, val remote: JsonObject, val changes: List<SheetPatch>,
    internal val replacements: List<SheetPatch>?,
) {
    val canReplace get() = replacements!=null

    fun movesPoint(change: SheetPatch) = replacements.orEmpty().any { it.path==change.path && it.value is JsonObject }
}

/** Serialize edits within a session. A lost response is replayed with the original mutation id. */
class CampaignMaps internal constructor(private val http: Transport, private val local: LocalStore) {
    private val lock = Mutex()
    private val index = DocumentQueue(local,"table-requests")
    private fun path(view: SessionView, book: MapBook): String {
        require(view.master)
        return "/sessions/" + segment(view.session.uuid) + "/" + book.endpoint
    }
    private fun key(view: SessionView, book: MapBook) = "table-maps:" + path(view, book)

    suspend fun load(view: SessionView, book: MapBook): MapSnapshot = lock.withLock {
        val raw = local.read(key(view, book))
        if (raw == null) MapSnapshot(http.json(path(view,book))) else deliver(view,book,raw)
    }

    suspend fun apply(view: SessionView, book: MapBook, map: JsonObject, change: SheetPatch) =
        apply(view,book,map,listOf(change))

    suspend fun apply(view: SessionView, book: MapBook, map: JsonObject, changes: List<SheetPatch>) = lock.withLock {
        val key = key(view, book)
        val raw = command(book,map,changes)
        index.putCommand(key,raw)
        deliver(view,book,raw)
    }

    private fun command(book: MapBook, map: JsonObject, changes: List<SheetPatch>): String {
        require(changes.all { it.path.first().jsonPrimitive.content in book.roots })
        val edit = createSheetEdit(map,changes)
        val packet = SheetPacket(map.text("revision").toLong(),edit.id,changes)
        return WireJson.encodeToString(MapRequest(segment(map.text("id")),packet,edit.before))
    }

    suspend fun resolve(view: SessionView, book: MapBook, conflict: MapConflict, keepLocal: Boolean) = lock.withLock {
        val key = key(view,book)
        if (!keepLocal) {
            index.clearCommand(key,conflict.raw)
            return@withLock MapSnapshot(http.json(path(view,book)))
        }
        // Preserve the rest of each reviewed row and keep this revision as the base.
        val raw = command(book,conflict.remote,requireNotNull(conflict.replacements))
        index.commit(key,LocalChange(key,conflict.raw,raw),true)
        deliver(view,book,raw)
    }

    private suspend fun deliver(view: SessionView, book: MapBook, initial: String): MapSnapshot {
        val key = key(view,book)
        val url = path(view,book)
        var raw = initial
        var attempted = false
        while (true) {
            val request = WireJson.decodeFromString<MapRequest>(raw)
            val packet = request.packet
            if (!request.review) {
                val accepted = try {
                    http.submit(url + "/" + segment(request.id),packet)
                    true
                } catch (problem: Problem) {
                    if (problem.status != 409) {
                        if (problem.status in setOf(400,403,404,413,422)) index.clearCommand(key,raw)
                        throw problem
                    }
                    false
                }
                if (accepted) {
                    index.clearCommand(key,raw)
                    return MapSnapshot(http.json(url))
                }
            }
            val data = try { http.json(url) } catch (problem: Problem) {
                if (problem.status in setOf(403,404)) index.clearCommand(key,raw)
                throw problem
            }
            if (data["maps"] !is JsonArray) throw Problem(502,"Не удалось проверить версию карты.")
            val remote = data.rows("maps").singleOrNull { it.text("id")==request.id }
                ?: run {
                    index.clearCommand(key,raw)
                    throw Problem(404,"Карта удалена или больше недоступна.")
                }
            val remaining = request.reconcile(remote)
            if (remaining != null && remaining.isEmpty()) {
                index.clearCommand(key,raw)
                return MapSnapshot(data)
            }
            if (request.review || attempted || remaining == null || remote.text("revision").toLong() <= packet.baseVersion) {
                if (!request.review) {
                    val marked = WireJson.encodeToString(request.copy(review=true))
                    index.commit(key,LocalChange(key,raw,marked),true)
                    raw = marked
                }
                return MapSnapshot(data,MapConflict(raw,remote,packet.patches,request.reviewedChanges(book,remote)))
            }
            val next = command(book,remote,remaining)
            index.commit(key,LocalChange(key,raw,next),true)
            raw = next
            attempted = true
        }
    }

    private fun MapRequest.reviewedChanges(book: MapBook, remote: JsonObject): List<SheetPatch>? =
        packet.patches.mapIndexed { index, change ->
            when {
                change.op=="set" && change.value is JsonPrimitive && sheetValue(remote,change.path) is JsonPrimitive -> change
                book==MapBook.World -> reviewedAtlasMove(change,before.getOrNull(index),remote) ?: return null
                else -> return null
            }
        }

    private fun MapRequest.reconcile(remote: JsonObject): List<SheetPatch>? {
        if (before.size != packet.patches.size) return null // Earlier client, unknown original values.
        val edit = SheetEdit(packet.mutationId,packet.patches,before)
        val remaining = reconcileMapEdit(edit,remote) ?: return null
        for (patch in remaining) {
            val anchor = patch.beforeId ?: continue
            val selector = patch.path.last().jsonObject
            val sibling = JsonObject(selector + ("id" to anchor))
            if (sheetValue(remote,patch.path.dropLast(1) + sibling) == null) return null
        }
        return try {
            applySheetPatches(remote,remaining)
            remaining
        } catch (_: IllegalArgumentException) { null } catch (_: IllegalStateException) { null }
    }

    suspend fun create(view: SessionView, name: String, imageId: Long): String = lock.withLock {
        require(name.trim().length in 1..160 && imageId > 0)
        val result = http.json(path(view, MapBook.World), "POST", buildJsonObject {
            put("name", name.trim()); put("imageId", imageId)
        })
        segment(result.text("id"))
    }

    suspend fun createImage(view: SessionView, name: String, imageId: Long, width: Int): String = lock.withLock {
        require(view.master && name.trim().length in 1..160 && imageId>0 && width in 2..160)
        val route = "/sessions/" + segment(view.session.uuid) + "/map-images"
        val result = http.json(route,"POST",buildJsonObject {
            put("name",name.trim());put("imageId",imageId);put("width",width)
        })
        segment(result.text("id"))
    }

    suspend fun activate(view: SessionView, id: String) = lock.withLock {
        http.call(path(view, MapBook.World) + "/" + segment(id) + "/activate", "POST")
    }

    suspend fun remove(view: SessionView, id: String) = lock.withLock {
        require(local.read(key(view, MapBook.World)) == null) { "Дождитесь сохранения карты." }
        http.call(path(view, MapBook.World) + "/" + segment(id), "DELETE")
    }
}
