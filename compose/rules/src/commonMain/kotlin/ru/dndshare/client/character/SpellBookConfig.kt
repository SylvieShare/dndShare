package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.model.*

data class BookConfig(val name:String, val classId:Long?, val mode:String, val ability:Int,
                      val attack:Int=0, val save:Int=0) {
    companion object {
        fun from(tab:JsonObject)=BookConfig(tab.text("name").ifBlank { "Магия" },tab["class_item_id"].referenceId(),
            tab.text("mode").ifBlank { "known" },tab["casting_ability"].number(),
            tab["attack_bonus"].number(),tab["save_bonus"].number())
    }
}

fun CharacterSheet.configureBook(key:String?, config:BookConfig):List<SheetPatch> {
    val book=values["spells"].objectValue()
    val rows=book["tabs"].arrayValue().map { it.jsonObject }
    val id=key ?: "tab:"+Uuid.random()
    val previous=rows.singleOrNull { it.text("key")==id }
    require(id.isNotBlank() && (key==null || previous!=null)) { "Книга уже изменилась." }
    require(config.name.isNotBlank() && config.name.trim().length<=100)
    require(config.mode in setOf("prepared","known","spellbook"))
    require(config.ability in 0..6 && config.attack in -99..99 && config.save in -99..99)
    val owner=config.classId
    if (owner!=null && owner!=previous?.get("class_item_id").referenceId()) {
        require(values["classes"].arrayValue().any { it.referenceId()==owner }) { "Класс не найден." }
        require(rows.none { it["class_item_id"].referenceId()==owner }) { "У класса уже есть вкладка." }
    }
    val fields=buildJsonObject {
        put("name",config.name.trim())
        put("mode",config.mode)
        put("class_item_id",owner?.let(::JsonPrimitive) ?: JsonNull)
        put("casting_ability",if (config.ability==0) JsonPrimitive("") else JsonPrimitive(config.ability))
        put("attack_bonus",config.attack)
        put("save_bonus",config.save)
    }
    val path=sheetPath("values","spells","tabs")
    val address=path+sheetSelector("key",JsonPrimitive(id))
    if (previous!=null) return fields.mapNotNull { (k,v)->
        if (previous[k]==v) null else SheetPatch(path=address+JsonPrimitive(k),value=v)
    }
    val tab=buildJsonObject { put("key",id); fields.forEach { (k,v)->put(k,v) };put("spells",JsonArray(emptyList())) }
    val tabs=JsonArray(listOf(tab))
    return listOf(when {
        values["spells"] !is JsonObject -> SheetPatch(path=sheetPath("values","spells"),value=buildJsonObject {
            put("tabs",tabs);put("grants",JsonArray(emptyList()));put("slot_pools",buildJsonObject {})
        })
        book["tabs"] !is JsonArray -> SheetPatch(path=path,value=tabs)
        else -> SheetPatch("insert",address,tab)
    })
}

fun CharacterSheet.removeBook(key:String):List<SheetPatch> {
    val book=values["spells"].objectValue()
    require(key.isNotBlank() && book["tabs"].arrayValue().count { it.jsonObject.text("key")==key }==1)
    val path=sheetPath("values","spells")
    return buildList {
        val grants=book["grants"].arrayValue()
        for (grant in grants.map { it.jsonObject }.filter { it.text("tab_key")==key }) {
            val grantKey=grant.text("key")
            require(grantKey.isNotEmpty() && grants.count { it.jsonObject.text("key")==grantKey }==1)
            add(SheetPatch("remove",path+JsonPrimitive("grants")+sheetSelector("key",JsonPrimitive(grantKey))+JsonPrimitive("tab_key")))
        }
        add(SheetPatch("remove",path+JsonPrimitive("tabs")+sheetSelector("key",JsonPrimitive(key))))
    }
}

private fun CharacterSheet.newSlots(pool:String, totals:List<Int>):JsonArray {
    require(pool in setOf("short_rest","long_rest") && totals.size==9 && totals.all { it in 0..99 })
    val book=values["spells"].objectValue()
    val pools=book["slot_pools"].objectValue()
    val rows=pools[pool].arrayValue().map { it.jsonObject }
    val byLevel=rows.associateBy { it["level"].number() }
    require(byLevel.keys.all { it in 1..9 } && rows.size==byLevel.size) { "Неизвестный формат ячеек." }
    val next=JsonArray(totals.mapIndexedNotNull { i,total ->
        if (total==0) return@mapIndexedNotNull null
        val before=byLevel[i+1].orEmpty()
        buildJsonObject {
            before.forEach { (k,v)->put(k,v) }
            put("level",i+1);put("total",total)
            put("used",before["used"].number().coerceIn(0,total))
        }
    })
    return next
}

fun CharacterSheet.configurePools(entries:Map<String,List<Int>>):List<SheetPatch> {
    val book=values["spells"].objectValue()
    val path=sheetPath("values","spells")
    val updated=JsonObject(entries.mapValues { (pool,totals)->newSlots(pool,totals) })
    if (book["slot_pools"] is JsonObject) return updated.mapNotNull { (pool,next)->
        if (book["slot_pools"].objectValue()[pool]==next) null else SheetPatch(path=path+sheetPath("slot_pools",pool),value=next)
    }
    return listOf(when {
        values["spells"] !is JsonObject -> SheetPatch(path=path,value=buildJsonObject {
            put("slot_pools",updated);put("grants",JsonArray(emptyList()));put("tabs",JsonArray(emptyList()))
        })
        else -> SheetPatch(path=path+JsonPrimitive("slot_pools"),value=updated)
    })
}
