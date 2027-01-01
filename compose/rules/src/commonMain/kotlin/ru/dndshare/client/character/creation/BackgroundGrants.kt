package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class BackgroundPick(
    val field: CreationChoice,
    val options: List<CatalogueItem>,
    val selected: CatalogueItem?,
    val proficiency: Boolean,
    val equipment: Boolean,
)

/** Only equipment rows create owned instances. The summary omits a row
 * shown by its selector, never other grants of the same item. */
data class BackgroundGrants(
    val picks: List<BackgroundPick>,
    val tools: List<JsonObject>,
    val proficiencies: List<Pair<Long?, String>>,
    val equipment: List<JsonObject>,
    val coins: Map<String, Int>,
    val goldOption: Int,
    val missingEquipment: Boolean,
    val fixedTools: List<JsonObject>,
    val fixedEquipment: List<JsonObject>,
) {
    val choices = picks.map { it.field }
}

private data class GrantRow(val entry: JsonObject, val fromChoice: Boolean = false)

internal fun resolveBackgroundGrants(context: CreationContext): BackgroundGrants {
    val data = context.item("background")?.data.objectValue()
    val revised = context.draft.version == "2024"
    val takeGold = revised && context.picked("backgroundGold").firstOrNull() == "yes"
    val includeEquipment = if (revised) !takeGold else !context.draft.buyEquipment
    val gold = data["starting_gold"].number().takeIf { it > 0 } ?: 50
    fun entry(item: CatalogueItem, row: JsonObject? = null) = buildJsonObject {
        put("item_id", item.id)
        put("typeId", item.typeId)
        put("name", item.name)
        put("count", row?.get("count").number(1).coerceAtLeast(1))
        put("params", row?.get("params").objectValue())
    }
    fun rows(key: String) = data[key].arrayValue().mapNotNull { raw ->
        val row = raw.objectValue()
        context.availableItem(row["item_id"].referenceId())?.let { GrantRow(entry(it, row)) }
    }.toMutableList()
    val tools = rows("tool_items")
    val equipment = if (includeEquipment) rows("equipment_items") else mutableListOf()
    val missing = revised && includeEquipment && equipment.size != data["equipment_items"].arrayValue().size
    val picks = mutableListOf<BackgroundPick>()
    val proficiencies = mutableListOf<Pair<Long?, String>>()
    for (raw in data["item_choices"].arrayValue()) {
        val def = raw.objectValue()
        val key = def.text("key").takeIf { it.isNotBlank() } ?: continue
        val field = "background:$key"
        val options = def["option_item_ids"].arrayValue()
            .mapNotNull { context.availableItem(it.referenceId()) }.distinctBy { it.id }
        val selected = context.picked(field).singleOrNull()?.toLongOrNull()?.let { id ->
            options.firstOrNull { it.id == id }
        }
        val proficiency = def["grants_tool_proficiency"] == JsonPrimitive(true)
        val grant = includeEquipment && def["grants_equipment_item"] == JsonPrimitive(true)
        if (proficiency || grant) {
            val choice = CreationChoice(field, def.text("label").ifBlank { "Предмет предыстории" },
                1, options.map { it.id.toString() to it.name }, itemOptions = true)
            picks.add(BackgroundPick(choice, options, selected, proficiency, grant))
        }
        if (proficiency && selected != null)
            proficiencies.add(def["replace_tool_prof_id"].referenceId() to selected.name)
        fun replace(list: MutableList<GrantRow>, replacement: String) {
            val id = def[replacement].referenceId()
            val index = if (id == null) -1 else list.indexOfFirst { it.entry["item_id"].referenceId() == id }
            if (index >= 0) list.removeAt(index)
            if (selected != null) list.add(if (index < 0) list.size else index, GrantRow(entry(selected), proficiency || grant))
        }
        if (def["grants_tool_item"] == JsonPrimitive(true)) replace(tools, "replace_tool_item_id")
        if (grant) replace(equipment, "replace_equipment_item_id")
    }
    val coins = linkedMapOf<String, Int>()
    if (takeGold) coins["3"] = gold
    if (includeEquipment) for (raw in data["starting_coins"].arrayValue()) {
        val row = raw.objectValue()
        val id = row["currency_id"].referenceId()?.takeIf { it in 1L..5L }?.toString() ?: continue
        val amount = row["amount"].number()
        if (amount > 0) coins[id] = (coins[id] ?: 0) + amount
    }
    return BackgroundGrants(
        picks, tools.map { it.entry }, proficiencies, equipment.map { it.entry }, coins, gold, missing,
        tools.filterNot { it.fromChoice }.map { it.entry },
        equipment.filterNot { it.fromChoice }.map { it.entry },
    )
}
