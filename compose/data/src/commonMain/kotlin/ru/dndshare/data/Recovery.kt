package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class PriorItem internal constructor(
    internal val original: String,
    val key: String, val type: PriorType, val id: String, val version: Long, val operations: Int,
    val fields: List<String>, val available: Boolean, val reason: String?,
)

@Serializable
private data class RecoveryCheckpoint(val source: String, val queue: PriorQueue)

private data class CurrentSnapshot(val data: JsonObject,val version: Long)

/** A recovery is opt-in. The old database stays usable, including after a partial import. */
class Recovery internal constructor(
    private val source: PriorStorage?, private val userId: Long?, private val http: Transport, private val local: LocalStore,
) {
    private val lock = Mutex()
    val supported get() = source != null && userId != null
    private fun progress(key: String) = "recovery:attempt:$key"
    private fun done(key: String) = "recovery:completed:$key"
    private suspend fun records(): List<PriorRecord> {
        val account = requireNotNull(userId)
        return requireNotNull(source).read(account).filter { priorTarget(it.key,account) != null }
    }

    private fun parse(record: PriorRecord, target: PriorTarget): PriorQueue {
        require(record.value.length in 2..12*1024*1024)
        val raw = WireJson.parseToJsonElement(record.value)
        val data = if (raw is JsonPrimitive && raw.isString) WireJson.parseToJsonElement(raw.content) else raw
        return WireJson.decodeFromJsonElement<PriorQueue>(data).also { it.check(target) }
    }

    suspend fun list(): List<PriorItem> = lock.withLock {
        val rows = records()
        rows.mapNotNull { row ->
            val target = priorTarget(row.key,requireNotNull(userId)) ?: return@mapNotNull null
            val queue = try { parse(row,target) } catch (_: Exception) {
                return@mapNotNull PriorItem(row.value,row.key,target.type,target.id,0L,0,emptyList(),false,
                    "Не удалось прочитать очередь. Исходная запись сохранена.")
            }
            val edits = (queue.flight?.groups.orEmpty() + queue.queue).flatMap { it.patches }
            val fields = edits.map { p ->
                p.path.filterIsInstance<JsonPrimitive>().take(3).joinToString(" / ") { it.content }
            }.distinct().take(6)
            val finished = local.read(done(row.key)) == queue.version.toString()
            PriorItem(row.value,row.key,target.type,target.id,queue.version,edits.size,fields,!finished,
                if (finished) "Синхронизировано" else null)
        }
    }

    private suspend fun current(target: PriorTarget): CurrentSnapshot {
        val id = target.id
        val path = target.endpoint
        when (target.type) {
            PriorType.Character, PriorType.Command -> {
                if (local.record<SavedSheet>("sheet:$id")?.pending == true || local.read("red-roll:$id") != null ||
                    local.read("d20-roll:$id") != null || local.read("spell-action:$id") != null)
                    throw Problem(409,"Сначала сохраните правки этого листа в Preview.")
                val doc = http.get<CharacterSheet>("/char/$id")
                if (target.type == PriorType.Character && doc.userId != userId) throw Problem(403,"Лист принадлежит другому пользователю.")
                return CurrentSnapshot(doc.data,doc.version)
            }
            PriorType.Battle -> {
                if (local.read("encounter:$id") != null) throw Problem(409,"Сначала сохраните текущий бой.")
                val state = http.get<EncounterSnapshot>(path)
                return CurrentSnapshot(state.data,state.version)
            }
            else -> {
                val personal = target.type == PriorType.Map
                val raw = if (personal) {
                    if (local.record<SavedMap>("map:$id")?.dirty == true)
                        throw Problem(409,"Сначала сохраните черновик карты в Preview.")
                    val read = http.json(path)
                    if (read["owned"] != JsonPrimitive(true) || read["publishedAt"] !in listOf(null,JsonNull))
                        throw Problem(403,"Карта недоступна для изменения.")
                    read
                } else {
                    val parent = path.substringBeforeLast('/')
                    if (local.read("table-maps:$parent") != null) throw Problem(409,"Сначала сохраните карту сессии.")
                    http.json(parent)["maps"].arrayValue().filterIsInstance<JsonObject>().singleOrNull { it.text("id") == id }
                        ?: throw Problem(404,"Карта не найдена в сессии.")
                }
                require(raw.text("id") == id)
                val keys = when (target.type) {
                    PriorType.World -> setOf("name","routes")
                    PriorType.Table -> setOf("name","document","state")
                    else -> setOf("name","document")
                }
                return CurrentSnapshot(canonicalPriorMap(JsonObject(raw.filterKeys { it in keys })),raw.text("revision").toLong())
            }
        }
    }

    private fun conflict(): Nothing = throw Problem(409,
        "Версии расходятся. Повторная отправка остановлена. Исходные изменения остались в прежнем клиенте.")

    suspend fun synchronize(item: PriorItem) = lock.withLock {
        val target = requireNotNull(priorTarget(item.key,requireNotNull(userId)))
        val record = records().singleOrNull { it.key == item.key } ?: conflict()
        if (record.value != item.original) conflict()
        val initial = parse(record,target)
        if (!item.available || initial.version != item.version || local.read(done(item.key)) == initial.version.toString())
            conflict()
        val key = progress(item.key)
        var raw = local.read(key)
        val checkpoint = raw?.let { WireJson.decodeFromString<RecoveryCheckpoint>(it) }
        if (checkpoint != null && checkpoint.source != record.value) conflict()
        var pending = checkpoint?.queue ?: initial
        var remote = current(target)
        val map = target.type == PriorType.Table || target.type == PriorType.Map
        fun canonical(data: JsonObject) = if (map) canonicalPriorMap(data) else data
        while (pending.queue.isNotEmpty() || pending.flight != null) {
            val packet = pending.packet()
            val expected = canonical(applySheetPatches(pending.base,packet.patches))
            val rest = if (pending.flight == null) pending.queue.drop(packet.metadata.size) else pending.queue
            if (remote.version > pending.version && expected == remote.data && expected != pending.base) {
                // Acknowledgement was lost. The exact document already exists, including all fields of this batch.
                pending = PriorQueue(remote.data,remote.version,rest)
            } else {
                if (remote.version != pending.version || remote.data != canonical(pending.base)) conflict()
                if (pending.flight == null) {
                    val groups = pending.queue.take(packet.metadata.size)
                    pending = pending.copy(queue = rest,flight = PriorFlight(groups,packet))
                }
                val durable = WireJson.encodeToString(RecoveryCheckpoint(record.value,pending))
                local.commit(key,raw,durable)
                raw = durable
                val receipt = http.submit(target.endpoint,packet)
                val acknowledged = canonical(applySheetPatches(remote.data,receipt.patches))
                if (receipt.version < pending.version || (rest.isNotEmpty() && acknowledged != expected)) conflict()
                remote = CurrentSnapshot(acknowledged,receipt.version)
                pending = PriorQueue(acknowledged,receipt.version,rest)
            }
            val saved = WireJson.encodeToString(RecoveryCheckpoint(record.value,pending))
            local.commit(key,raw,saved)
            raw = saved
        }
        local.commit(done(item.key),local.read(done(item.key)),initial.version.toString())
        local.commit(key,raw,null)
        Unit
    }
}
