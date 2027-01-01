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
    if (text("mode") == "selected") this["ids"].arrayValue().mapNotNull { it.referenceId() }.filter { it > 0 }.toSet()
    else null

/** null means all publications. An explicit empty selection admits only
 * personal items and those with no assigned publication. */
data class CatalogueScope(val books: Set<Long>? = null, val allowLegacy: Boolean = false) {
    fun narrow(filter: Set<Long>): CatalogueScope =
        if (filter.isEmpty()) this else copy(books = books?.intersect(filter) ?: filter)

    fun accepts(item: CatalogueItem, edition: Long): Boolean =
        !item.hidden && (books == null || item.matchesBooks(books)) && item.compatibility.any {
            it.sourceVersionId == edition && when (it.status) {
                "native", "compatible" -> true
                "legacy", "requires_adaptation" -> allowLegacy
                else -> false
            }
        }

    fun writeTo(original: JsonObject): JsonObject = JsonObject(original + mapOf(
        "mode" to JsonPrimitive(if (books == null) "all" else "selected"),
        "ids" to JsonArray(books.orEmpty().sorted().map(::JsonPrimitive)),
        "allowLegacy" to JsonPrimitive(allowLegacy),
    ))
}

fun JsonObject.catalogueScope() = CatalogueScope(allowedBookIds(), this["allowLegacy"] == JsonPrimitive(true))

fun catalogueScopePatch(data: JsonObject, next: CatalogueScope): List<SheetPatch> {
    val settings = data["settings"]
    require(settings == null || settings == JsonNull || settings is JsonObject) { "Неизвестный формат настроек листа." }
    val raw = settings.objectValue()["contentSources"]
    require(raw == null || raw == JsonNull || raw is JsonObject) { "Неизвестный формат источников." }
    val original = raw.objectValue()
    if (original.catalogueScope() == next) return emptyList()
    val value = next.writeTo(original)
    return listOf(if (settings is JsonObject)
        SheetPatch(path = sheetPath("settings", "contentSources"), value = value)
    else SheetPatch(path = sheetPath("settings"), value = buildJsonObject { put("contentSources", value) }))
}
