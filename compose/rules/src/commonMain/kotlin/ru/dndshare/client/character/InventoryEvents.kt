package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun inventoryName(entry: JsonObject, items: Map<Long, CatalogueItem>) =
    entry["override"].objectValue().text("name").ifBlank {
        resolveInventoryItem(entry, items)?.name ?: entry.label().ifBlank { "Предмет" }
    }

private fun inventoryChange(entry: JsonObject, items: Map<Long, CatalogueItem>, count: Int, remaining: Int) =
    buildJsonObject {
        val id = entry["magic_item_id"].referenceId() ?: entry["item_id"].referenceId()
        putJsonObject("source") {
            put("itemId", id)
            put("name", inventoryName(entry, items))
            put("instanceUid", entry.text("uid"))
        }
        put("itemId", id)
        put("count", count)
        put("remaining", remaining)
    }

/** Only explicit stack edits are public. Equipping, moving, splitting off a weapon
 * and server-authorized consumable use have distinct semantics. */
fun inventoryCountEvent(entry: JsonObject, items: Map<Long, CatalogueItem>, remaining: Int): SheetEvent? {
    val before = entry["count"].number(1).coerceAtLeast(1)
    if (remaining == before) return null
    val added = remaining > before
    val data = inventoryChange(entry, items, kotlin.math.abs(remaining - before), remaining)
    val action = if (added) "Добавлено: " else "Удалено: "
    return SheetEvent(if (added) "item_added" else "item_removed",
        action + data["source"].objectValue().text("name"), data)
}

fun inventorySectionEvent(model: JsonObject, section: JsonObject, items: Map<Long, CatalogueItem>): SheetEvent? {
    val entries = inventorySpaceEntries(model, section.text("id"))
    if (entries.isEmpty()) return null
    val name = section.text("name")
    return SheetEvent("item_removed", "Удалены предметы секции: $name", buildJsonObject {
        put("sectionName", name)
        putJsonArray("removedEntries") {
            for (entry in entries) add(inventoryChange(entry, items, entry["count"].number(1).coerceAtLeast(1), 0))
        }
    })
}

/** Older additions and consumable uses omit count for a single item. */
fun inventoryTransition(type: String, data: JsonObject): String? {
    if (type !in setOf("item_added", "item_removed", "item_spent")) return null
    val remaining = (data["remaining"] as? JsonPrimitive)?.intOrNull ?: return null
    val count = (data["count"] as? JsonPrimitive)?.intOrNull ?: if (type == "item_removed") return null else 1
    val before = if (type == "item_added") remaining.toLong() - count else remaining.toLong() + count
    if (count < 1 || remaining < 0 || before < 0) return null
    return "$before → $remaining"
}
