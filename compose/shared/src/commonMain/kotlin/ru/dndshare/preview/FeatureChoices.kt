package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import ru.dndshare.resources.*

@Composable
internal fun FeatureChoices(
    feature: CatalogueItem, chosen: JsonObject, items: Map<Long,CatalogueItem>,
    metadata: HandbookMetadata, sheet:CharacterSheet?=null,
    references: Map<Long,CatalogueItem> = items, update: (JsonObject) -> Unit,
) {
    fun select(key: String, selected: List<String>, count: Int, id: String, numeric: Boolean) {
        val keys = when {
            id in selected -> selected - id
            count == 1 -> listOf(id)
            selected.size >= count -> return
            else -> selected + id
        }
        val entries = JsonArray(keys.map { keyValue ->
            val n = keyValue.toLongOrNull()
            if (numeric && n != null) JsonPrimitive(n) else JsonPrimitive(keyValue)
        })
        val next = changeCharacterChoice(feature, chosen, key, entries)
        update(next)
    }
    for (choice in itemChoices(feature)) {
        val key = choice.text("key")
        val count = choice["count"].number(1).coerceAtLeast(1)
        val values = chosen[key].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val unavailable=if (sheet==null) emptySet() else occupiedCharacterChoices(feature,choice,sheet)
        val candidates = if (choice.text("source") == "item" && references !== items)
            items + values.mapNotNull { references[it.toLongOrNull()] }.associateBy { it.id }
        else items
        val rows = characterChoiceOptions(choice, chosen, candidates, metadata)
            .filter { it.first in values || (it.first !in unavailable && (count == 1 || values.size < count)) }
        val label = choice.text("label").ifBlank { "Выбор" }
        for (id in values.filter { value -> rows.none { it.first == value } }) {
            ShareTextButton({ select(key, values, count, id, choice.text("source") in setOf("item", "suggest")) }) {
                Text("Убрать недоступный выбор · " + (references[id.toLongOrNull()]?.name ?: id))
            }
        }
        if (rows.isEmpty()) ShareHint("$label · нет доступных вариантов")
        else ChooseRow("$label · ${values.size}/$count", rows, values) {
            select(key, values, count, it, choice.text("source") in setOf("item", "suggest"))
        }
    }
    val bonus = feature.data["asi_choice"].objectValue()
    if (bonus.isNotEmpty()) {
        val key = bonus.text("choice_key").ifBlank { "ability" }
        val count = bonus["count"].number(1)
        val ids = chosen[key].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        ChooseRow("Характеристика · " + count, statTitles.mapIndexed { index, name ->
            (index + 1).toString() to name
        }, ids) { select(key, ids, count, it, true) }
    }
}
