package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class CatalogueFacet(val path:String,val field:JsonObject) {
    val name=field.text("name").ifBlank { path }
    val logical=field.text("type") in setOf("boolean","bool")
    val dictionary=listOf("suggestTypeId","suggest_id","suggest_type_id").firstNotNullOfOrNull { field[it].referenceId() }
    val references=field["filter_item_type"].referenceId()

    fun options(words:List<Suggest>,entries:List<CatalogueItem>):List<Pair<JsonPrimitive,String>> {
        val labels=field["filter_labels"].objectValue()
        return when {
            logical -> listOf(JsonPrimitive(true) to "Да",JsonPrimitive(false) to "Нет")
            references != null -> {
                val rows = entries.filter { it.typeId == references && !it.hidden }.distinctBy { it.id }.sortedWith(catalogueOrder)
                val counts = rows.groupingBy { it.name.searchKey() }.eachCount()
                rows.map { row ->
                    val label = if (counts[row.name.searchKey()] == 1) row.name else {
                        val book = row.contentSources.firstOrNull()?.let { it.code.ifBlank { it.name } }
                        listOfNotNull(row.name, book, "№" + row.id).joinToString(" · ")
                    }
                    JsonPrimitive(row.id) to label
                }
            }
            dictionary!=null -> words.map { JsonPrimitive(it.id) to it.value }
            field["filter_values"] is JsonArray -> field["filter_values"].arrayValue().filterIsInstance<JsonPrimitive>()
                .map { it to labels.text(it.content).ifBlank { it.content } }
            field["options"] is JsonArray -> field["options"].arrayValue().mapNotNull { entry->
                val v=entry.objectValue()["value"] as? JsonPrimitive ?: return@mapNotNull null
                v to entry.jsonObject.text("label").ifBlank { v.content }
            }
            field.text("type")=="int" -> (1..20).map { JsonPrimitive(it) to it.toString() }
            else -> emptyList()
        }
    }
}

data class CatalogueControls(val filters:List<CatalogueFacet>, val groups:List<CatalogueFacet>)

/** The server may expose a virtual filter_path. Grouping always reads the actual document path. */
fun catalogueControls(type:ItemType?):CatalogueControls {
    val filters=mutableListOf<CatalogueFacet>()
    val groups=mutableListOf<CatalogueFacet>()
    fun visit(fields:JsonElement?,prefix:String,depth:Int) {
        if (depth>10) return
        for (row in fields.arrayValue().filterIsInstance<JsonObject>()) {
            val path=prefix+row.text("key")
            if(row.text("filter")=="true") filters.add(CatalogueFacet(row.text("filter_path").ifBlank {path},row))
            if(row.text("group")=="true") groups.add(CatalogueFacet(path,row))
            visit(row["fields"],"$path.",depth+1)
        }
    }
    visit(type?.fields,"",0)
    return CatalogueControls(filters.distinctBy { it.path },groups.distinctBy { it.path })
}

private val validFacet=Regex("[a-zA-Z0-9_]+(?:[.][a-zA-Z0-9_]+){0,9}")

fun catalogueFilters(raw:String?):JsonObject {
    val input=raw?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonObject
        ?: return JsonObject(emptyMap())
    return JsonObject(input.filter { (k,v)->
        validFacet.matches(k) && when (v) {
            is JsonArray -> v.isNotEmpty() && v.size<=128 && v.all { it is JsonPrimitive && it!=JsonNull && it.content.length<=160 }
            is JsonPrimitive -> !v.isString && v.booleanOrNull!=null
            else -> false
        }
    })
}

fun CatalogueItem.facetValues(path:String):List<String> {
    var nodes=listOf<JsonElement>(data)
    for (segment in path.split('.')) nodes=nodes.flatMap { entry ->
        when(val v=entry.objectValue()[segment]) {
            null,JsonNull -> emptyList()
            is JsonArray -> v
            else -> listOf(v)
        }
    }
    return nodes.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.distinct()
}

// Keep this projection in sync with effectSourceFilterSQL in internal/store.
private val basicEffects = setOf(
    "blinded", "charmed", "deafened", "frightened", "grappled", "incapacitated", "invisible",
    "paralyzed", "petrified", "poisoned", "prone", "restrained", "stunned", "unconscious",
    "exhaustion", "inspiration",
)

private fun CatalogueItem.effectSources(entries: Map<Long, CatalogueItem>) = buildList {
    if (data.text("code") in basicEffects) add("basic")
    for (row in data["application_sources"].arrayValue()) {
        val source = entries[row.objectValue()["item"].referenceId()] ?: continue
        if (source.hidden) continue
        when (source.typeId) {
            5L -> add("spell")
            10L -> add("potion")
            19L -> add("magic_item")
        }
    }
}

internal fun CatalogueItem.matchesFields(filters: JsonObject, entries: Map<Long, CatalogueItem> = emptyMap()) = filters.all { (path,filter) ->
    val values = if (typeId == 15L && path == "effect_source") effectSources(entries) else facetValues(path)
    when(filter) {
        is JsonArray -> filter.any { it.jsonPrimitive.content in values }
        else -> (values.firstOrNull() ?: "false")==filter.jsonPrimitive.content
    }
}

suspend fun catalogueOptions(repo:Catalogue,ctx:GameContext,fields:List<CatalogueFacet>,local:Library?):
    Map<String,List<Pair<JsonPrimitive,String>>> {
    val ids=fields.mapNotNull { it.dictionary }.toSet()
    val words=local?.metadata?.suggests ?: repo.suggestions(ids)
    val types=fields.mapNotNull { it.references }.toSet()
    val entries=if (types.isEmpty()) emptyList() else local?.filter(ctx.sourceVersionId,null,"")?.filter { it.typeId in types }
        ?: repo.families(ctx,types)
    return fields.associate { it.path to it.options(words[it.dictionary?.toString()].orEmpty(),entries) }
}
