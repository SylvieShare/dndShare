package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.model.*

enum class PresetAction(val title: String, val art: Long) {
    Unarmed("Рукопашный удар",64), Improvised("Импровизированное оружие",35),
}

data class PresetRolls(
    val attack: SheetRollRequest, val damage: SheetRollRequest, val strength: Int,
    val proficiency: Int, val effect: Int, val die: String,
)

fun presetAction(derived: DndDerivedValues, kind: PresetAction, critical: Boolean = false): PresetRolls {
    val unarmed = kind == PresetAction.Unarmed
    val strength = abilityModifier(derived.score("STR"))
    val proficiency = if (unarmed) derived.sheet.proficiency() else 0
    val context = RuleContext(kind="attack",ability=1,weaponKind="melee")
    val effect = derived.bonus("weapon_damage_bonus", context)
    val modifier = strength + effect
    val die = if (unarmed) "1" else if (critical) "2d4" else "1d4"
    val expr = if (unarmed) (1 + modifier).coerceAtLeast(0).toString()
        else die + if (modifier == 0) "" else signed(modifier)
    val attack = SheetRollRequest(kind.title,kind="attack",ability=1,bonus=strength+proficiency,
        weaponKind="melee",improvised=!unarmed,proficiencyRank=if (unarmed) 1 else 0,sourceName=kind.title)
    val damage = SheetRollRequest("Урон · " + kind.title,kind="damage",formula=expr,minimumTotal=0,
        damageTerms=listOf(SheetDamageTerm(expr,"Дробящий")))
    return PresetRolls(attack,damage,strength,proficiency,effect,die)
}

fun CharacterSheet.equipAttack(uid: String, items: Map<Long,CatalogueItem>): List<SheetPatch> {
    val model = normalizeInventorySpaces(values["items"].objectValue())
    val entry = requireNotNull(inventoryEntry(model,uid)) { "Предмет больше не найден." }
    require(entry["item_id"].referenceId() != null && resolveWeapon(entry,items) != null) {
        "Для этого предмета нет подходящей записи в справочнике."
    }
    val count = entry["count"].number(1)
    val weapons = values["weapon"].arrayValue()
    val key = if (count > 1) Uuid.random().toString() else uid
    require(weapons.none { it.objectValue().text("uid") == key })
    val source=magicSource(entry,items)
    val configured=if (source!=null && entry["magic_item_id"].referenceId()==null)
        materializeMagicWeapon(entry,source,items) else entry
    val active=JsonObject(configured-"count"+("uid" to JsonPrimitive(key)))
    val changed = inventoryActionPatches(this,uid,"inventory-count",buildJsonObject { put("delta",-1) },items)
    return changed + SheetPatch(path=sheetPath("values","weapon"),value=JsonArray(weapons+active))
}

fun CharacterSheet.addMagicAttack(configured:JsonObject,item:CatalogueItem):SheetPatch {
    require(item.typeId==19L && !item.hidden && item.id==configured["magic_item_id"].referenceId())
    require((configured["item_id"].referenceId() ?: 0L)>0L && "count" !in configured && "uid" !in configured)
    val next=JsonObject(configured+("uid" to JsonPrimitive(Uuid.random().toString())))
    return SheetPatch(path=sheetPath("values","weapon"),value=JsonArray(values["weapon"].arrayValue()+next))
}

fun CharacterSheet.addAttack(item: CatalogueItem): SheetPatch {
    require(item.typeId == 1L && item.id > 0 && !item.hidden)
    val entry = buildJsonObject {
        put("uid",Uuid.random().toString())
        put("item_id",item.id)
        put("params",buildJsonObject {})
    }
    return SheetPatch(path=sheetPath("values","weapon"),value=JsonArray(values["weapon"].arrayValue() + entry))
}

fun CharacterSheet.customizeAttack(uid: String, ability: Long?, proficient: Boolean): SheetPatch {
    require(ability == null || ability in 1..6)
    val row = values["weapon"].arrayValue().map { it.jsonObject }.single { it.text("uid") == uid }
    val updated = row.toMutableMap()
    if (ability == null) updated.remove("stat_suggest_id") else updated["stat_suggest_id"] = JsonPrimitive(ability)
    updated["proficient"] = JsonPrimitive(proficient)
    return SheetPatch(path=sheetPath("values","weapon")+sheetSelector("uid",JsonPrimitive(uid)),value=JsonObject(updated))
}
