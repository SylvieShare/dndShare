package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Built once per edition and publication selection. Keep source order even
 * when a feature belongs to several owners or a branch is linked both ways. */
internal class OriginIndex(features: List<CatalogueItem>, private val children: List<CatalogueItem>, race: Boolean) {
    private val childKey = if (race) "subraces" else "subclasses"
    private val parentKey = if (race) "race" else "class"
    private data class Grant(val item: CatalogueItem, val level: Int, val branches: Set<Long>)

    private val byOwner = buildMap<Long, MutableList<Grant>> {
        val owners = if (race) "race_ids" else "class_ids"
        val branches = if (race) "subrace_ids" else "subclass_ids"
        for (item in features) {
            val data = item.data
            if (data["selection_parent_id"]?.let { it != JsonNull } == true) continue
            val ids = data[owners].arrayValue().mapNotNull { it.referenceId() }.distinct()
            if (ids.isEmpty()) continue
            val grant = Grant(item, data["level"].number(1),
                data[branches].arrayValue().mapNotNull { it.referenceId() }.toSet())
            for (id in ids) getOrPut(id) { mutableListOf() }.add(grant)
        }
    }

    fun features(parent: Long?, branch: Long?, level: Int): List<CatalogueItem> =
        byOwner[parent].orEmpty().mapNotNull {
            if (it.level <= level && (it.branches.isEmpty() || branch in it.branches)) it.item else null
        }

    fun branches(parent: CatalogueItem): List<CatalogueItem> {
        val ids = parent.data[childKey].arrayValue().mapNotNull { it.referenceId() }.toSet()
        return children.filter { it.id in ids || it.data[parentKey].referenceId() == parent.id }
    }
}
