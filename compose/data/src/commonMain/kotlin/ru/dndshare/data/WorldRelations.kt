package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

// An edge is identified by the target namespace and id, independently of array order.
// Missing edge, present without a note, and present with text are distinct states.
private fun JsonElement?.edges():Map<WorldRef,JsonObject> = buildMap {
    for (element in this@edges as? JsonArray ?: throw Problem(409,"Обновите список связей.")) {
        val link=element as? JsonObject ?: throw Problem(409,"Некорректная связь.")
        val ref=WorldRef.read(link) ?: throw Problem(409,"Неизвестный тип связи.")
        if (put(ref,ref.relation(link.text("note")))!=null) throw Problem(409,"Связь повторяется.")
    }
}

/** Only concurrent edits of an existing note may be rebased. Keep the identity
 * and unrelated fields of the original record. The next save still reads the server. */
class WorldNoteConflict internal constructor(
    local: JsonObject, server: JsonObject, val target: WorldRef,
    private val before: JsonObject, private val reviewed: JsonObject,
) : EditConflict(local, server) {
    fun reviewedBase(record: JsonObject): JsonObject {
        val edges = record["relations"].edges()
        require(edges[target] == before)
        val links = edges.map { (ref, link) -> if (ref == target) reviewed else link }
        return JsonObject(record + ("relations" to JsonArray(links)))
    }
}

internal fun mergeWorldLinks(base:JsonObject,draft:JsonObject,server:JsonObject):JsonElement {
    val old=base["relations"].edges()
    val mine=draft["relations"].edges()
    val remote=server["relations"].edges()
    val merged=remote.toMutableMap()
    for (ref in old.keys+mine.keys) {
        val change=mine[ref]
        if (old[ref]==change || remote[ref]==change) continue
        if (old[ref]!=remote[ref]) {
            fun side(link:JsonObject?)=buildJsonObject {
                put("relations",buildJsonObject {
                    val kind=when (ref.kind) {
                        StoryKind.Npc -> "Персонаж"
                        StoryKind.Location -> "Место"
                        StoryKind.Quest -> "Задание"
                        StoryKind.Material -> "Материал"
                        else -> error("Invalid world target")
                    }
                    put(kind+" №"+ref.id,link?.text("note")?.ifBlank { "Без заметки" } ?: "Связь удалена")
                })
            }
            val previous=old[ref]
            val latest=remote[ref]
            if (previous!=null && change!=null && latest!=null)
                throw WorldNoteConflict(side(change),side(latest),ref,previous,latest)
            throw EditConflict(side(change),side(latest))
        }
        if (change==null) merged.remove(ref) else merged[ref]=change
    }
    return if (merged==remote) server.getValue("relations") else JsonArray(merged.values.toList())
}
