package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Resolve old catalogue objects by id against the chosen edition. Never reuse their rules,
 * thumbnails or other embedded data as the current catalogue. */
fun CreationContext.priorDndDraft(source:String,compact:Boolean):CreationDraft? {
    val old=WireJson.parseToJsonElement(source).jsonObject
    val version=old.text("version").ifBlank { "2014" }
    require(version in setOf("2014","2024") && old["flowVersion"].number(2) in 1..4)
    if (version!=draft.version) return null
    require(draft.template=="DND5" && old.keys.any { it in setOf("name","scores","race","charClass","persona") })
    val settings=old["contentSources"].objectValue()
    val sources=buildJsonObject {
        put("mode",if (settings.text("mode")=="selected") "selected" else "all")
        put("ids",JsonArray(settings["ids"].arrayValue().map { JsonPrimitive(it.jsonPrimitive.long) }.distinct()))
        put("allowLegacy",false)
    }
    val start=CreationDraft(editionId=draft.editionId,version=version,name=old.text("name"),contentSources=sources)
    val context=copy(draft=start)
    fun item(value:JsonElement?):CatalogueItem {
        val id=requireNotNull(value.referenceId())
        return requireNotNull(context.items[id]?.takeIf { !it.hidden && contentSourceEligible(it,sources) }) { "В справочнике нет записи №$id." }
    }
    val selected=buildMap {
        for (key in listOf("race","subrace","charClass","subclass","background"))
            old[key]?.takeUnless { it is JsonNull }?.let { put(key,item(it).id) }
    }
    val base=start.copy(selected=selected,raceVariant=old.text("raceVariant"))
    val scoped=context.copy(draft=base)
    require(scoped.refreshSelections().removed.isEmpty()) { "Проверьте редакцию и доступные книги." }
    val choices=priorChoices(old,scoped,::item)
    val stats=priorScores(old,base)
    val gear=old["classEquipmentChoices"].objectValue()
    for (branch in gear.values) for (picks in branch.jsonObject["picks"].objectValue().values)
        for (value in picks.jsonArray) if (value!=JsonNull && value.jsonPrimitive.content.isNotBlank()) {
            requireNotNull(scoped.equipmentPool.resolve(value)) { "Проверьте доступность выбранного снаряжения." }
        }
    fun equipment(field:String)=old[field].arrayValue().map {
        val row=it.jsonObject
        val product=item(row["item_id"])
        require(product.typeId in setOf(1L,2L,10L,12L,13L,14L,19L))
        buildJsonObject {
            put("item_id",product.id);put("name",product.name);put("typeId",product.typeId)
            put("count",row["count"].number(1).also { n->require(n in 1..100000) })
            put("params",row["params"].objectValue())
        }
    }
    val persona=old["persona"].objectValue()
    fun upload(key:String):Long? {
        val value=persona[key]?.takeUnless { it==JsonNull } ?: return null
        return value.jsonObject.getValue("upload_id").jsonPrimitive.long.also { require(it>0) }
    }
    val buy=old["buyStartingEquipment"]==JsonPrimitive(true)
    val wealth=(old["startingWealthRoll"] as? JsonObject)?.let { original ->
        val rolls=original["rolls"].arrayValue().map { it.jsonPrimitive.int.also { n->require(n in 1..4) } }
        buildJsonObject {
            put("classKey",scoped.classRuleKey(scoped.item("charClass")))
            put("gold",original.getValue("gold").jsonPrimitive.int.also { require(it>=0) })
            put("rolls",JsonArray(rolls.map(::JsonPrimitive)))
            put("multiplier",original["multiplier"].number(1))
        }
    }
    val step=old["step"].number()
    val target=if (compact) when (step) {
        0 -> when { "race" !in selected -> 1; "charClass" !in selected -> 2; "background" !in selected -> 3; else -> 5 }
        1 -> 4
        else -> 2
    } else when {
        buy && step==5 -> 6
        step>=5 -> 5
        else -> step.coerceAtLeast(0)
    }
    return stats.copy(step=target,choices=choices,backgroundAsi=old["backgroundAsi"].objectValue().mapValues {
        require(it.key in creationStats)
        it.value.jsonPrimitive.int.also { n->require(n in 0..2) }
    },persona=persona.filterKeys { it in setOf("alignment","traits","ideals","bonds","flaws","appearance",
        "backstory","allies","age","height","weight","eyes","hair","skin","notes") }
        .mapValues { it.value.jsonPrimitive.contentOrNull.orEmpty() },
        portraitUpload=upload("portrait")?.let { buildJsonObject { put("upload_id",it);put("url","/api/storage/images/$it") } },
        iconUploadId=upload("icon"),equipmentChoices=gear,buyEquipment=buy,wealth=wealth,
        cart=equipment("startingShopCart"),additionalEquipment=equipment("equipment"))
}

private fun priorScores(old:JsonObject,base:CreationDraft):CreationDraft {
    val method=when (old.text("statMethod")) { "pointbuy" -> "point"; "roll" -> "roll"; "array","" -> "array"; else -> error("Неизвестный метод") }
    val scores=old["scores"].objectValue().filterValues { it!=JsonNull }.mapValues {
        require(it.key in creationStats)
        it.value.jsonPrimitive.int
    }
    val rolls=old["rollSeries"].arrayValue().map { series ->
        val dice=series.jsonObject.getValue("dice").jsonArray.map { it.jsonObject.getValue("value").jsonPrimitive.int }
        require(dice.size==4 && dice.all { it in 1..6 })
        require(dice.sortedDescending().take(3).sum()==series.jsonObject["total"].number())
        dice
    }
    val totals=old["rollPool"].arrayValue().map { it.jsonPrimitive.int }
    require(rolls.size in listOf(0,6) && totals.size in listOf(0,6) && totals.all { it in 3..18 })
    val draft=base.copy(method=method,rolls=rolls,priorTotals=if (rolls.isEmpty()) totals else emptyList())
    if (method=="point") return draft.copy(scores=scores)
    val pool=draft.scorePool()
    if (method=="roll" && totals.isNotEmpty()) require(pool==totals)
    val remaining=pool.indices.toMutableList()
    return draft.copy(assignments=scores.mapValues { (_,value) ->
        val index=remaining.first { pool[it]==value }
        remaining.remove(index)
        index
    })
}

private fun priorChoices(old:JsonObject,ctx:CreationContext,item:(JsonElement?)->CatalogueItem):Map<String,List<String>> {
    val result=mutableMapOf<String,List<String>>()
    fun put(key:String,raw:JsonElement?) {
        if (raw==null || raw==JsonNull) return
        val entries=if (raw is JsonArray) raw else listOf(raw)
        val values=entries.map { it.jsonPrimitive.content }.filter { it.isNotBlank() }
        if (values.isNotEmpty()) result[key]=values
    }
    fun nested(prefix:String,raw:JsonElement?) {
        for ((key,value) in raw.objectValue()) put("$prefix|$key",value)
    }
    for ((field,key) in mapOf("asiChoice" to "asi","raceSkillIds" to "raceSkills","raceLangIds" to "raceLanguages",
        "featIds" to "feats","skillIds" to "classSkills","classToolProficiencyIds" to "classTools",
        "bgLangIds" to "backgroundLanguages","originFeatId" to "originFeat")) put(key,old[field])
    for (value in old["featIds"].arrayValue()) require(item(value).typeId==7L)
    for ((key,value) in old["featSelections"].objectValue()) nested(key,value)
    val origin=ctx.item("background")?.data?.get("origin_feat_id").referenceId() ?: old["originFeatId"].referenceId()
    if (origin!=null) {
        require(item(JsonPrimitive(origin)).typeId==7L)
        nested("origin:$origin",old["originFeatChoices"])
    }
    if (old["backgroundTakeGold"]==JsonPrimitive(true)) result["backgroundGold"]=listOf("yes")
    for ((key,value) in old["backgroundItemChoices"].objectValue()) put("background:$key",value)
    for ((field,value) in old["choices"].objectValue()) {
        if (value.arrayValue().isEmpty()) continue
        val ability=item(JsonPrimitive(field.substringBefore(':').toLong()))
        val options=itemChoices(ability)
        val key=if (':' in field) field.substringAfter(':') else options.single().text("key")
        require(options.any { it.text("key")==key })
        put("${ability.id}|$key",value)
    }
    for ((parent,plan) in old["abilitySelections"].objectValue()) {
        val children=plan.jsonObject["entries"].arrayValue().map { entry ->
            val child=item(entry)
            require(child.data["selection_parent_id"].referenceId()==parent.toLong())
            nested(child.id.toString(),entry.jsonObject["choices"])
            child.id.toString()
        }
        if (children.isNotEmpty()) result["selection:$parent"]=children
    }
    for (spell in old["spellIds"].arrayValue()) {
        val row=item(spell)
        require(row.typeId==5L && row.data["lvl"].number() in 0..1)
        val key=if(row.data["lvl"].number()==0) "cantrips" else "spells1"
        result[key]=result[key].orEmpty()+row.id.toString()
    }
    return result
}
