package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

/** Resource identity belongs to the granting instance, never the counter position. */
internal class ActionResourceBinding(row: JsonObject) {
    private val pool = row.text("resource_pool_key").trim()
    private val item = row["resource_item_id"].referenceId()?.takeIf { it > 0 }
    private val key = row.text("resource_key").trim()
    private val bound = pool.isNotEmpty() || item != null || key.isNotEmpty() ||
        row["uses_resource"] == JsonPrimitive(true)
    val cost = if (bound) row["resource_cost"].number().coerceAtLeast(0) else 0

    fun resolve(feature: OwnedFeature, resources: List<ResourceControl>): ResourceControl? {
        if (!bound) return null
        if (pool.isNotEmpty()) {
            return resources.singleOrNull { it.key == "classes:$pool" }
                ?: resources.singleOrNull { it.rule.text("pool_key") == pool }
        }
        val local = item == null || item == feature.item.id
        val entry = featureEntryKey(feature)
        return resources.singleOrNull { candidate ->
            val owner = candidate.owner ?: return@singleOrNull false
            owner.itemId == (item ?: feature.item.id) &&
                (!local || (owner.valueId == feature.key && owner.entryKey == entry)) &&
                (if (key.isNotEmpty() || item == null) owner.resourceKey == key else true)
        }
    }
}

data class SpellCharge(val resource: ResourceControl, val cost: Int) {
    val available get() = resource.value >= cost
}

/** Manual spending is separate from applying a spell or rolling its dice.
 * A named pool is a legacy fallback only when no action defines the link. */
fun spellCharge(reference: JsonObject, title: String, action: FeatureAction?,
    resources: List<ResourceControl>): SpellCharge? {
    if (reference["slotless"] != JsonPrimitive(true)) return null
    val source = reference["source"].objectValue()
    val item = source["item_id"].referenceId() ?: return null
    val uid = source.text("entry_key")
    if (action != null) {
        val feature = action.feature ?: return null
        if (feature.item.id != item || (uid.isNotBlank() && featureEntryKey(feature) != uid)) return null
        val pool = action.resource ?: return null
        return if (action.resourceCost > 0) SpellCharge(pool, action.resourceCost) else null
    }
    val pool = resources.singleOrNull {
        val owner = it.owner ?: return@singleOrNull false
        owner.itemId == item && (uid.isBlank() || owner.entryKey == uid) &&
            it.title.equals(title, ignoreCase = true)
    } ?: return null
    return SpellCharge(pool, 1)
}
