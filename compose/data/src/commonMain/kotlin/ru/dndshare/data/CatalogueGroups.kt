package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.CatalogueItem

data class CatalogueGroup(val key:String, val title:String, val entries:List<CatalogueItem>)

/** A collection row belongs to one group. Matching filters still examines all values. */
fun catalogueGroups(rows:List<CatalogueItem>, field:CatalogueFacet?, labels:List<Pair<JsonPrimitive,String>>):List<CatalogueGroup> {
    if (field==null) return listOf(CatalogueGroup("", "", rows))
    val path=field.path
    val kind=path.substringAfterLast('.')
    val dice=(field.field["type"] as? JsonPrimitive)?.content=="dice"
    val names=labels.associate { it.first.content to it.second }
    val sections=rows.groupBy { item ->
        val raw=groupValue(item.data,path,dice)
        if (dice) dieGroup(raw) else raw
    }
    val missing=if (kind=="environment") "Среда не указана" else "Не указано"
    return sections.map { (key,items) ->
        CatalogueGroup(key,names[key] ?: key.ifBlank { missing },items)
    }.sortedWith(compareBy<CatalogueGroup> { it.key.isEmpty() }
        .thenBy { if (kind=="cr") challenge(it.key) else 0.0 }
        .thenBy { if (dice) it.key.removePrefix("d").toIntOrNull() ?: Int.MAX_VALUE else 0 }
        .thenBy { it.title.searchKey() }
        .thenBy { it.key })
}

private fun groupValue(data:JsonObject,path:String,dice:Boolean):String {
    var node:JsonElement?=data
    for (segment in path.split('.')) {
        val value=(node as? JsonObject)?.get(segment)
        node=if (value is JsonArray) value.firstOrNull() else value
    }
    val raw=if (dice && node is JsonObject) node["id"] ?: node["value"] ?: node["sides"] else node
    return (raw as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
}

private fun dieGroup(raw:String):String {
    val sides=raw.lowercase().removePrefix("d").toIntOrNull() ?: return raw
    return if (sides in listOf(4,6,8,10,12,20,100)) "d$sides" else raw
}

private fun challenge(raw:String):Double {
    val parts=raw.split('/',limit=2)
    val top=parts.first().toDoubleOrNull() ?: return Double.POSITIVE_INFINITY
    val divisor=if (parts.size==1) 1.0 else parts.last().toDoubleOrNull() ?: return Double.POSITIVE_INFINITY
    return if (divisor>0.0) top/divisor else Double.POSITIVE_INFINITY
}
