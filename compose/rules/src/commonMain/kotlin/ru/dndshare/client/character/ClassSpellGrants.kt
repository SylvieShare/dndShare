package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.creation.itemChoices

/** Vue uses an unqualified id for a single question and id:key for multiple questions.
 * Preserve selections owned by other levels when applying a partial update. */
internal fun MutableMap<String, JsonElement>.indexFeatureChoices(
    item: CatalogueItem, choices: JsonObject,
) {
    val definitions = itemChoices(item)
    for (definition in definitions) {
        val key = definition.text("key")
        val selected = choices[key].arrayValue()
        if (selected.isEmpty()) continue
        val index = if (definitions.size == 1) item.id.toString() else item.id.toString() + ":" + key
        this[index] = JsonArray(selected)
    }
}

internal fun JsonObject.featureChoiceLabels(): Set<String> =
    this["feature_choices"].objectValue().values.flatMap { it.arrayValue() }
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()

/** One eligibility rule for a class card, the initial spellbook and later levels. */
internal fun JsonObject.grantedSpellIds(
    level:Int,choices:Set<String>,exact:Boolean=false,newOptions:Set<String> = emptySet(),
):List<Long> =
    this["granted_spells"].arrayValue().mapNotNull { raw ->
        val row = raw.objectValue()
        val option = row.text("option")
        val at=row["level"].number(1)
        if (at>level || (exact && at!=level && option !in newOptions) ||
            (option.isNotBlank() && option !in choices)) null
        else row["spell"].referenceId()
    }.distinct()

internal fun classSpellGrant(source: CatalogueItem, spellId: Long, tabKey: String?): JsonObject =
    buildJsonObject {
        put("key", "class:" + source.id + ":spell:" + spellId)
        put("id", spellId)
        if (tabKey != null) put("tab_key", tabKey)
        putJsonObject("source") {
            put("kind", "class")
            put("item_id", source.id)
            put("label", source.name)
        }
    }
