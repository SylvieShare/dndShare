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

enum class PresentationCommand { Blackout, Resume, RemoveMaterial }

class Sessions internal constructor(private val http: Transport, private val stream: EventStream?, private val drafts:FormDrafts?=null,
    private val screens:PublicScreens=PublicScreens(http,stream)) {
    fun screenEvents(id: String,channel: ScreenChannel) = when(channel) {
        ScreenChannel.Players, ScreenChannel.PublicMap -> screens.updates(id,channel)
        else -> refreshEvents(stream,id,channel)
    }
    fun live(id: String) = sessionStream(stream, id) { get(id) }
    fun story(view: SessionView):Story {
        val id=view.session.uuid
        val checked=Transport { path,method,body ->
            val response=http.exchange(path,method,body)
            if (method!="GET" && response.status in setOf(403,404)) {
                // A missing entity or denied attachment alone says nothing about the owner's role.
                // Recheck the session before invalidating other private forms.
                try { get(id) }
                catch (cancel:kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_:Exception) { /* Keep the original refusal, including during network loss. */ }
            }
            response
        }
        return Story(checked,view,drafts)
    }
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

    suspend fun get(id: String):SessionView {
        val view = try { http.get<SessionView>(path(id)) } catch (error:Problem) {
            if (error.status==403 || error.status==404) drafts?.forgetWorld(id)
            throw error
        }
        if (!view.master) drafts?.forgetWorld(id)
        return view
    }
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
    internal suspend fun byCode(code: String) = http.get<Invitation>("/sessions/by-code/" + segment(code))
    internal suspend fun join(uuid: String, character: Long, expectedSource: String?) {
        http.call(path(uuid) + "/join", "POST", buildJsonObject {
            put("charId", character); put("replaceExisting", expectedSource!=null)
            expectedSource?.let { put("expectedSessionUuid",segment(it)) }
        })
    }
    suspend fun createTimer(id: String, description: String, seconds: Int, broadcast: Boolean) {
        require(description.isNotBlank() && description.trim().length<=160 && seconds in 5..86400)
        http.call(path(id) + "/timers", "POST", buildJsonObject {
            put("description", description.trim())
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
    suspend fun display(code: String) = screens.encounter(code)
    suspend fun publicDisplay(code: String) = screens.presentation(code)
    suspend fun presentation(view: SessionView): JsonObject {
        require(view.master)
        return http.json(path(view.session.uuid) + "/presentation")
    }
    suspend fun present(view: SessionView, state: JsonObject, selected:JsonObject?=null): JsonObject {
        require(view.master)
        require(state.text("mode") in setOf("idle", "combat", "material"))
        val keys = setOf("mode","visible","materialId","broadcastMusic","showHealth","healthDisplay",
            "showGraveyard","displayScale","effect","transition")
        val revision=state.text("revision").toLongOrNull()?.takeIf { it>=0 }
            ?: throw Problem(409,"Обновите настройки экрана перед показом.")
        val payload=buildJsonObject {
            for (key in keys) state[key]?.let { put(key,it) }
            put("expectedRevision",revision)
            if (state.text("mode")=="material" && state["visible"]!=JsonPrimitive(false)) {
                if (selected==null || selected["id"]!=state["materialId"] || selected.text("editVersion").isBlank())
                    throw Problem(409,"Обновите список материалов и проверьте выбранную карточку.")
                put("expectedMaterialVersion",selected.text("editVersion"))
            }
        }
        return try {
            http.json(path(view.session.uuid) + "/presentation", "PUT", payload)
        } catch (e:Problem) {
            if (e.status==409) throw Problem(409,"Экран или материал изменился. Обновите данные и проверьте содержимое.")
            if (e.status==403) drafts?.forgetWorld(view.session.uuid)
            throw e
        }
    }
    /** Change the screen that the master reviewed, using the same conditional write as the form. */
    suspend fun presentationCommand(view:SessionView,state:JsonObject,command:PresentationCommand):JsonObject {
        val changes = when (command) {
            PresentationCommand.Blackout -> mapOf("visible" to JsonPrimitive(false))
            PresentationCommand.Resume -> mapOf("visible" to JsonPrimitive(true))
            PresentationCommand.RemoveMaterial -> {
                require(state.text("mode") == "material")
                mapOf("mode" to JsonPrimitive("idle"),"visible" to JsonPrimitive(true),"materialId" to JsonNull,
                    "effect" to JsonPrimitive("none"),"transition" to JsonPrimitive("fade"))
            }
        }
        val selection = if (command == PresentationCommand.Resume) state["material"] as? JsonObject else null
        return present(view,JsonObject(state+changes),selection)
    }

    /** Recheck the disclosed content and preserve every other display setting. */
    suspend fun showMaterial(view:SessionView,selected:JsonObject,screen:JsonObject?=null):JsonObject {
        require(view.master)
        val id=selected.text("id").toLongOrNull()?.takeIf { it>0 } ?: throw Problem(400,"Не выбран материал.")
        val state=screen ?: presentation(view)
        val available=story(view).materials()["materials"] as? JsonArray
        val current=available?.filterIsInstance<JsonObject>()?.singleOrNull { it.text("id")==id.toString() }
            ?: throw Problem(404,"Материал больше недоступен.")
        if (listOf("name","kind","assetId","assetUrl","content","caption","noteStyle").any { selected[it]!=current[it] })
            throw Problem(409,"Содержимое изменилось. Обновите карточку и проверьте её перед показом.")
        return present(view,JsonObject(state+mapOf("visible" to JsonPrimitive(true),"mode" to JsonPrimitive("material"),
            "materialId" to JsonPrimitive(id))),current)
    }
    suspend fun addMap(view:SessionView,map:MapSummary):String {
        require(view.master && map.usable)
        val saved=http.json(path(view.session.uuid)+"/maps","POST",buildJsonObject { put("mapId",segment(map.id)) })
        val id=saved.text("id")
        val source=(saved["source"] as? JsonObject)?.text("id")
        if (id.isBlank() || id==map.id || source!=map.id)
            throw Problem(502,"Обновите список карт и проверьте добавленную копию.")
        return segment(id)
    }
    suspend fun removeMap(view: SessionView, mapId: String) {
        require(view.master)
        http.call(path(view.session.uuid) + "/maps/" + segment(mapId), "DELETE")
    }
    suspend fun showMap(view: SessionView, display: JsonObject, mapId: String, visible: Boolean,
                        pose: ru.dndshare.client.maps.SceneView? = null, sceneId: String? = null,
                        table:ru.dndshare.client.maps.TableCamera?=null) {
        require(view.master)
        val same = display.text("mapId") == mapId
        val camera = table?.json() ?: pose?.display(sceneId) ?: if (same && display["camera"] is JsonObject) display.getValue("camera")
            else ru.dndshare.client.maps.TableCamera().json()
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
    // A membership DELETE conflicts when either side still has a reserved item.
    private suspend fun removeParticipant(view: SessionView, suffix: String) {
        http.call(path(view.session.uuid) + suffix, "DELETE") { response ->
            if (response.status == 409) Problem(409,
                "Сначала завершите передачу предметов. В событиях листа можно принять, отклонить или отозвать предложение.")
            else null
        }
    }

    suspend fun kick(view: SessionView, charId: Long) {
        require(view.master && charId > 0)
        removeParticipant(view, "/participants/$charId")
    }
    suspend fun leave(view: SessionView) {
        require(!view.master)
        removeParticipant(view, "/leave")
    }
    suspend fun inventory(id: String) = http.json(path(id) + "/inventory")
    suspend fun timers(id: String) = http.json(path(id) + "/timers")
}

@Serializable
data class MapSummary(
    val id: String, val name: String, val tileCount: Int, val objectCount: Int,
    val width: Double, val height: Double, val owned: Boolean, val subscribed: Boolean,
    val author: String = "", val tags: List<String> = emptyList(), val previewUrl: String? = null,
    val revision: Long = 0, val publishedAt: String? = null, val rating: Double = 0.0,
    val ratingCount: Int = 0, val myRating: Int = 0, val previewStale:Boolean=false,val previewSignature:String="",
)

val MapSummary.usable get()=owned || (publishedAt!=null && subscribed)

enum class MapGroup(val key: String) { Mine("own"), Following("subscriptions"), Catalogue("catalogue") }
