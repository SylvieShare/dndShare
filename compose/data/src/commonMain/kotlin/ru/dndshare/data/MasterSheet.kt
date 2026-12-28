package ru.dndshare.data

import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.model.*

/** A single screen owns this grant. No account store, background retries or owner commands. */
class MasterSheet internal constructor(
    private val id: String, val room: String, private val network: Transport, account: Account,
    private val personal: Characters,
) {
    private val actor = account.state.value.user?.id
    private val accountState = account.state
    private val memory = SheetMemory()
    private val expired = MutableStateFlow(false)
    val revoked = expired.asStateFlow()
    private data class Subject(val owner: Long, val template: String)
    private val subject = MutableStateFlow<Subject?>(null)
    private val awaitingRoll = MutableStateFlow(false)
    val rollPending = awaitingRoll.asStateFlow()
    private val path = "/api/char/$id"
    private val scoped = Transport { url, method, body ->
        val allowed = when (method) {
            "GET" -> url == path || url == "$path/history" ||
                (url.startsWith("$path/history?before=") && url.substringAfter('?').removePrefix("before=").toLongOrNull() != null)
            "PATCH" -> url == "$path/data"
            "POST" -> url == "$path/red-roll" && subject.value?.template == "CYBERPUNK_RED" &&
                body?.let { WireJson.parseToJsonElement(it).jsonObject.text("sessionUuid") } == room
            else -> false
        }
        if (!allowed) Response(403) else try {
            verify()
            val reply = network.exchange(url, method, body)
            if (reply.status in setOf(401, 403, 404)) revoke()
            if (method == "GET" && url == path && reply.status == 200 &&
                !permits(id, WireJson.decodeFromString<CharacterSheet>(reply.body))) revoke()
            if (expired.value) Response(403) else reply
        } catch (e: Problem) { Response(e.status) }
    }
    val characters = Characters(scoped, memory, account, grant = this)

    private val red = RemoteRolls(scoped, memory, characters, red = true)

    suspend fun pendingRedRoll(): JsonObject? = if (expired.value) null else red.pending(id)

    suspend fun performRedRoll(input: JsonObject?): Pair<JsonObject,SavedSheet> {
        if (expired.value || subject.value?.template != "CYBERPUNK_RED") throw Problem(403, "Бросок RED недоступен.")
        if (input != null && input.text("sessionUuid").let { it.isNotBlank() && it != room })
            throw Problem(403, "Бросок относится к другой сессии.")
        awaitingRoll.value = true
        try {
            return red.perform(id, input?.let { JsonObject(it + ("sessionUuid" to JsonPrimitive(room))) })
        } finally {
            awaitingRoll.value = !expired.value && red.pending(id) != null
        }
    }

    fun repository(sheet: CharacterSheet) = if (permits(id, sheet)) characters else personal

    internal fun permits(key: String, sheet: CharacterSheet) = !expired.value && actor != null &&
        actor == accountState.value.user?.id && key == id && subject.value == Subject(sheet.userId, sheet.templateName)

    suspend fun open(): SavedSheet {
        if (subject.value == null) {
            val original = personal.open(id)
            val sheet = original.sheet
            if (sheet.userId == actor) return original
            verify(sheet.templateName)
            if (sheet.templateName !in setOf("DND5", "VTM20", "CYBERPUNK_RED")) return original
            subject.compareAndSet(null, Subject(sheet.userId, sheet.templateName))
            if (!permits(id, sheet)) revoke()
            val initial = SavedSheet(sheet)
            memory.replace("sheet:$id", null, WireJson.encodeToString(initial))
            return characters.cached(id) ?: revoke()
        }
        characters.cached(id)?.takeIf { it.pending }?.let { verify(); return it }
        return characters.open(id)
    }

    internal fun validate(metadata: List<JsonObject>) {
        for (entry in metadata) {
            val events = entry["events"] as? JsonArray ?: throw Problem(403, "Недопустимая запись сессии.")
            if (events.any { (it as? JsonObject)?.text("sessionUuid") != room })
                throw Problem(403, "Событие относится к другой сессии.")
        }
    }

    private fun matchesParticipant(row: JsonObject?, expected: String? = subject.value?.template): Boolean {
        if (row?.get("canOpenSheet") != JsonPrimitive(true)) return false
        val template = row.text("templateName")
        return expected == null || template.isBlank() || template == expected
    }

    /** The stream is room-scoped. A missing participant cannot keep an earlier permission alive. */
    suspend fun observe(live: LiveSession): Long? {
        if (live.revoked || expired.value || actor == null || actor != accountState.value.user?.id) revoke()
        val roster = live.participants ?: return null
        val row = roster.singleOrNull { it.text("charUuid") == id }
        if (!matchesParticipant(row)) revoke()
        return row?.text("version")?.toLongOrNull()
    }

    suspend fun verify() = verify(subject.value?.template)

    private suspend fun verify(expected: String?) {
        if (expired.value || actor == null || actor != accountState.value.user?.id) revoke()
        val view = try { network.get<SessionView>("/sessions/$room") }
        catch (e: Problem) { if (e.status in setOf(401,403,404)) revoke(); throw e }
        val participant = view.participants.singleOrNull { it.text("charUuid") == id }
        if (!view.master || view.session.uuid != room || !matchesParticipant(participant, expected) ||
            expired.value || actor != accountState.value.user?.id) revoke()
    }

    private suspend fun revoke(): Nothing {
        expired.value = true
        awaitingRoll.value = false
        memory.clear("")
        throw Problem(403, "Доступ мастера к листу закрыт.")
    }
}

private class SheetMemory : LocalStore {
    private val gate = Mutex()
    private val rows = mutableMapOf<String, String>()
    override suspend fun read(key: String) = gate.withLock { rows[key] }
    private fun apply(change: LocalChange) {
        if (change.value == null) rows.remove(change.key) else rows[change.key] = change.value
    }
    override suspend fun replace(key: String, expected: String?, value: String?) = gate.withLock {
        if (rows[key] != expected) return@withLock false
        apply(LocalChange(key, expected, value))
        true
    }
    override suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String, String?>) = gate.withLock {
        require(first.key != second.key)
        if (checks.any { rows[it.key] != it.value } || rows[first.key] != first.expected ||
            rows[second.key] != second.expected) return@withLock false
        apply(first)
        apply(second)
        true
    }
    override suspend fun clear(prefix: String, retention: DraftRetention?) = gate.withLock {
        require(retention == null)
        rows.keys.removeAll { it.startsWith(prefix) }
        Unit
    }
}
