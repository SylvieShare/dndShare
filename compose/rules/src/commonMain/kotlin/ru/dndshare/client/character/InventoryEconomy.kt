package ru.dndshare.client.character

import kotlin.math.floor
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class InventoryEconomy(val cost: JsonElement?, val weight: Double?)

fun CatalogueItem?.isPotion(): Boolean = this?.typeId == 10L

fun resolveInventoryItem(entry: JsonObject, items: Map<Long, CatalogueItem>): CatalogueItem? {
    if (entry["magic_item_id"].referenceId() != null) return resolveWeapon(entry, items)
    val item = items[entry["item_id"].referenceId()] ?: return null
    val custom = entry["override"].objectValue()
    return item.copy(
        name = custom.text("name").ifBlank { item.name },
        data = JsonObject(item.data + custom),
    )
}

fun inventoryDescription(entry: JsonObject, item: CatalogueItem?): String =
    (entry["override"].objectValue()["desc"] as? JsonPrimitive)?.contentOrNull ?: item?.data?.text("desc").orEmpty()

fun inventoryDisplayName(entry: JsonObject, items: Map<Long, CatalogueItem>, type: ItemType?): String {
    val item = items[entry.inventoryReference()]
    val labels = item?.let { row ->
        type.inventoryParameters(row).mapNotNull { it.label(entry["params"].objectValue()) }
    }.orEmpty()
    return (listOf(inventoryName(entry, items)) + labels).joinToString(" · ")
}

private fun JsonElement?.decimal(): Double? {
    val raw = this as? JsonPrimitive ?: return null
    return (if (raw.isString && raw.content.isBlank()) 0.0 else raw.doubleOrNull)?.takeIf {
        it.isFinite()
    }
}

private fun inventoryRounded(value: Double) = floor(value * 1e8 + .5) / 1e8

private fun inventoryNumber(value: Double): JsonElement =
    if (!value.isFinite()) JsonNull
    else if (value % 1.0 == 0.0 && value >= Long.MIN_VALUE && value <= Long.MAX_VALUE)
        JsonPrimitive(value.toLong())
    else JsonPrimitive(value)

/** Catalogue prices/weights are per purchase; explicit overrides describe one owned unit. */
fun inventoryItemEconomy(item: CatalogueItem?, entry: JsonObject, type: ItemType? = null): InventoryEconomy {
    val data = item?.data ?: JsonObject(emptyMap())
    val custom = entry["override"].objectValue()
    val params = entry["params"].objectValue()
    val count = (entry["count"].decimal() ?: 1.0).coerceAtLeast(1.0)
    val quantity = data["purchase_quantity"].decimal()?.takeIf { it > 0 && it % 1.0 == 0.0 } ?: 1.0
    val measured = item?.let { type.inventoryParameters(it) }
        ?.firstOrNull { it.costKey.isNotEmpty() || it.weightKey.isNotEmpty() }
    // Older offline snapshots did not retain the instance schema. Stored lengths still count.
    val legacy = type?.instanceFields !is JsonArray
    val length = (measured?.text(params)?.toDoubleOrNull() ?: params["length_ft"].decimal().takeIf { legacy })
        ?.takeIf { it.isFinite() && it > 0 }
    val unitCost = data[measured?.costKey ?: if (legacy) "unit_cost_copper" else ""].decimal()
    val unitWeight = data[measured?.weightKey ?: if (legacy) "unit_weight" else ""].decimal()
    val measuredCost = if (length != null && unitCost != null) buildJsonObject {
        put("value", inventoryNumber(length * unitCost))
        put("suggest_id", 1)
    } else null
    val measuredWeight = if (length != null && unitWeight != null) length * unitWeight else null
    val ownCost = custom["cost"]?.takeUnless { it == JsonNull }
    val ownWeight = custom["weight"]?.takeUnless { it == JsonNull }
    val cost = ownCost ?: measuredCost ?: data["cost"]?.takeUnless { it == JsonNull }
    val weight =
        if (ownWeight != null) ownWeight.decimal() else measuredWeight ?: data["weight"].decimal()
    val costFactor = if (ownCost != null || measuredCost != null) count else count / quantity
    val weightFactor = if (ownWeight != null || measuredWeight != null) count else count / quantity
    val scaled =
        if (cost is JsonObject)
            JsonObject(
                cost.mapValues { (key, raw) ->
                    if (
                        key in setOf("value", "min", "max") &&
                            raw != JsonNull &&
                            (raw as? JsonPrimitive)?.content != ""
                    )
                        raw.decimal()?.let { inventoryNumber(inventoryRounded(it * costFactor)) }
                            ?: raw
                    else raw
                }
            )
        else cost
    return InventoryEconomy(
        scaled,
        weight?.let { inventoryRounded(it * weightFactor) }?.takeIf { it.isFinite() },
    )
}

fun inventoryEntriesWeight(
    entries: List<JsonObject>, items: Map<Long, CatalogueItem>, types: Map<Long, ItemType> = emptyMap(),
): Double = inventoryRounded(entries.sumOf { entry ->
    val item = resolveInventoryItem(entry, items)
    inventoryItemEconomy(item, entry, types[item?.typeId]).weight ?: 0.0
})

fun inventoryPrice(raw:JsonElement?,fallback:String="",lookup:(Long?)->String={""}):String {
    fun JsonElement?.scalar()=(this as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val cost=raw.objectValue()
    val currency=cost["suggest_id"].referenceId()
    val coin=when(currency) {
        1L->"мм"; 2L->"см"; 3L->"зм"; 4L->"эм"; 5L->"пм"
        else->lookup(currency)
    }
    val value=cost["value"].scalar()
    val min=cost["min"].scalar()
    val max=cost["max"].scalar()
    val range=if (min.isNotEmpty() && max.isNotEmpty()) if(min==max) min else "$min–$max" else ""
    val amount=listOf(value,range).filter(String::isNotBlank).distinct().joinToString(" / ")
    return if (amount.isBlank()) raw.scalar().ifBlank { fallback } else "$amount $coin".trim()
}
