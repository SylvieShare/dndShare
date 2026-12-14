package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.model.*

fun CharacterSheet.bookEntry(tabKey: String, item: CatalogueItem?, items: Map<Long,CatalogueItem>,
                             replaceKey: String? = null): SheetPatch {
    val tab = values["spells"].objectValue()["tabs"].arrayValue().map { it.jsonObject }.single {
        it.text("key") == tabKey
    }
    val entries = tab["spells"].arrayValue().map { it.jsonObject }
    val path = sheetPath("values","spells","tabs") + sheetSelector("key",JsonPrimitive(tabKey)) + JsonPrimitive("spells")
    if (replaceKey != null) require(entries.any { it.text("key") == replaceKey })
    val id = replaceKey ?: "spell:" + Uuid.random().toString()
    val address = path + sheetSelector("key",JsonPrimitive(id))
    if (item == null) {
        require(replaceKey != null)
        return SheetPatch("remove",address)
    }
    require(item.typeId == 5L && !item.hidden && item.id > 0)
    require(entries.none { it.text("key") != replaceKey && it.referenceId() == item.id }) { "Заклинание уже есть в этом разделе." }
    val issues = spellBookEligibility(this,tab,item,items,replaceKey.orEmpty())
    require(issues.isEmpty()) { issues.joinToString(" ") }
    val value = buildJsonObject {
        put("id",item.id); put("key",id); put("prepared",false)
    }
    return if (tab["spells"] !is JsonArray) SheetPatch(path=path,value=JsonArray(listOf(value)))
        else SheetPatch(if (replaceKey == null) "insert" else "set",address,value)
}

fun CharacterSheet.castingBonuses(tab: String,attack: Int,save: Int): List<SheetPatch> {
    require(attack in -99..99 && save in -99..99)
    val address = sheetPath("values","spells","tabs") + sheetSelector("key",JsonPrimitive(tab))
    val source = sheetValue(data,address).objectValue()
    require(source.isNotEmpty())
    return listOf("attack_bonus" to attack,"save_bonus" to save).mapNotNull { (key,n) ->
        if (source[key].number() == n) null
        else SheetPatch(path=address+JsonPrimitive(key),value=JsonPrimitive(n))
    }
}
