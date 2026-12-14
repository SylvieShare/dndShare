package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

fun interface EventStream { fun open(path: String): Flow<String> }

data class LiveSession(
    val participants: List<JsonObject>? = null,
    val events: List<JsonObject> = emptyList(),
    val screens: Int? = null,
    val reload: Long = 0,
    val inventory: Long = 0,
    val connected: Boolean = false,
)

internal class Projection {
    var value = LiveSession()
        private set
    private var sequence = 0L
    var cursor = 0L
        private set

    fun accept(raw: String): LiveSession {
        val frame = WireJson.parseToJsonElement(raw).jsonObject
        var members = value.participants
        var nextSequence = sequence
        val roster = frame["roster"] as? JsonObject
        if (roster != null) {
            nextSequence = roster.text("sequence").toLong()
            val snapshot = roster["data"] as? JsonArray
            if (snapshot != null) members = snapshot.map { it.jsonObject }
            else {
                check(members != null && roster.text("fromSequence").toLong() == sequence && nextSequence == sequence + 1)
                val patches = WireJson.decodeFromJsonElement<List<SheetPatch>>(roster.getValue("patches"))
                    .map { it.copy(path = sheetPath("participants") + it.path) }
                val root = buildJsonObject { put("participants", JsonArray(members)) }
                members = applySheetPatches(root, patches).getValue("participants").jsonArray.map { it.jsonObject }
            }
        }
        var events = value.events
        val history = frame["chronicle"] as? JsonObject
        if (history != null) {
            val rows = (history["baseline"] as? JsonArray)?.map { it.jsonObject } ?: events
            events = (rows + history["events"].arrayValue().map { it.jsonObject } +
                history["updates"].arrayValue().map { it.jsonObject })
                .associateBy { it.text("id").toLong() }.values.sortedBy { it.text("id").toLong() }.takeLast(300)
            cursor = maxOf(cursor, events.lastOrNull()?.text("id")?.toLongOrNull() ?: 0L)
        }
        sequence = nextSequence
        value = LiveSession(
            participants = members, events = events, screens = frame.text("connectedScreens").toIntOrNull() ?: value.screens,
            reload = value.reload + if (frame["session"] == JsonPrimitive(true)) 1 else 0,
            inventory = value.inventory + if (frame["inventory"] == JsonPrimitive(true)) 1 else 0,
            connected = true,
        )
        return value
    }
}

internal fun sessionStream(stream: EventStream?, id: String): Flow<LiveSession> = flow {
    if (stream == null) return@flow
    val projection = Projection()
    var pause = 2000L
    while (currentCoroutineContext().isActive) {
        try {
            val query = if (projection.cursor == 0L) "" else "?after=" + projection.cursor
            stream.open("/api/sessions/" + segment(id) + "/live" + query)
                .map { projection.accept(it) }
                .catch { failure -> if (failure is CancellationException) throw failure }
                .collect { pause = 2000; emit(it) }
        } catch (cancelled: CancellationException) { throw cancelled }
        emit(projection.value.copy(connected = false))
        delay(pause)
        pause = (pause * 2).coerceAtMost(30000)
    }
}

enum class ScreenChannel(private val suffix: String,private val public: Boolean) {
    Map("map-events",false), World("global-map-events",false),
    Players("presentation/events",true), PublicMap("map-events",true);

    internal fun path(id: String) = (if (public) "/api/public/sessions/" else "/api/sessions/") + segment(id) + "/" + suffix
}

/** The payload is a notification only. Fetch the authorized projection on every refresh. */
internal fun refreshEvents(stream: EventStream?, id: String, channel: ScreenChannel): Flow<Unit> = flow {
    if (stream == null) return@flow
    val path = channel.path(id)
    var pause = 3000L
    while (currentCoroutineContext().isActive) {
        flow { emitAll(stream.open(path)) }
            .filter { it.trim()=="refresh" }
            .catch { if (it is CancellationException) throw it }
            .collect { pause=3000L;emit(Unit) }
        delay(pause)
        pause = (pause*2).coerceAtMost(30000L)
    }
}.conflate()
