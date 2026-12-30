package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

private data class GrantIdentity(val kind: String, val item: Long, val instance: String, val spell: Long)

private fun JsonObject.grantIdentity(): GrantIdentity? {
    val source = this["source"].objectValue()
    val kind = source.text("kind")
    if (kind != "magic_item" && kind != "ability") return null
    return GrantIdentity(kind, source["item_id"].referenceId() ?: return null,
        source.text("entry_key"), referenceId() ?: return null)
}

/** A stored grant can outlive its instance after a remote edit. Only use
 * verified rows, without rewriting the book or inventing a server entry key. */
fun CharacterSheet.availableGrants(items: Map<Long, CatalogueItem>): List<JsonObject> {
    val rows = values["spells"].objectValue()["grants"].arrayValue().filterIsInstance<JsonObject>()
    if (rows.none { it.grantIdentity() != null }) return rows
    val current = generatedGrants(this, ownedFeatures(this, items)).mapNotNull { it.grantIdentity() }.toSet()
    return rows.filter { row ->
        val id = row.grantIdentity() ?: return@filter true
        id in current || (id.kind == "ability" && id.instance.isEmpty() &&
            current.any { it.kind == id.kind && it.item == id.item && it.spell == id.spell })
    }
}

/** Update only changed instances on ordinary equipment edits. Incomplete
 * catalogue data for a different book must not delete its grants. */
internal fun changedGearGrants(before: CharacterSheet, after: CharacterSheet,
    items: Map<Long, CatalogueItem>): List<SheetPatch> {
    fun generated(sheet: CharacterSheet) = generatedGrants(sheet,
        ownedFeatures(sheet, items).filter { it.key == "magic_items" })
        .groupBy { it["source"].objectValue().text("entry_key") }
    val old = generated(before)
    val next = generated(after)
    val changed = (old.keys + next.keys).filterTo(mutableSetOf()) { old[it] != next[it] }
    if (changed.isEmpty()) return emptyList()
    val book = after.values["spells"].objectValue()
    val grants = book["grants"].arrayValue()
    val retained = grants.filterNot {
        val source = it.objectValue()["source"].objectValue()
        source.text("kind") == "magic_item" && source.text("entry_key") in changed
    }
    return grantPatches(book, grants, JsonArray(retained + next.filterKeys { it in changed }.values.flatten()))
}
