package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

enum class MapBook(val endpoint: String, val roots: Set<String>) {
    World("global-maps", setOf("routes","name")),
    Table("maps", setOf("state","document","name")),
}

@Serializable
internal data class MapRequest(val id: String, val packet: SheetPacket)

/** Serialize edits within a session. A lost response is replayed with the original mutation id. */
class CampaignMaps internal constructor(private val http: Transport, private val local: LocalStore) {
    private val lock = Mutex()
    private val index = DocumentQueue(local,"table-requests")
    private fun path(view: SessionView, book: MapBook): String {
        require(view.master)
        return "/sessions/" + segment(view.session.uuid) + "/" + book.endpoint
    }
    private fun key(view: SessionView, book: MapBook) = "table-maps:" + path(view, book)

    suspend fun load(view: SessionView, book: MapBook): JsonObject = lock.withLock {
        val key = key(view, book)
        local.record<MapRequest>(key)?.let { deliver(view, book, it) }
        http.json(path(view, book))
    }

    suspend fun apply(view: SessionView, book: MapBook, map: JsonObject, change: SheetPatch): JsonObject =
        apply(view,book,map,listOf(change))

    suspend fun apply(view: SessionView, book: MapBook, map: JsonObject, changes: List<SheetPatch>): JsonObject = lock.withLock {
        val key = key(view, book)
        require(changes.isNotEmpty() && changes.all { it.path.first().jsonPrimitive.content in book.roots })
        val version = map.text("revision").toLong()
        val packet = SheetPacket(version, Uuid.random().toString(), changes)
        val pending = MapRequest(segment(map.text("id")), packet)
        index.putCommand(key,WireJson.encodeToString(pending))
        deliver(view, book, pending)
        http.json(path(view, book))
    }

    private suspend fun deliver(view: SessionView, book: MapBook, request: MapRequest) {
        val key = key(view, book)
        val queued = WireJson.encodeToString(request)
        try {
            http.submit(path(view, book) + "/" + segment(request.id), request.packet)
        } catch (problem: Problem) {
            if (problem.status in setOf(400,403,404,409,413,422)) index.clearCommand(key,queued)
            throw problem
        }
        index.clearCommand(key,queued)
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
