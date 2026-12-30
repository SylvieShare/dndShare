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
    val book=values["spells"].checkedBookObject()
    val rows=book["tabs"].checkedBookRows().filterIsInstance<JsonObject>()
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
    val book=values["spells"].checkedBookObject()
    require(key.isNotBlank() && book["tabs"].checkedBookRows().count { it.objectValue().text("key")==key }==1)
    val path=sheetPath("values","spells")
    return buildList {
        val grants=book["grants"].checkedBookRows().filterIsInstance<JsonObject>()
        for (grant in grants.filter { it.text("tab_key")==key }) {
            val grantKey=grant.text("key")
            require(grantKey.isNotEmpty() && grants.count { it.text("key")==grantKey }==1)
            add(SheetPatch("remove",path+JsonPrimitive("grants")+sheetSelector("key",JsonPrimitive(grantKey))+JsonPrimitive("tab_key")))
        }
        val tabs=book["tabs"].arrayValue()
        // A legacy neighbour without a key cannot anchor an inverse insert.
        // Guard the complete list in that case so undo restores its exact order.
        if (tabs.any { it.objectValue().text("key").isBlank() }) {
            add(SheetPatch(path=path+JsonPrimitive("tabs"),value=JsonArray(tabs.filterNot { it.objectValue().text("key")==key })))
        } else add(SheetPatch("remove",path+JsonPrimitive("tabs")+sheetSelector("key",JsonPrimitive(key))))
    }
}

private fun CharacterSheet.newSlots(pool:String, totals:List<Int>):JsonArray {
    require(pool in setOf("short_rest","long_rest") && totals.size==9 && totals.all { it in 0..99 })
    val book=values["spells"].checkedBookObject()
    val poolRows=SpellPoolRows(book["slot_pools"].checkedBookObject()[pool])
    val changes=mutableMapOf<Int,JsonObject?>()
    for ((index,total) in totals.withIndex()) {
        val level=index+1
        val before=poolRows.rows[level].orEmpty()
        if (before["total"].number()==total) continue
        changes[level]=if (total==0) null else buildJsonObject {
            before.forEach { (k,v)->put(k,v) }
            if ("level" !in before) put("level",level)
            put("total",total)
            put("used",before["used"].number().coerceIn(0,total))
        }
    }
    return poolRows.rewrite(changes)
}

fun CharacterSheet.configurePools(entries:Map<String,List<Int>>):List<SheetPatch> {
    val book=values["spells"].checkedBookObject()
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
