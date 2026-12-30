package ru.dndshare.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

const val priorEditorMessage = "Запись открыта в другом окне. Закройте редактор и обновите список."
const val priorPrefix = "journal:dndshare.document-pending.v1."

enum class PriorType(val title: String) {
    Character("Лист персонажа"), Command("Изменения листа мастером"), Map("Личная карта"),
    Table("Карта сессии"), World("Карта мира"), Battle("Бой"),
}

@Serializable
data class PriorRecord(val key: String, val value: String, val fingerprint: String, val active: Boolean = false, val unclaimed: Boolean = false) {
    init { require(fingerprint.matches(Regex("[a-f0-9]{64}"))) }
}

/** Read-only. The account identifier comes from the current authenticated workspace. */
fun interface PriorStorage {
    suspend fun read(account: Long): List<PriorRecord>

    /** Hold the same record lock as the previous editor, where supported. */
    suspend fun reserve(key: String): () -> Unit = {}
    suspend fun selected(account: Long, key: String): PriorRecord? = read(account).singleOrNull { it.key == key }
}

fun priorPrefixes(account: Long): List<String> {
    require(account > 0)
    return listOf("character:$account:","character-command:$account:","$account:map:",
        "$account:session-map:","$account:global-map:","encounter:$account:").map { priorPrefix + it }
}

internal data class PriorTarget(val type: PriorType, val id: String, val session: String? = null) {
    val endpoint: String get() = when (type) {
        PriorType.Character, PriorType.Command -> "/char/$id/data"
        PriorType.Map -> "/maps/$id"
        PriorType.Table -> "/sessions/$session/maps/$id"
        PriorType.World -> "/sessions/$session/global-maps/$id"
        PriorType.Battle -> "/sessions/$id/encounter"
    }
}

fun priorJournalKey(source: String): String =
    if (source.startsWith("local:")) "journal:" + source.removePrefix("local:") else source

internal fun priorTarget(source: String, account: Long): PriorTarget? {
    val key = priorJournalKey(source)
    val prefixes = priorPrefixes(account)
    val index = prefixes.indexOfFirst { key.startsWith(it) }
    if (index < 0 || key.length > 420) return null
    val type = PriorType.entries[index]
    val parts = key.substring(prefixes[index].length).split(":queue:")
    val ids = parts.first().split(':')
    if (parts.size > 2 || parts.size == 2 && !parts.last().matches(Regex("[a-zA-Z0-9_-]{1,128}"))) return null
    if (ids.any { !it.matches(Regex("[a-zA-Z0-9_-]{1,128}")) }) return null
    return when (type) {
        PriorType.Table, PriorType.World -> if (ids.size == 2) PriorTarget(type,ids[1],ids[0]) else null
        else -> ids.singleOrNull()?.let { PriorTarget(type,it) }
    }
}

/** Only queues with a personal owner can survive a login change.
 * Session access and GM rights must be re-established independently. */
internal fun isPersonalPriorQueue(key: String, owner: Long): Boolean =
    when (priorTarget(key,owner)?.type) {
        PriorType.Character, PriorType.Map -> true
        else -> false
    }

@Serializable
internal data class PriorGroup(val patches: List<SheetPatch>, val metadata: JsonObject = buildJsonObject {})

@Serializable
internal data class PriorFlight(val groups: List<PriorGroup>, val packet: SheetPacket)

@Serializable
internal data class PriorQueue(
    val base: JsonObject, val version: Long, val queue: List<PriorGroup>, val flight: PriorFlight? = null,
) {
    fun check(target: PriorTarget): JsonObject {
        require(version >= 0)
        val rows = flight?.groups.orEmpty() + queue
        require(rows.isNotEmpty() && rows.size <= 10000)
        if (flight != null) {
            require(flight.groups.isNotEmpty() && flight.packet.baseVersion == version)
            require(flight.packet.mutationId.matches(Regex("[A-Za-z0-9_-]{1,128}")))
            require(flight.packet.patches == flight.groups.flatMap { it.patches })
            require(flight.packet.metadata == flight.groups.map { it.metadata })
        }
        val roots = when (target.type) {
            PriorType.Map -> setOf("name","document")
            PriorType.Table -> setOf("name","document","state")
            PriorType.World -> setOf("name","routes")
            else -> null
        }
        val operations = rows.flatMap { it.patches }
        require(operations.size <= 10000)
        for (row in rows) {
            require(row.patches.isNotEmpty() || row.metadata["events"].arrayValue().isNotEmpty())
            require(row.metadata["events"].arrayValue().size <= 50)
        }
        for (op in operations) {
            require(op.path.size in 1..64 && op.op in setOf("set","remove","order","insert"))
            if (roots != null) require(op.path.first().jsonPrimitive.content in roots)
            for (p in op.path) {
                val name = if (p is JsonObject) p.text("idField") else p.jsonPrimitive.content
                require(name.isNotEmpty() && name !in setOf("__proto__","constructor","prototype"))
            }
        }
        return applySheetPatches(base,operations)
    }

    /** Reuse a packet after a transport failure. Unsent changes follow the same limits as documentBatch.js. */
    fun packet(): SheetPacket {
        if (flight != null) return flight.packet
        val batch = mutableListOf<PriorGroup>()
        var operations = 0
        var events = 0
        for (group in queue) {
            val add = group.metadata["events"].arrayValue().size
            if (batch.size == 1000 || operations + group.patches.size > 10000 || events + add > 50) break
            batch += group
            operations += group.patches.size
            events += add
        }
        require(batch.isNotEmpty())
        return SheetPacket(version,Uuid.random().toString(),batch.flatMap { it.patches },batch.map { it.metadata })
    }
}

internal fun canonicalPriorMap(data: JsonObject): JsonObject {
    val document = data["document"] as? JsonObject ?: return data
    val fields = document.toMutableMap()
    if ((fields["cameras"] as? JsonArray)?.isEmpty() == true) fields.remove("cameras")
    (fields["tiles"] as? JsonArray)?.let { tiles ->
        fields["tiles"] = JsonArray(tiles.map { item ->
            if (item is JsonObject && item["mirrored"] == JsonPrimitive(false)) JsonObject(item - "mirrored")
            else item
        })
    }
    return JsonObject(data + ("document" to JsonObject(fields)))
}
