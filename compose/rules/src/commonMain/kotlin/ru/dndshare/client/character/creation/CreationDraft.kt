package ru.dndshare.client.character.creation

import kotlinx.serialization.Serializable
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

val creationStats = listOf("STR", "DEX", "CON", "INT", "WIS", "CHA")
val statTitles = listOf("Сила", "Ловкость", "Телосложение", "Интеллект", "Мудрость", "Харизма")

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class CreationDraft(
    val template: String = "DND5",
    val version: String = "2014",
    val editionId: Long = 0,
    val step: Int = 0,
    val name: String = "",
    val selected: Map<String, Long> = emptyMap(),
    val choices: Map<String, List<String>> = emptyMap(),
    val raceVariant: String = "",
    val method: String = "array",
    val scores: Map<String, Int> = emptyMap(),
    val assignments: Map<String, Int> = emptyMap(),
    val rolls: List<List<Int>> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val priorTotals:List<Int> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val additionalEquipment:List<JsonObject> = emptyList(),
    val backgroundAsi: Map<String, Int> = emptyMap(),
    val media: Map<String, String> = emptyMap(),
    val portraitUpload: JsonObject? = null,
    val iconUploadId: Long? = null,
    val persona: Map<String, String> = emptyMap(),
    val equipmentChoices: JsonObject = JsonObject(emptyMap()),
    val buyEquipment: Boolean = false,
    val wealth: JsonObject? = null,
    val cart: List<JsonObject> = emptyList(),
    val contentSources: JsonObject = buildJsonObject {
        put("mode", "all")
        put("ids", JsonArray(emptyList()))
        put("allowLegacy", false)
    },
)

internal fun CatalogueItem.originVariants(): List<JsonObject> =
    data["variants"].arrayValue().filterIsInstance<JsonObject>()
        .filter { it.text("value").isNotBlank() }.distinctBy { it.text("value") }

/** Shared only by copies with the same immutable catalogue and book selection. */
private class CreationIndex(rows:List<CatalogueItem>,sources:JsonObject) {
    val items=rows.associateBy { it.id }
    val catalogue=rows.filter { !it.hidden && contentSourceEligible(it,sources) }
    val equipmentPool by lazy { EquipmentPool(catalogue) }
    val byType by lazy { catalogue.groupBy { it.typeId } }
}

class CreationContext private constructor(
    val draft: CreationDraft,
    val allItems: List<CatalogueItem>,
    val metadata: HandbookMetadata,
    val rules: JsonObject,
    private val index:CreationIndex,
) {
    constructor(draft:CreationDraft,allItems:List<CatalogueItem>,metadata:HandbookMetadata,rules:JsonObject):
        this(draft,allItems,metadata,rules,CreationIndex(allItems,draft.contentSources))

    fun copy(draft:CreationDraft=this.draft,allItems:List<CatalogueItem> = this.allItems,
        metadata:HandbookMetadata=this.metadata,rules:JsonObject=this.rules):CreationContext {
        val reuse=allItems===this.allItems && draft.contentSources==this.draft.contentSources
        return CreationContext(draft,allItems,metadata,rules,
            if (reuse) index else CreationIndex(allItems,draft.contentSources))
    }

    val catalogue get()=index.catalogue
    val items get()=index.items
    internal val equipmentPool get() = index.equipmentPool

    internal fun availableItem(id: Long?) = items[id]?.takeIf { !it.hidden && contentSourceEligible(it, draft.contentSources) }
    fun item(key: String) = availableItem(draft.selected[key])
    val backgroundGrants by lazy { resolveBackgroundGrants(this) }

    fun picked(key: String): List<String> =
        if (key == "spells")
            (draft.choices["cantrips"].orEmpty() + draft.choices["spells1"].orEmpty()).distinct()
        else draft.choices[key].orEmpty()

    fun selectedItems(key: String) = picked(key).mapNotNull { it.toLongOrNull()?.let(items::get) }
        .filter { !it.hidden && contentSourceEligible(it, draft.contentSources) }

    fun label(type: String, id: Long) =
        metadata.suggests[type]?.firstOrNull { it.id == id }?.value.orEmpty()

    val raceData
        get() = listOfNotNull(item("race"), item("subrace")).map { it.data }

    val startingMagic by lazy { classCasting(item("charClass"), item("subclass"), 1) }
    internal val startingSpellChoices by lazy { spellChoices(index.byType[5L].orEmpty()) }

    val classData
        get() = listOfNotNull(item("charClass"), item("subclass")).map { it.data }

    // A subrace can supply its own list, replacing the parent list as a whole.
    internal val variantOwner by lazy {
        listOfNotNull(item("subrace"),item("race")).firstOrNull { it.originVariants().isNotEmpty() }
    }

    val variants by lazy { variantOwner?.originVariants().orEmpty() }

    val variant get() = variants.firstOrNull { it.text("value") == draft.raceVariant }

    val raceOffers
        get() = raceData + listOfNotNull(variant)

    fun raceChoice(key: String) =
        raceOffers.lastOrNull { it[key] is JsonObject }?.get(key).objectValue()

    fun classChoice(key: String) =
        classData.lastOrNull { it[key] is JsonObject }?.get(key).objectValue()

    fun features(race: Boolean, level: Int = 1): List<CatalogueItem> {
        val fixed = boundFeatures(race, draft.selected[if (race) "race" else "charClass"],
            draft.selected[if (race) "subrace" else "subclass"], level)
        if (race) return fixed
        return (fixed + fixed.flatMap { parent -> selectedItems("selection:" + parent.id) })
            .distinctBy { it.id }
    }

    /** Preview another origin without mutating selections or inheriting a previous branch. */
    fun boundFeatures(race: Boolean, parent: Long?, branch: Long?, level: Int = 1): List<CatalogueItem> =
        index.byType[if (race) 3L else 4L].orEmpty().filter { item ->
            val data = item.data
            if (
                    data["selection_parent_id"] != null &&
                        data["selection_parent_id"] != JsonNull ||
                    data["level"].number(1) > level
            )
                false
            else {
                val ids =
                    data[if (race) "race_ids" else "class_ids"].arrayValue().mapNotNull {
                        it.referenceId()
                    }
                val children =
                    data[if (race) "subrace_ids" else "subclass_ids"].arrayValue().mapNotNull {
                        it.referenceId()
                    }
                parent in ids && (children.isEmpty() || branch in children)
            }
        }

    fun children(key: String): List<CatalogueItem> =
        item(if (key == "subrace") "race" else "charClass")?.let(::branches).orEmpty()

    fun branches(parent: CatalogueItem): List<CatalogueItem> {
        val race = parent.typeId == 8L
        val ids =
            parent.data[if (race) "subraces" else "subclasses"].arrayValue().mapNotNull {
                it.referenceId()
            }
        return index.byType[if (race) 16L else 17L].orEmpty().filter {
            it.id in ids || it.data[if (race) "race" else "class"].referenceId() == parent.id
        }
    }
}

fun CreationDraft.scorePool() = when (method) {
    "array" -> listOf(15, 14, 13, 12, 10, 8)
    "roll" -> rolls.map { it.sortedDescending().take(3).sum() }.ifEmpty { priorTotals }
    else -> emptyList()
}

fun CreationDraft.assignScore(stat: String, index: Int): CreationDraft {
    require(stat in creationStats && index in scorePool().indices)
    val old = assignments[stat]
    val occupied = assignments.entries.find { it.value == index }?.key
    val next = assignments.toMutableMap()
    if (occupied != null) {
        if (old == null) next.remove(occupied) else next[occupied] = old
    }
    next[stat] = index
    return copy(assignments = next)
}

fun creationScores(draft: CreationDraft): Map<String, Int> =
    when (draft.method) {
        "point" -> creationStats.associateWith { draft.scores[it] ?: 8 }
        else -> {
            val pool = draft.scorePool()
            creationStats
                .mapNotNull { stat ->
                    draft.assignments[stat]?.let { pool.getOrNull(it) }?.let { stat to it }
                }
                .toMap()
        }
    }

fun pointBuyRemaining(draft: CreationDraft): Int {
    val cost = mapOf(8 to 0, 9 to 1, 10 to 2, 11 to 3, 12 to 4, 13 to 5, 14 to 7, 15 to 9)
    return 27 - creationStats.sumOf { cost[draft.scores[it] ?: 8] ?: 1000 }
}
