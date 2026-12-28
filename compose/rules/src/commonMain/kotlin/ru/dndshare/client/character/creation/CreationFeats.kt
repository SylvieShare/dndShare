package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class CreationFeatSelection(
    val item: CatalogueItem,
    val prefix: String,
    val uid: String,
    val choices: JsonObject,
    val origin: Boolean,
)

fun creationChoiceSelections(context: CreationContext, prefix: String): JsonObject =
    JsonObject(
        context.draft.choices
            .filterKeys { it.startsWith(prefix + "|") }
            .mapKeys { it.key.removePrefix(prefix + "|") }
            .mapValues { (_, values) ->
                JsonArray(
                    values.map { it.toLongOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(it) }
                )
            }
    )

internal val CreationContext.fixedOriginId: Long?
    get() = if (draft.version == "2024") item("background")?.data?.get("origin_feat_id").referenceId() else null

val CreationContext.originFeat: CatalogueItem?
    get() {
        if (draft.version != "2024") return null
        val id = fixedOriginId ?: picked("originFeat").singleOrNull()?.toLongOrNull()
        return availableItem(id)?.takeIf { it.typeId == 7L }
    }

fun creationFeatSelections(
    context: CreationContext,
    stableIds: Boolean = false,
): List<CreationFeatSelection> {
    val race = context.selectedItems("feats").filter { it.typeId == 7L }
    val origin = context.originFeat
    fun entry(item: CatalogueItem, background: Boolean, index: Int): CreationFeatSelection {
        val prefix = if (background) "origin:" + item.id else item.id.toString()
        val uid =
            if (item.data["repeatable"] == JsonPrimitive(true)) {
                if (stableIds) "preview-feat:" + prefix + ":" + index
                else kotlin.uuid.Uuid.random().toString()
            } else item.id.toString()
        return CreationFeatSelection(
            item,
            prefix,
            uid,
            creationChoiceSelections(context, prefix),
            background,
        )
    }
    return race.mapIndexed { index, item -> entry(item, false, index) } +
        listOfNotNull(
            origin
                ?.takeIf { item ->
                    item.data["repeatable"] == JsonPrimitive(true) || race.none { it.id == item.id }
                }
                ?.let { entry(it, true, race.size) }
        )
}

internal fun creationFeatEntry(
    selection: CreationFeatSelection,
    values: Map<String, JsonElement>,
): JsonObject {
    val item = selection.item
    val sheet = CharacterSheet("DND5", 0, buildJsonObject { put("values", JsonObject(values)) }, 0)
    val maximum = resourceMaximum(item.data, item, JsonObject(emptyMap()), sheet)
    return buildJsonObject {
        put("id", item.id)
        put("count", maximum ?: 0)
        if (maximum != null || item.data["use_resources"].arrayValue().isNotEmpty())
            put("resource_version", 1)
        if (item.data["manual_size"] == JsonPrimitive(true)) put("max_use", maximum ?: 0)
        if (item.data["repeatable"] == JsonPrimitive(true)) put("uid", selection.uid)
        if (selection.choices.isNotEmpty()) put("choices", selection.choices)
    }
}
