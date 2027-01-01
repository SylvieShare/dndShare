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

val CatalogueItem.bundleSize: Int
    get() = data["purchase_quantity"].number(1).takeIf { it in 1..100000 } ?: 1

fun CatalogueItem.purchaseParams() = buildJsonObject {
    if (data.text("measurement") == "length") put("length_ft", 50)
}

fun itemCopper(item: CatalogueItem, params: JsonObject = item.purchaseParams()): Int? {
    val length = (params["length_ft"] as? JsonPrimitive)?.doubleOrNull
    val rate = (item.data["unit_cost_copper"] as? JsonPrimitive)?.doubleOrNull
    val amount = if (length != null && length > 0 && rate != null && rate >= 0) length * rate else {
        val cost = item.data["cost"].objectValue()
        val value = (cost["value"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val factor = when (cost["suggest_id"].number()) {
            1 -> 1
            2 -> 10
            3 -> 100
            4 -> 50
            5 -> 1000
            else -> return null
        }
        value * factor
    }
    if (!amount.isFinite() || amount < 0 || amount > Int.MAX_VALUE) return null
    return kotlin.math.floor(amount + .5).toInt()
}

fun startingGoods(item: CatalogueItem): Boolean = item.userId == null && !item.hidden &&
    item.data["available_in_starting_shop"] == JsonPrimitive(true) && itemCopper(item) != null

data class ShopLine(val index: Int, val item: CatalogueItem?, val count: Int, val cost: Long?, val params: JsonObject)

fun shopCoins(value: Long): String {
    val parts = listOf(kotlin.math.abs(value / 100) to "зм", kotlin.math.abs(value % 100 / 10) to "см",
        kotlin.math.abs(value % 10) to "мм")
    val amount = parts.filter { it.first > 0 }.joinToString(" ") { it.first.toString() + " " + it.second }
    return (if (value < 0) "−" else "") + amount.ifBlank { "0 зм" }
}

data class ShopBalance(val budget: Long, val lines: List<ShopLine>) {
    val spent = lines.sumOf { it.cost ?: 0L }
    val remaining = budget - spent
    val problem = when {
        lines.any { it.cost == null } -> "Удалите недоступные позиции из корзины."
        remaining < 0 -> "Недостаточно золота."
        else -> null
    }
    fun canAdd(item: CatalogueItem, params: JsonObject = item.purchaseParams()): Boolean {
        val price = itemCopper(item, params) ?: return false
        return problem == null && price <= remaining &&
            lines.none { it.item?.id == item.id && it.params == params && it.count / item.bundleSize >= 999 }
    }
}

fun CreationContext.shopBalance(): ShopBalance {
    val budget = draft.wealth?.get("gold").number().coerceAtLeast(0) * 100L
    val lines = draft.cart.mapIndexed { index, row ->
        val item = items[row["item_id"].referenceId()]
        val count = row["count"].number()
        val params = row["params"].objectValue()
        val valid = item != null && startingGoods(item) && availableItem(item.id) != null &&
            count in 1..(999 * item.bundleSize) && count % item.bundleSize == 0
        val cost = if (valid) itemCopper(item, params)?.toLong()?.times(count / item.bundleSize) else null
        ShopLine(index, item, count, cost, params)
    }
    return ShopBalance(budget, lines)
}

fun CreationContext.adjustPurchase(index: Int, bundles: Int): CreationDraft {
    val current = draft.cart[index]
    val entries = draft.cart.toMutableList()
    require(bundles in 0..999)
    if (bundles == 0) entries.removeAt(index)
    else {
        val item = requireNotNull(items[current["item_id"].referenceId()])
        val count = bundles * item.bundleSize
        entries[index] = JsonObject(current + ("count" to JsonPrimitive(count)))
        if (count > current["count"].number()) {
            require(copy(draft = draft.copy(cart = entries)).shopBalance().problem == null)
        }
    }
    return draft.copy(cart = entries)
}

fun CreationContext.buy(item: CatalogueItem, bundles: Int, params: JsonObject = item.purchaseParams()): CreationDraft {
    require(draft.version in setOf("2014", "2024") && draft.buyEquipment && bundles in 0..999)
    require(startingGoods(item) && item in catalogue)
    val index = draft.cart.indexOfFirst { it["item_id"].referenceId() == item.id && it["params"].objectValue() == params }
    if (index >= 0) return adjustPurchase(index, bundles)
    if (bundles == 0) return draft
    val row = buildJsonObject {
        put("item_id", item.id)
        put("count", bundles * item.bundleSize)
        put("params", params)
    }
    val updated = draft.copy(cart = draft.cart + row)
    require(copy(draft = updated).shopBalance().problem == null)
    return updated
}

fun CreationContext.addPurchase(item: CatalogueItem, params: JsonObject = item.purchaseParams()): CreationDraft {
    val count = draft.cart.firstOrNull {
        it["item_id"].referenceId() == item.id && it["params"].objectValue() == params
    }?.get("count").number()
    return buy(item, count / item.bundleSize + 1, params)
}

fun CreationContext.purchaseConfiguration(
    item: CatalogueItem, bases: Map<MagicEquipmentKind, Long>, charges: Map<String, String>,
): JsonObject {
    val params = item.purchaseParams().toMutableMap()
    for (kind in magicBaseKinds(item)) {
        val id = magicEquipmentBase(item, JsonObject(emptyMap()), kind) ?: bases[kind]
        val base = requireNotNull(catalogue.find { it.id == id && eligibleMagicEquipmentBase(item, it, kind) }) {
            "Выберите основу предмета."
        }
        params[kind.parameter] = JsonPrimitive(base.id)
    }
    return configureCharges(item, charges, JsonObject(emptyMap()), JsonObject(params))
}
