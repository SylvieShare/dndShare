package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class PriorItem internal constructor(
    internal val original: String,
    val key: String, val type: PriorType, val id: String, val version: Long, val operations: Int,
    val fields: List<String>, val available: Boolean, val reason: String?, val synchronized: Boolean = false,
    val archived: Boolean = false, val actor: String? = null,
    val warning: String? = null,
) {
    val sourceLabel get() = when {
        key.isEmpty() -> ""
        type == PriorType.RedRoll -> if (archived) "Копия броска" else "Бросок из прежней версии"
        archived && key.startsWith("local:") -> "Копия резервной очереди"
        archived -> "Копия журнала"
        key.startsWith("local:") -> "Резервная очередь"
        else -> "Журнал"
    }
}

@Serializable
private data class RecoveryCheckpoint(val source: String, val queue: PriorQueue)

private data class CurrentSnapshot(val data: JsonObject,val version: Long)

/** A recovery is opt-in. The old database stays usable, including after a partial import. */
class Recovery internal constructor(
    private val source: PriorStorage?, private val userId: Long?, private val http: Transport, private val local: LocalStore,
    private val vault: DraftVault? = local.draftVault,
) {
    private val lock = Mutex()
    val supported get() = source != null && userId != null
    private fun progress(key: String) = "recovery:attempt:$key"
    private fun done(key: String) = "recovery:completed:$key"
    private fun marker(row: PriorRecord) = "sha256:"+row.fingerprint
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
        val access = PriorAccess(http)
        rows.mapNotNull { row ->
            val target = priorTarget(row.key,requireNotNull(userId)) ?: return@mapNotNull null
            if (!access.permits(target)) return@mapNotNull PriorItem("","",target.type,"",0L,0,
                emptyList(),false,priorAccessMessage)
            if (target.type == PriorType.RedRoll) {
                val actor = http.redRollActor(target) ?: return@mapNotNull PriorItem("","",target.type,"",0L,0,
                    emptyList(),false,priorAccessMessage)
                val roll = try { PriorRedRoll(row.value) } catch (_: IllegalArgumentException) { null }
                    catch (_: NoSuchElementException) { null }
                val done = local.read(done(row.key)) == marker(row)
                val reason = when {
                    row.active -> priorEditorMessage
                    done -> "Результат получен"
                    roll == null -> "Не удалось прочитать бросок. Данные не изменены."
                    else -> null
                }
                return@mapNotNull PriorItem(row.value,row.key,target.type,target.id,roll?.version ?: 0L,
                    1,roll?.description.orEmpty(),reason == null,reason,done,row.archived,actor,roll?.warning)
            }
            val queue = try { parse(row,target) } catch (_: Exception) {
                return@mapNotNull PriorItem(row.value,row.key,target.type,target.id,0L,0,emptyList(),false,
                    "Не удалось прочитать очередь. Данные не изменены.",archived=row.archived)
            }
            val edits = (queue.flight?.groups.orEmpty() + queue.queue).flatMap { it.patches }
            val fields = edits.map { p ->
                p.path.filterIsInstance<JsonPrimitive>().take(3).joinToString(" / ") { it.content }
            }.distinct().take(6)
            val completed = local.read(done(row.key))
            val reason = when {
                row.active -> priorEditorMessage
                completed == marker(row) -> "Синхронизировано"
                completed == queue.version.toString() -> "Эту версию переносили раньше. Сверьте документ вручную."
                else -> null
            }
            PriorItem(row.value,row.key,target.type,target.id,queue.version,edits.size,fields,reason==null,reason,
                synchronized = !row.active && completed == marker(row),archived=row.archived)
        }
    }

    /** The new editor may write in another tab while the server snapshot is loading.
     * Reserve each packet only if the corresponding local records are still unchanged. */
    private suspend fun localInputs(target: PriorTarget): Map<String,String?> {
        val id=target.id
        val checks=when (target.type) {
            PriorType.Character, PriorType.Command, PriorType.RedRoll -> {
                val sheet=local.read("sheet:$id")
                if (sheet!=null && WireJson.decodeFromString<SavedSheet>(sheet).pending)
                    throw Problem(409,"Сначала сохраните правки этого листа.")
                sheetConditions(id) + ("sheet:$id" to sheet)
            }
            PriorType.Battle -> mapOf("encounter:$id" to null)
            PriorType.Map -> {
                val raw=local.read("map:$id")
                if (raw!=null && WireJson.decodeFromString<SavedMap>(raw).dirty)
                    throw Problem(409,"Сначала сохраните черновик карты.")
                mapOf("map:$id" to raw)
            }
            PriorType.Table, PriorType.World -> mapOf("table-maps:"+target.endpoint.substringBeforeLast('/') to null)
        }
        if (checks.any { (key,value) -> value==null && local.read(key)!=null })
            throw Problem(409,"Сначала завершите изменения этого документа в приложении.")
        return checks
    }

    private suspend fun current(target: PriorTarget): CurrentSnapshot {
        val id = target.id
        val path = target.endpoint
        when (target.type) {
            PriorType.Character, PriorType.Command -> {
                val doc = http.get<CharacterSheet>("/char/$id")
                if (target.type == PriorType.Character && doc.userId != userId) throw Problem(403,"Лист принадлежит другому пользователю.")
                return CurrentSnapshot(doc.data,doc.version)
            }
            PriorType.Battle -> {
                val state = http.get<EncounterSnapshot>(path)
                return CurrentSnapshot(state.data,state.version)
            }
            else -> {
                val personal = target.type == PriorType.Map
                val raw = if (personal) {
                    val read = http.json(path)
                    if (read["owned"] != JsonPrimitive(true) || read["publishedAt"] !in listOf(null,JsonNull))
                        throw Problem(403,"Карта недоступна для изменения.")
                    read
                } else {
                    val parent = path.substringBeforeLast('/')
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
        "Версии расходятся. Повторная отправка остановлена. Исходные изменения сохранены для сверки.")

    suspend fun synchronize(item: PriorItem): JsonObject? = lock.withLock {
        if (!item.available) throw Problem(409,item.reason ?: "Обновите список правок.")
        val target = priorTarget(item.key,requireNotNull(userId)) ?: conflict()
        val release = requireNotNull(source).reserve(item.key)
        try { transfer(item,target) } finally { release() }
    }

    private suspend fun transfer(item: PriorItem,target: PriorTarget): JsonObject? {
        suspend fun readOriginal(): PriorRecord {
            val row = requireNotNull(source).selected(requireNotNull(userId),item.key)
            if (row == null || row.archived != item.archived || row.key != item.key || row.value != item.original)
                throw Problem(409,"Источник правок изменился. Обновите список и подтвердите перенос заново.")
            if (row.active) throw Problem(409,priorEditorMessage)
            return row
        }
        PriorAccess(http).verify(target)
        val record = readOriginal()
        val stamp = marker(record)
        val completed = local.read(done(item.key))
        if (target.type == PriorType.RedRoll) {
            val roll = PriorRedRoll(record.value)
            if (completed == stamp || roll.version != item.version) conflict()
            val inputs = localInputs(target)
            val receipt = LocalChange(done(item.key),completed,stamp)
            PriorAccess(http).verify(target)
            readOriginal()
            // The command is already durable in Vue. Only its fingerprint belongs in Compose.
            val unchanged = receipt.copy(value = completed)
            if (!local.replacePair(unchanged, LocalChange("red-roll:${target.id}",null,null),
                inputs - "red-roll:${target.id}")) conflict()
            val result = roll.confirm(http,target)
            if (!local.replace(receipt.key,completed,stamp) && local.read(receipt.key) != stamp) conflict()
            return result
        }
        val initial = parse(record,target)
        if (initial.version != item.version || completed == stamp || completed == initial.version.toString()) conflict()
        val key = progress(item.key)
        var raw = local.read(key)
        val label = "account:$userId:$key"
        val checkpoint = raw?.let {
            val value = if (it.startsWith(sealedPriorAttempt))
                requireNotNull(vault).recover(label,it.removePrefix(sealedPriorAttempt)) else it
            WireJson.decodeFromString<RecoveryCheckpoint>(value)
        }
        if (checkpoint != null && checkpoint.source != record.value && checkpoint.source != stamp) conflict()
        val inputs=localInputs(target)
        suspend fun save(queue: PriorQueue, beforeSend: Boolean = false) {
            val plain = WireJson.encodeToString(RecoveryCheckpoint(stamp,queue))
            val next = if (target.personal || vault == null) plain else
                sealedPriorAttempt + vault.protect(label,plain)
            val checks=if (beforeSend) inputs else emptyMap()
            if (!local.replacePair(LocalChange(key,raw,next),LocalChange(done(item.key),completed,completed),checks)) conflict()
            raw = next
        }
        var pending = checkpoint?.queue ?: initial
        var remote = current(target)
        val map = target.type == PriorType.Table || target.type == PriorType.Map
        fun canonical(data: JsonObject) = if (map) canonicalPriorMap(data) else data
        while (pending.queue.isNotEmpty() || pending.flight != null) {
            val packet = pending.packet()
            val expected = canonical(applySheetPatches(pending.base,packet.patches))
            val rest = if (pending.flight == null) pending.queue.drop(packet.metadata.size) else pending.queue
            val sheet=target.type==PriorType.Character || target.type==PriorType.Command
            if (sheet && pending.flight!=null && remote.version>pending.version) {
                if (!http.recordedSheetEdit(target,requireNotNull(userId),pending,expected)) conflict()
                if (remote.data!=expected && (remote.version==pending.version+1 ||
                    !independentTail(rest,expected,remote.data))) conflict()
                readOriginal()
                pending=PriorQueue(remote.data,remote.version,rest)
            } else if (remote.version > pending.version && expected == remote.data && expected != pending.base) {
                pending = PriorQueue(remote.data,remote.version,rest)
            } else {
                if (remote.version != pending.version || remote.data != canonical(pending.base)) conflict()
                if (pending.flight == null) {
                    val groups = pending.queue.take(packet.metadata.size)
                    pending = pending.copy(queue = rest,flight = PriorFlight(groups,packet))
                }
                PriorAccess(http).verify(target)
                readOriginal()
                save(pending,beforeSend=true)
                val receipt = http.submit(target.endpoint,packet)
                val acknowledged = canonical(applySheetPatches(remote.data,receipt.patches))
                if (receipt.version < pending.version || acknowledged != expected) conflict()
                remote = CurrentSnapshot(acknowledged,receipt.version)
                pending = PriorQueue(acknowledged,receipt.version,rest)
            }
            save(pending)
        }
        // The acknowledgement belongs to the reviewed bytes only. Release the checkpoint
        // even when a non-locking editor has meanwhile replaced its original record.
        if (!local.replacePair(LocalChange(done(item.key),completed,stamp),LocalChange(key,raw,null))) conflict()
        // The archived copy may already have been pruned by another login.
        // A replacement still needs its own review, but cannot undo this receipt.
        val latest = requireNotNull(source).selected(requireNotNull(userId),item.key)
        if (latest != null && (latest.key != item.key || latest.value != item.original))
            throw Problem(409,"Выбранные правки перенесены. В источнике есть другие изменения. Обновите список.")
        return null
    }
}
