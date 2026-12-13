package ru.dndshare.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

@Serializable
data class Campaign(
    val uuid: String, val name: String, val status: String, val description: String? = null,
    val systemName: String? = null, val rulesVersion: String? = null,
    val inviteCode: String = "", val displayCode: String = "",
    val settings: JsonObject = JsonObject(emptyMap()), val systemId: Long? = null, val sourceVersionId: Long? = null,
)

@Serializable
data class SessionView(
    val session: Campaign, val myRole: String, val myCharUuid: String? = null,
    val currentChapter: JsonObject? = null, val participants: List<JsonObject> = emptyList(),
) {
    val master get() = myRole == "gm"
}

class Sessions internal constructor(private val http: Transport, private val stream: EventStream?) {
    fun live(id: String) = sessionStream(stream, id)
    fun story(view: SessionView) = Story(http, view)
    suspend fun setting(view: SessionView, key: String, enabled: Boolean) {
        require(view.master)
        http.call(path(view.session.uuid) + "/settings", "PATCH", buildJsonObject { put("key", key); put("value", enabled) })
    }

    suspend fun adjustTimer(id: String, timer: String, seconds: Int) {
        require(seconds in -3600..3600 && seconds != 0)
        val route = path(id) + "/timers/" + segment(timer) + if (seconds < 0) "/subtract" else ""
        http.call(route, "PATCH", buildJsonObject {
            if (seconds > 0) put("action", "add")
            put("amountMs", kotlin.math.abs(seconds) * 1000L)
        })
    }

    suspend fun deleteTimer(id: String, timer: String) {
        http.call(path(id) + "/timers/" + segment(timer), "DELETE")
    }

    private fun path(id: String) = "/sessions/" + segment(id)
    suspend fun list(): List<SessionView> =
        WireJson.decodeFromJsonElement(http.json("/sessions").getValue("sessions"))

    suspend fun get(id: String) = http.get<SessionView>(path(id))
    suspend fun create(name: String, description: String, context: GameContext) =
        segment(http.json("/sessions", "POST", buildJsonObject {
            put("name", name.trim())
            put("systemId", context.sourceId)
            put("sourceVersionId", context.sourceVersionId)
            put("description", description)
        }).text("uuid"))
    suspend fun status(id: String, status: String) {
        require(status in listOf("active", "stopped", "completed"))
        http.call(path(id) + "/status", "PATCH", buildJsonObject { put("status", status) })
    }
    suspend fun byCode(code: String) = http.json("/sessions/by-code/" + segment(code))
    suspend fun join(uuid: String, character: Long, replace: Boolean = false) {
        http.call(path(uuid) + "/join", "POST", buildJsonObject {
            put("charId", character); put("replaceExisting", replace)
        })
    }
    suspend fun createTimer(id: String, description: String, seconds: Int, broadcast: Boolean) {
        http.call(path(id) + "/timers", "POST", buildJsonObject {
            put("description", description)
            put("durationMs", seconds * 1000L)
            put("broadcast", broadcast)
        })
    }
    suspend fun pauseTimer(id: String, timer: String, pause: Boolean) {
        http.call(path(id) + "/timers/" + segment(timer), "PATCH",
            buildJsonObject { put("action", if (pause) "pause" else "resume") })
    }
    suspend fun selectChapter(id: String, chapter: Long) {
        http.call(path(id) + "/current-chapter", "PATCH", buildJsonObject { put("chapterId", chapter) })
    }
    suspend fun events(id: String) = http.json(path(id) + "/events")
    suspend fun display(code: String) = http.json("/public/sessions/" + segment(code) + "/encounter")
    suspend fun publicDisplay(code: String) = http.json("/public/sessions/" + segment(code) + "/presentation")
    suspend fun presentation(view: SessionView): JsonObject {
        require(view.master)
        return http.json(path(view.session.uuid) + "/presentation")
    }
    suspend fun present(view: SessionView, state: JsonObject): JsonObject {
        require(view.master)
        require(state.text("mode") in setOf("idle", "combat", "material"))
        val keys = setOf("mode","visible","materialId","broadcastMusic","showHealth","healthDisplay",
            "showGraveyard","displayScale","effect","transition")
        val payload = JsonObject(state.filterKeys { it in keys })
        return http.json(path(view.session.uuid) + "/presentation", "PUT", payload)
    }
    suspend fun maps(view: SessionView): JsonObject {
        require(view.master)
        return http.json(path(view.session.uuid) + "/maps")
    }
    suspend fun addMap(view: SessionView, mapId: String) {
        require(view.master)
        http.call(path(view.session.uuid) + "/maps","POST",buildJsonObject { put("mapId", segment(mapId)) })
    }
    suspend fun removeMap(view: SessionView, mapId: String) {
        require(view.master)
        http.call(path(view.session.uuid) + "/maps/" + segment(mapId), "DELETE")
    }
    suspend fun showMap(view: SessionView, display: JsonObject, mapId: String, visible: Boolean) {
        require(view.master)
        val same = display.text("mapId") == mapId
        val camera = if (same && display["camera"] is JsonObject) display.getValue("camera")
            else buildJsonObject { put("x",0); put("y",0); put("cellPixels",40); put("rotation",0) }
        http.call(path(view.session.uuid) + "/map-display","PUT",buildJsonObject {
            put("mapId",segment(mapId)); put("visible",visible); put("camera",camera)
            put("revision",display.text("revision").toLong())
        })
    }

    suspend fun participantColor(view: SessionView, charId: Long, color: String?) {
        require(view.master && charId > 0 && (color == null || color.matches(Regex("#[0-9a-fA-F]{6}"))))
        http.call(path(view.session.uuid) + "/participants/$charId/color","PATCH", buildJsonObject {
            put("color", color?.let(::JsonPrimitive) ?: JsonNull)
        })
    }
    suspend fun reorder(view: SessionView, ids: List<Long>) {
        require(view.master && ids.distinct().size == ids.size && ids.all { it > 0 })
        http.call(path(view.session.uuid) + "/participants-order","PATCH",
            buildJsonObject { put("ids", JsonArray(ids.map(::JsonPrimitive))) })
    }
    suspend fun kick(view: SessionView, charId: Long) {
        require(view.master && charId > 0)
        http.call(path(view.session.uuid) + "/participants/$charId", "DELETE")
    }
    suspend fun leave(view: SessionView) {
        require(!view.master)
        http.call(path(view.session.uuid) + "/leave", "DELETE")
    }
    suspend fun inventory(id: String) = http.json(path(id) + "/inventory")
    suspend fun materials(id: String) = http.json(path(id) + "/materials")
    suspend fun timers(id: String) = http.json(path(id) + "/timers")
}

@Serializable
data class MapSummary(
    val id: String, val name: String, val tileCount: Int, val objectCount: Int,
    val width: Double, val height: Double, val owned: Boolean, val subscribed: Boolean,
    val author: String = "", val tags: List<String> = emptyList(), val previewUrl: String? = null,
)

enum class MapGroup(val key: String) { Mine("own"), Following("subscriptions"), Catalogue("catalogue") }

class Services internal constructor(private val http: Transport) {
    suspend fun tracks() = http.json("/music/tracks")
    suspend fun track(id: String): String {
        val url = http.json("/music/tracks/" + segment(id) + "/url").text("url")
        require(url.startsWith("https://"))
        return url
    }
    suspend fun stats() = http.json("/admin-panel/stats")
    suspend fun users() = http.json("/admin-panel/users")
    suspend fun reports() = http.json("/admin-panel/error-reports")
    suspend fun logs() = http.json("/admin-panel/logs")
}
