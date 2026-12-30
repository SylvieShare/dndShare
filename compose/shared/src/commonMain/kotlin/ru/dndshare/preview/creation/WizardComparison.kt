package ru.dndshare.preview.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

/** Show differences between lookalikes, without displaying serialized ids or internal field keys. */
internal fun wizardDifferences(
    titles:List<String>, facts:List<Map<String,String>>,
):List<List<String>> {
    require(titles.size==facts.size)
    val result=MutableList(titles.size) { emptyList<String>() }
    for (group in titles.indices.groupBy { titles[it] }.values) {
        if (group.size<2) continue
        val keys=group.flatMap { facts[it].keys }.distinct()
        val differences=keys.filter { key -> group.map { facts[it][key].orEmpty() }.distinct().size>1 }
        for ((position,index) in group.withIndex()) {
            val lines=differences.take(2).map { key ->
                val value=facts[index][key].orEmpty().trim().ifBlank { "—" }
                "$key · $value"
            }
            val ambiguous=group.any { other ->
                other!=index && differences.take(2).all { key -> facts[index][key]==facts[other][key] }
            }
            result[index]=if (ambiguous) lines+("Вариант "+(position+1)) else lines
        }
    }
    return result
}

internal fun CreationContext.wizardFacts(value:CreationDraft):Map<String,String> = buildMap {
    for ((key,title) in listOf("race" to "Раса","subrace" to "Подраса","charClass" to "Класс",
        "subclass" to "Подкласс","background" to "Предыстория")) {
        value.selected[key]?.let { items[it] }?.takeUnless { it.hidden }?.let { put(title,it.name) }
    }
    for ((index,key) in creationStats.withIndex()) value.scores[key]?.let { put(statTitles[index],it.toString()) }
    value.persona["alignment"]?.let { put("Мировоззрение",it) }
    put("Покупки",value.cart.size.toString())
}

internal fun RedCore.wizardFacts(value:RedDraft):Map<String,String> = buildMap {
    put("Район",value.home)
    put("Родной язык",value.language+" · "+value.nativeRank)
    for (row in value.extraSkills) put((byKey[row.key]?.text("name") ?: row.key)+" · "+row.name,row.rank.toString())
    redMethods.firstOrNull { it.first==value.method }?.let { put("Способ",it.second) }
    for ((schema,values) in listOf(data["lifepath"] to value.life,template(value)["life"] to value.roleLife)) {
        for (pair in schema.arrayValue().filterIsInstance<JsonArray>()) {
            val key=pair.getOrNull(0)?.jsonPrimitive?.content ?: continue
            val label=pair.getOrNull(1)?.jsonPrimitive?.content ?: continue
            values[key]?.takeIf(String::isNotBlank)?.let { put(label,it) }
        }
    }
    for ((stat,score) in value.stats) put(stat,score.toString())
    put("Покупки",value.cart.sumOf { it.count }.toString())
}
