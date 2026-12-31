package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

fun interface EventStream { fun open(path: String): Flow<String> }

/** Hosts that can stop receiving events without destroying the current screen. */
interface ForegroundEventStream : EventStream {
    val foreground:StateFlow<Boolean>
}

data class LiveSession(
    val participants: List<JsonObject>? = null,
    val events: List<JsonObject> = emptyList(),
    val screens: Int? = null,
    val reload: Long = 0,
    val inventory: Long = 0,
    val connected: Boolean = false,
    val reconnecting: Boolean = false,
    val revoked: Boolean = false,
)

internal class Projection {
    var value = LiveSession()
        private set
    private var sequence = 0L
    private var recent = emptyList<JsonObject>()
    private var earlierChoices = emptyList<JsonObject>()
    var cursor = 0L
        private set

    /** Sequence numbers belong to a single SSE connection, while the journal cursor survives it. */
    fun disconnect(): LiveSession {
        sequence = 0L
        value = value.copy(connected = false, reconnecting = true)
        return value
    }

    fun accept(raw: String): LiveSession {
        val frame = WireJson.parseToJsonElement(raw).jsonObject
        var members = value.participants
        var nextSequence = sequence
        val roster = frame["roster"] as? JsonObject
        if (roster != null) {
            nextSequence = roster.text("sequence").toLong()
            val snapshot = roster["data"] as? JsonArray
            if (snapshot != null) {
                check(nextSequence > 0)
                members = snapshot.map { it.jsonObject }
            }
            else {
                check(members != null && sequence > 0 && roster.text("fromSequence").toLong() == sequence && nextSequence == sequence + 1)
                val patches = WireJson.decodeFromJsonElement<List<SheetPatch>>(roster.getValue("patches"))
                    .map { it.copy(path = sheetPath("participants") + it.path) }
                val root = buildJsonObject { put("participants", JsonArray(members)) }
                members = applySheetPatches(root, patches).getValue("participants").jsonArray.map { it.jsonObject }
            }
        }
        var events = value.events
        val history = frame["chronicle"] as? JsonObject
        if (history != null) {
            // The server sends only a recent baseline after reconnecting.
            // Older visible rows and late events below the cursor must survive.
            val rows = recent.associateByTo(mutableMapOf()) { it.text("id").toLong() }
            for (rawRow in history["updates"].arrayValue()) {
                val row = rawRow.jsonObject
                val id = row.text("id").toLong()
                if (id in rows) rows[id] = row
            }
            var last = cursor
            for (field in listOf("events","baseline")) for (rawRow in history[field].arrayValue()) {
                val row = rawRow.jsonObject
                val id = row.text("id").toLong()
                rows[id] = row
                last = maxOf(last,id)
            }
            val window=rows.entries.sortedBy { it.key }.takeLast(200)
            val choices=when {
                "pendingChoices" in history -> history["pendingChoices"].arrayValue().take(32).map { it.jsonObject }
                value.reconnecting || "baseline" in history -> emptyList()
                else -> earlierChoices
            }
            val oldest=window.firstOrNull()?.key ?: Long.MAX_VALUE
            val extra=choices.filter {
                val id=it["id"].referenceId()
                id!=null && id>0 && id<oldest && it.text("type")=="dice_roll" &&
                    SpellSequence.read(it)?.can(SequenceStep.Choose)==true
            }.distinctBy { it.text("id") }.sortedBy { it.text("id").toLong() }
            recent=window.map { it.value }
            earlierChoices=extra
            events=extra+recent
            cursor = last
        }
        sequence = nextSequence
        value = LiveSession(
            participants = members, events = events, screens = frame.text("connectedScreens").toIntOrNull() ?: value.screens,
            reload = value.reload + if (value.reconnecting || frame["session"] == JsonPrimitive(true)) 1 else 0,
            inventory = value.inventory + if (value.reconnecting || frame["inventory"] == JsonPrimitive(true)) 1 else 0,
            connected = true,
        )
        return value
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun sessionStream(stream: EventStream?, id: String, checkAccess: (suspend () -> Unit)? = null): Flow<LiveSession> = flow {
    if (stream == null) return@flow
    val projection = Projection()
    emitAll(stream.whenVisible {
        sessionConnection(stream,id,projection,checkAccess)
    }.transformWhile { update ->
        emit(update)
        !update.revoked
    })
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun <T> EventStream.whenVisible(connect:()->Flow<T>):Flow<T> =
    if (this is ForegroundEventStream) foreground.flatMapLatest { active ->
        if (active) connect() else emptyFlow()
    } else connect()

private fun sessionConnection(stream:EventStream,id:String,projection:Projection,
    checkAccess:(suspend ()->Unit)?):Flow<LiveSession> = flow {
    if (projection.value.connected) emit(projection.disconnect())
    var pause = 2000L
    while (currentCoroutineContext().isActive) {
        val query = if (projection.cursor == 0L) "" else "?after=" + projection.cursor
        val path = "/api/sessions/" + segment(id) + "/live" + query
        flow { emitAll(stream.open(path)) }
            .map { projection.accept(it) }
            .catch { failure -> if (failure is CancellationException) throw failure }
            .collect { pause = 2000; emit(it) }
        // EventSource does not expose the HTTP status when an existing subscription closes.
        // Confirm loss of access separately before discarding a disconnected player's view.
        if (checkAccess != null) {
            try { checkAccess() }
            catch (e: CancellationException) { throw e }
            catch (e: Problem) {
                if (e.status in setOf(401,403,404)) {
                    emit(LiveSession(revoked = true))
                    return@flow
                }
            }
            catch (_: kotlinx.serialization.SerializationException) {
                // Invalid or incomplete responses cannot prove revocation.
            }
        }
        emit(projection.disconnect())
        delay(pause)
        pause = (pause * 2).coerceAtMost(30000)
    }
}

enum class ScreenChannel(private val suffix: String,private val public: Boolean) {
    Map("map-events",false), World("global-map-events",false),
    Players("presentation/events",true), PublicMap("map-events",true);

    // A cached account may be offline while the separate public display API is reachable.
    fun canRefresh(accountOffline: Boolean) = public || !accountOffline

    internal fun path(id: String) = (if (public) "/api/public/sessions/" else "/api/sessions/") + segment(id) + "/" + suffix
}

/** The payload is a notification only. Fetch the authorized projection on every refresh. */
internal fun refreshEvents(stream: EventStream?, id: String, channel: ScreenChannel): Flow<Unit> = flow {
    if (stream == null) return@flow
    val path = channel.path(id)
    emitAll(stream.whenVisible { refreshConnection(stream,path) })
}.conflate()

private fun refreshConnection(stream:EventStream,path:String):Flow<Unit> = flow {
    var pause = 3000L
    while (currentCoroutineContext().isActive) {
        flow { emitAll(stream.open(path)) }
            .filter { it.trim()=="refresh" }
            .catch { if (it is CancellationException) throw it }
            .collect { pause=3000L;emit(Unit) }
        delay(pause)
        pause = (pause*2).coerceAtMost(30000L)
    }
}
