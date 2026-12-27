package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.SheetChange
import ru.dndshare.client.character.SheetPacket
import ru.dndshare.client.model.WireJson

/** The snapshot, a pending roll, and a pending application share one sheet.
 * Reserve one action only while all other action slots are empty. */
internal fun sheetConditions(id:String,document:SavedSheet?=null,except:String?=null):Map<String,String?> = buildMap {
    if (document!=null) put("sheet:$id",WireJson.encodeToString(document))
    for (name in listOf("spell-action:$id","d20-roll:$id","red-roll:$id")) if (name!=except) put(name,null)
}

/** Account-scoped index. Each document owns its payload and its conflict policy. */
internal class DocumentQueue(private val store: LocalStore, private val key: String) {
    suspend fun ids(): Set<String> = store.record<Set<String>>(key).orEmpty()

    /**
     * A stale tab may retry a changed index, but never replace a newer document.
     * Also check the marker when id is already present: a concurrent acknowledgement
     * could otherwise clear it while this tab appends an edit.
     */
    suspend fun commit(id: String, change: LocalChange, pending: Boolean, checks:Map<String,String?> = emptyMap()) {
        if (key == "table-requests") {
            require(change.key == id && (id.startsWith("exchange:") || id.startsWith("formula:") || id.startsWith("sequence:") ||
                id.startsWith("chronicle:") || id.startsWith("challenge:") || id.startsWith("impact:") || id.startsWith("experience:") || id.startsWith("table-maps:")))
        } else segment(id)
        require(key != change.key && (!pending || change.value != null))
        repeat(8) {
            val previous = store.read(key)
            val ids = previous?.let { WireJson.decodeFromString<Set<String>>(it) }.orEmpty()
            val next = if (pending) ids + id else ids - id
            val index = LocalChange(key, previous, next.takeIf { it.isNotEmpty() }?.let { WireJson.encodeToString(it) })
            // A crash between file writes may leave an extra index entry, never an unindexed draft.
            val done = if (pending) store.replacePair(index,change,checks) else store.replacePair(change,index,checks)
            if (done) return
            if (checks.any { store.read(it.key)!=it.value })
                throw Problem(409,if (key=="map-drafts") "Автосохранение отключено в другом окне. Черновик остался на устройстве."
                    else "В другом окне изменился лист или началось действие. Обновите лист.")
            if (store.read(change.key) != change.expected) {
                throw Problem(409, "Данные изменились в другом окне. Откройте документ заново.")
            }
        }
        throw Problem(409, "Не удалось обновить очередь. Повторите попытку.")
    }

    suspend fun putCommand(record: String, raw: String) =
        commit(record, LocalChange(record, null, raw), true)

    suspend fun clearCommand(record: String, raw: String) =
        commit(record, LocalChange(record, raw, null), false)

    suspend fun retry(except: String?, process: suspend (String) -> Unit) {
        for (id in ids()) {
            if (id == except) continue
            try {
                process(id)
            } catch (failure: Exception) {
                failure.explanation()
                if (failure is Problem && failure.status == 0) break
            }
        }
    }
}

internal fun SheetPacket.payload(): JsonObject = buildJsonObject {
    put("baseVersion", baseVersion)
    put("mutationId", mutationId)
    put("patches", patches.wireOperations())
    if (metadata.isNotEmpty()) put("metadata", JsonArray(metadata))
}

internal fun List<ru.dndshare.client.character.SheetPatch>.wireOperations() = buildJsonArray {
    for (patch in this@wireOperations) add(buildJsonObject {
        put("op", patch.op)
        put("path", JsonArray(patch.path))
        if (patch.op != "remove") put("value", patch.value)
        patch.idField?.let { put("idField", it) }
        patch.beforeId?.let { put("beforeId", it) }
    })
}

/** A response belonging to a different edit never advances the local document. */
internal suspend fun Transport.submit(path: String, packet: SheetPacket): SheetChange {
    val result = WireJson.decodeFromString<SheetChange>(call(path, "PATCH", packet.payload()))
    if (result.mutationId != packet.mutationId || result.fromVersion != packet.baseVersion ||
        result.version < result.fromVersion) {
        throw Problem(502, "Не удалось подтвердить сохранение. Правки остались на устройстве.")
    }
    return result
}
