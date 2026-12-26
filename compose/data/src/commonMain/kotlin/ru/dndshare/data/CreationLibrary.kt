package ru.dndshare.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import ru.dndshare.client.character.creation.itemChoices
import ru.dndshare.client.model.GameContext
import ru.dndshare.client.character.referenceId
import ru.dndshare.client.model.text

private val creationTypes = setOf(8L, 16L, 9L, 17L, 3L, 4L, 5L, 7L, 11L, 1L, 2L, 10L, 12L, 13L, 14L, 18L, 19L)

/** Offline libraries already include all types. A guest fetches only the wizard
 * families plus the catalogue families referenced by configurable choices. */
suspend fun Catalogue.creationLibrary(context: GameContext): Library {
    val cached = offline(context.sourceId)
    if (cached != null) {
        val entries = cached.filter(context.sourceVersionId, null, "")
        if (entries.isNotEmpty()) return Library(cached.metadata, entries.associateBy { it.id })
    }
    return coroutineScope {
        val dictionaries = async { metadata(context) }
        val rows = families(context, creationTypes).filterNot { it.hidden }
        val referenced = rows.flatMap { itemChoices(it) }
            .filter { it.text("source") == "item" }
            .mapNotNull { it["from_item_type_id"].referenceId() }
            .filter { it > 0 }.toSet() - creationTypes
        val extra = if (referenced.isEmpty()) emptyList() else families(context, referenced)
        Library(dictionaries.await(), (rows + extra).filterNot { it.hidden }.associateBy { it.id })
    }
}
