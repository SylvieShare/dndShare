package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.model.*

// The character PATCH endpoint uses the server JSON body limit.
private const val SHEET_BODY_BYTES = 16 * 1024 * 1024
private const val UID_SAMPLE = "00000000-0000-0000-0000-000000000000"

fun CharacterSheet.equipAttack(
    uid: String,
    items: Map<Long, CatalogueItem>,
    quantity: Int = 1,
    baseId: Long? = null,
    expected: JsonObject? = null,
): List<SheetPatch> {
    require(uid.isNotBlank())
    val entry = requireNotNull(inventoryEntry(values["items"].objectValue(), uid)) { "Предмет больше не найден." }
    require(expected == null || entry == expected) { "Стопка изменилась. Откройте перенос заново." }
    val count = entry["count"].number(1)
    require(quantity in 1..count) { "Укажите доступное количество предметов." }

    val source = magicSource(entry, items)
    val owned = if (baseId != null) {
        require(source != null && chosenBase(source, entry, MagicEquipmentKind.Weapon) == null) {
            "Основа экземпляра уже задана."
        }
        val base = requireNotNull(items[baseId]) { "Описание основы не загружено." }
        val settings = data["settings"].objectValue()["contentSources"].objectValue()
        require(!base.hidden && contentSourceEligible(base, settings) &&
            eligibleMagicEquipmentBase(source,base,MagicEquipmentKind.Weapon)) { "Основа недоступна на листе." }
        val params = entry["params"]
        require(params == null || params == JsonNull || params is JsonObject) { "Проверьте параметры предмета." }
        materializeMagicWeapon(JsonObject(entry + ("params" to JsonObject(
            params.objectValue() + (MagicEquipmentKind.Weapon.parameter to JsonPrimitive(baseId))
        ))), source, items)
    } else if (source != null && (entry["magic_item_id"].referenceId() == null || entry["item_id"].referenceId() == null)) {
        require(chosenBase(source, entry, MagicEquipmentKind.Weapon) != null) { "Выберите основу оружия." }
        materializeMagicWeapon(entry, source, items)
    } else entry
    require(owned["item_id"].referenceId() != null && resolveWeapon(owned, items) != null) {
        "Для этого предмета нет подходящей записи в справочнике."
    }

    val weapons = values["weapon"].arrayValue()
    val keys = weapons.mapTo(mutableSetOf()) { it.objectValue().text("uid") }
    require(keys.add(uid)) { "Этот экземпляр уже есть в списке оружия." }
    val inventory = inventoryActionPatches(this, uid, "inventory-count",
        buildJsonObject { put("delta", -quantity) }, items)
    val path = sheetPath("values", "weapon")
    val fields = owned - "count" - "uid"
    val all = quantity == count
    if (quantity > 1) {
        val template = JsonObject(fields + ("uid" to JsonPrimitive(UID_SAMPLE)))
        val packet = SheetPacket(version, UID_SAMPLE, inventory + SheetPatch(path = path, value = JsonArray(weapons)))
        val fixed = WireJson.encodeToString(packet).encodeToByteArray().size
        val rowBytes = template.toString().encodeToByteArray().size
        val separators = if (weapons.isEmpty()) quantity - 1 else quantity
        val originalIdDelta = if (all) JsonPrimitive(uid).toString().encodeToByteArray().size - UID_SAMPLE.length - 2 else 0
        require(fixed + rowBytes.toLong() * quantity + separators + originalIdDelta <= SHEET_BODY_BYTES) {
            "Пакет переноса слишком большой. Уменьшите количество."
        }
    }
    val moved = List(quantity) { index ->
        val key = if (index == 0 && all) uid else Uuid.random().toString().also { require(keys.add(it)) }
        JsonObject(fields + ("uid" to JsonPrimitive(key)))
    }
    return inventory + SheetPatch(path = path, value = JsonArray(weapons + moved))
}
