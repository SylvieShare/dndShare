package ru.dndshare.client.character

import kotlinx.serialization.json.*

/** Only unambiguous circles are editable. Imported rows remain in the document,
 * including unknown shapes interleaved with known levels. */
class SpellPoolRows(private val source:JsonElement?) {
    private val raw=source.arrayValue()
    private val groups=raw.filterIsInstance<JsonObject>().groupBy { it["level"].number() }
    val rows=groups.mapNotNull { (level,group) ->
        val row=group.singleOrNull() ?: return@mapNotNull null
        if (level !in 1..9 || ("total" !in row && "used" !in row)) return@mapNotNull null
        for (field in listOf("total","used")) {
            if (field in row && row[field].number(-1)<0) return@mapNotNull null
        }
        level to row
    }.toMap()
    private val unsupported=source!=null && source!=JsonNull && source !is JsonArray
    val hasUnknown=unsupported || raw.size!=rows.size
    fun editable(level:Int)=!unsupported && level in 1..9 && (level !in groups || level in rows)

    internal fun rewrite(changes:Map<Int,JsonObject?>):JsonArray {
        require(!unsupported && changes.keys.all(::editable)) { "Не удалось однозначно определить круг ячеек." }
        val result=raw.mapNotNull { entry ->
            val level=entry.objectValue()["level"].number()
            if (level in changes) changes[level] else entry
        }.toMutableList()
        for ((level,row) in changes) if (row!=null && level !in rows) result.add(row)
        return JsonArray(result)
    }

    internal fun recovered():JsonArray= rewrite(rows.filterValues { it["used"].number()>0 }
        .mapValues { (_,row)->JsonObject(row+("used" to JsonPrimitive(0))) })
}

internal fun JsonElement?.checkedBookObject():JsonObject {
    require(this==null || this==JsonNull || this is JsonObject) { "Неизвестный формат книги заклинаний." }
    return objectValue()
}

internal fun JsonElement?.checkedBookRows():List<JsonElement> {
    require(this==null || this==JsonNull || this is JsonArray) { "Неизвестный формат списка в книге заклинаний." }
    return arrayValue()
}
