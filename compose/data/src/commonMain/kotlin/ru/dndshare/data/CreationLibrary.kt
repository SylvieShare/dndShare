package ru.dndshare.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import ru.dndshare.client.character.creation.itemChoices
import ru.dndshare.client.model.GameContext
import ru.dndshare.client.character.referenceId
import ru.dndshare.client.character.CatalogueScope
import ru.dndshare.client.model.text

private val creationTypes = setOf(8L, 16L, 9L, 17L, 3L, 4L, 5L, 7L, 11L, 1L, 2L, 10L, 12L, 13L, 14L, 18L, 19L)

/** Offline libraries already include all types. A guest fetches only the wizard
 * families plus the catalogue families referenced by configurable choices. */
suspend fun Catalogue.creationLibrary(context: GameContext): Library {
    // Keep an edition-scoped superset so the impact preview and cancel
    // use the same snapshot, including after a network disconnect.
    val scope = CatalogueScope(allowLegacy = true)
    val cached = offline(context.sourceId)
    if (cached != null) {
        val entries = cached.filter(context.sourceVersionId, null, "", sources = scope)
        if (entries.isNotEmpty()) return Library(cached.metadata, entries.associateBy { it.id })
    }
    return coroutineScope {
        val dictionaries = async { metadata(context) }
        val rows = families(context, creationTypes, scope).filterNot { it.hidden }
        val referenced = rows.flatMap { itemChoices(it) }
            .filter { it.text("source") == "item" }
            .mapNotNull { it["from_item_type_id"].referenceId() }
            .filter { it > 0 }.toSet() - creationTypes
        val extra = if (referenced.isEmpty()) emptyList() else families(context, referenced, scope)
        Library(dictionaries.await(), (rows + extra).filterNot { it.hidden }.associateBy { it.id })
    }
}
