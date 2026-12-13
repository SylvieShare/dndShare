package ru.dndshare.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

@Serializable
data class Campaign(
    val uuid: String, val name: String, val status: String, val description: String? = null,
    val systemName: String? = null, val rulesVersion: String? = null,
    val inviteCode: String = "", val displayCode: String = "",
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
    suspend fun join(uuid: String, character: Long) {
        http.call(path(uuid) + "/join", "POST", buildJsonObject {
            put("charId", character); put("replaceExisting", false)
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
    suspend fun chapters(id: String) = http.json(path(id) + "/chapters")
    suspend fun selectChapter(id: String, chapter: Long) {
        http.call(path(id) + "/current-chapter", "PATCH", buildJsonObject { put("chapterId", chapter) })
    }
    suspend fun events(id: String) = http.json(path(id) + "/events")
    suspend fun encounter(id: String) = http.json(path(id) + "/encounter")
    suspend fun display(code: String) = http.json("/public/sessions/" + segment(code) + "/encounter")
    suspend fun world(id: String) = http.json(path(id) + "/world")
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
    suspend fun storage() = http.json("/account/storage")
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
