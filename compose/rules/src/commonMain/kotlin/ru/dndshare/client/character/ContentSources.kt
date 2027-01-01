package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun contentSourceEligible(item: CatalogueItem, settings: JsonObject): Boolean {
    val chosen = settings.allowedBookIds() ?: return true
    return item.matchesBooks(chosen)
}

// A restricted empty set differs from a cleared list filter. Personal and
// unassigned items remain available with either filter, as in the handbook.
fun CatalogueItem.matchesBooks(ids: Set<Long>): Boolean =
    userId != null || contentSources.isEmpty() || contentSources.any { it.id in ids }

fun JsonObject.allowedBookIds(): Set<Long>? =
    if (text("mode") == "selected") this["ids"].arrayValue().mapNotNull { it.referenceId() }.toSet()
    else null
