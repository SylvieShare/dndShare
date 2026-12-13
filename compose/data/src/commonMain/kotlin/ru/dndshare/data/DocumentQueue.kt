package ru.dndshare.data

import ru.dndshare.client.character.SheetChange
import ru.dndshare.client.character.SheetPacket
import ru.dndshare.client.model.WireJson

/** Account-scoped index. Each document owns its payload and its conflict policy. */
internal class DocumentQueue(private val store: LocalStore, private val key: String) {
    suspend fun ids(): Set<String> = store.record<Set<String>>(key).orEmpty()

    suspend fun mark(id: String, pending: Boolean) {
        segment(id)
        repeat(8) {
            val previous = store.read(key)
            val ids = previous?.let { WireJson.decodeFromString<Set<String>>(it) }.orEmpty()
            val next = if (pending) ids + id else ids - id
            if (next == ids || store.replace(key, previous,
                    next.takeIf { it.isNotEmpty() }?.let { WireJson.encodeToString(it) })) return
        }
        throw Problem(409, "Не удалось обновить очередь. Повторите попытку.")
    }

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

/** A response belonging to a different edit never advances the local document. */
internal suspend fun Transport.submit(path: String, packet: SheetPacket): SheetChange {
    val result = WireJson.decodeFromString<SheetChange>(call(path, "PATCH", packet.payload()))
    if (result.mutationId != packet.mutationId || result.fromVersion != packet.baseVersion ||
        result.version < result.fromVersion) {
        throw Problem(502, "Не удалось подтвердить сохранение. Правки остались на устройстве.")
    }
    return result
}
