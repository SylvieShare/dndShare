package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import kotlin.random.Random
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

fun CreationContext.startingFunds(roll: Boolean = false, random: Random = Random.Default): JsonObject {
    val selectedClass = item("charClass")
    val key = classRuleKey(selectedClass)
    val profile = rules["wealth"].objectValue()[key].objectValue()
    val dice = profile["dice"].number()
    val multiplier = profile["multiplier"].number(1)
    val rolls = if (roll) List(dice) { random.nextInt(1, 5) } else emptyList()
    val coins = if (roll && rolls.isNotEmpty()) rolls.sum() * multiplier
        else selectedClass?.data?.get("starting_gold").number(dice * 5 * multiplier / 2)
    return buildJsonObject {
        put("classKey", key)
        put("gold", coins.coerceAtLeast(0))
        put("rolls", JsonArray(rolls.map(::JsonPrimitive)))
        put("multiplier", multiplier)
    }
}

fun startingGoods(item: CatalogueItem): Boolean = item.userId == null && !item.hidden &&
    item.data["available_in_starting_shop"] == JsonPrimitive(true) && (itemCopper(item) ?: -1) >= 0

fun CreationContext.buy(item: CatalogueItem, bundles: Int): CreationDraft {
    require(draft.version in setOf("2014", "2024") && draft.buyEquipment && bundles in 0..999)
    require(startingGoods(item) && item in catalogue)
    val size = item.data["purchase_quantity"].number(1).coerceIn(1, 100000)
    val entries = draft.cart.filterNot { it["item_id"].referenceId() == item.id }.toMutableList()
    if (bundles > 0) entries.add(buildJsonObject {
        put("item_id", item.id)
        put("count", bundles * size)
        put("params", buildJsonObject { if (item.data.text("measurement") == "length") put("length_ft", 50) })
    })
    val updated = draft.copy(cart = entries)
    val budget = draft.wealth?.get("gold").number() * 100L
    require(entries.sumOf { entry ->
        val product = requireNotNull(items[entry["item_id"].referenceId()])
        val units = product.data["purchase_quantity"].number(1).coerceAtLeast(1)
        requireNotNull(itemCopper(product)).toLong() * entry["count"].number() / units
    } <= budget)
    return updated
}
