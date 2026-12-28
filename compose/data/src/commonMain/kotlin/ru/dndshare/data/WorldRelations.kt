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
            throw EditConflict(side(change),side(remote[ref]))
        }
        if (change==null) merged.remove(ref) else merged[ref]=change
    }
    return if (merged==remote) server.getValue("relations") else JsonArray(merged.values.toList())
}
