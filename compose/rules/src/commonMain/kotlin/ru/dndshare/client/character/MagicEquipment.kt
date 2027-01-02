package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

enum class MagicEquipmentKind(
    val field: String,
    val parameter: String,
    val typeId: Long,
    val title: String,
) {
    Weapon("weapon", "weapon_base_item_id", 1, "Основа оружия"),
    Armor("armor_base", "armor_base_item_id", 12, "Основа доспеха"),
}

fun magicEquipmentBase(item: CatalogueItem, params: JsonObject, kind: MagicEquipmentKind): Long? {
    if (item.typeId != 19L) return null
    val rule = item.data[kind.field] as? JsonObject ?: return null
    val id = rule["base_item_id"].referenceId()?.takeIf { it>0 } ?: params[kind.parameter].referenceId() ?: return null
    val allowed = rule["allowed_base_item_ids"].arrayValue().mapNotNull { it.referenceId() }
    return id.takeIf {
        it > 0 && ((rule["base_item_id"].referenceId() ?: 0L)>0L || allowed.isEmpty() || it in allowed)
    }
}

fun eligibleMagicEquipmentBase(
    item: CatalogueItem,
    base: CatalogueItem,
    kind: MagicEquipmentKind,
): Boolean {
    if (item.typeId!=19L || base.id<=0 || base.typeId != kind.typeId || base.id == 64L) return false
    if (kind == MagicEquipmentKind.Armor && base.data["armor"] !is JsonObject) return false
    val rule = item.data[kind.field] as? JsonObject ?: return false
    val fixed = rule["base_item_id"].referenceId()?.takeIf { it>0 }
    val allowed = rule["allowed_base_item_ids"].arrayValue().mapNotNull { it.referenceId() }
    return if (fixed != null) base.id == fixed else allowed.isEmpty() || base.id in allowed
}

fun materializeMagicWeapon(
    entry: JsonObject,
    item: CatalogueItem,
    items: Map<Long, CatalogueItem>,
): JsonObject {
    if (item.typeId != 19L) return JsonObject(entry - "magic_item_id")
    require(item.data["weapon"] is JsonObject) { "Этот предмет не используется как оружие." }
    val params = entry["params"].objectValue()
    val id =
        magicEquipmentBase(item, params, MagicEquipmentKind.Weapon)
            ?: error("Выберите основу оружия.")
    val base = items[id] ?: error("Дождитесь загрузки основы оружия.")
    require(eligibleMagicEquipmentBase(item, base, MagicEquipmentKind.Weapon)) {
        "Эта основа не подходит предмету."
    }
    return JsonObject(
        entry +
            mapOf(
                "item_id" to JsonPrimitive(id),
                "magic_item_id" to JsonPrimitive(item.id),
                "params" to JsonObject(params - MagicEquipmentKind.Weapon.parameter),
            )
    )
}

fun magicBaseKinds(item: CatalogueItem):List<MagicEquipmentKind> =
    MagicEquipmentKind.entries.filter { item.typeId==19L && item.data[it.field] is JsonObject }

fun magicSource(entry:JsonObject,items:Map<Long,CatalogueItem>):CatalogueItem? =
    items[entry.inventoryReference()]?.takeIf { it.typeId==19L }

fun chosenBase(item:CatalogueItem,entry:JsonObject,kind:MagicEquipmentKind):Long? {
    val physical = if (kind == MagicEquipmentKind.Weapon && entry["magic_item_id"].referenceId() == item.id)
        entry["item_id"].referenceId()?.takeIf { it > 0 } else null
    return physical ?: magicEquipmentBase(item,entry["params"].objectValue(),kind)
}

/** Preserve immutable instance identity, initial maximums and every field
 * that the form does not own. A missing physical base may be assigned once. */
fun configureMagicItem(
    sheet:CharacterSheet?,item:CatalogueItem,previous:JsonObject?,bases:Map<MagicEquipmentKind,Long>,
    choices:JsonObject,charges:Map<String,String>,items:Map<Long,CatalogueItem>,metadata:HandbookMetadata,
):JsonObject {
    require(sheet!=null || previous==null)
    require(item.typeId==19L && !item.hidden)
    val existing=previous ?: buildJsonObject { put("item_id",item.id) }
    require(magicSource(existing,items)?.id==item.id)
    val params=existing["params"].objectValue()
    val magic=params["magic"].objectValue()
    require(magic["lost"]!=JsonPrimitive(true)) { "Свойства этого экземпляра утрачены." }
    validateCharacterChoices(item,choices,sheet,items,metadata,magic)
    val needs=magicBaseKinds(item)
    val proposed=params.toMutableMap()
    for (kind in needs) {
        val fixed=chosenBase(item,existing,kind)
        require(fixed==null || bases[kind]==null || bases[kind]==fixed) { "Основа экземпляра уже задана." }
        val id=requireNotNull(fixed ?: bases[kind]) { "Выберите основу для предмета." }
        val base=requireNotNull(items[id]) { "Описание основы не загружено." }
        require(eligibleMagicEquipmentBase(item,base,kind) && (!base.hidden || fixed!=null)) { "Основа недоступна для этого предмета." }
        proposed[kind.parameter]=JsonPrimitive(id)
    }
    val stock=magic.toMutableMap()
    if (choices.isNotEmpty() || "choices" in magic) stock["choices"]=choices
    if (stock.isNotEmpty()) proposed["magic"]=JsonObject(stock)
    val state=configureCharges(item,charges,params,JsonObject(proposed))
    val updated=JsonObject(existing+("params" to state))
    return if (MagicEquipmentKind.Weapon in needs) materializeMagicWeapon(updated,item,items) else updated
}

fun magicSettingsPatch(sheet:CharacterSheet,previous:JsonObject,next:JsonObject):SheetPatch {
    val uid=previous.text("uid")
    require(uid.isNotBlank() && uid==next.text("uid"))
    val path=inventoryInstancePath(sheet,uid)
    require(sheetValue(sheet.data,path)==previous) { "Параметры предмета изменились. Откройте его заново." }
    require(next.filterKeys { it !in setOf("params","item_id","magic_item_id") }==
        previous.filterKeys { it !in setOf("params","item_id","magic_item_id") })
    return SheetPatch(path=path,value=next)
}

fun attunePatch(sheet:CharacterSheet,uid:String,items:Map<Long,CatalogueItem>,active:Boolean):SheetPatch {
    val row=inventoryInstances(sheet).singleOrNull { it.first.text("uid")==uid }?.first
        ?: error("Экземпляр предмета недоступен.")
    val item=magicSource(row,items)
    require(item!=null && item.data.text("attunement")!="none")
    val params=row["params"].objectValue()
    require(params["magic"].objectValue()["lost"]!=JsonPrimitive(true))
    require(!active || params["creation"].objectValue()["expired"]!=JsonPrimitive(true))
    return sheetFieldPatch(sheet,inventoryInstancePath(sheet,uid)+sheetPath("params","magic","attuned"),JsonPrimitive(active))
}
