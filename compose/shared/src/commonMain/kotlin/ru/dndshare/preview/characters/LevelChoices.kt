package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun toggleSelection(values: List<Long>, id: Long, limit: Int): List<Long> = when {
    id in values -> values - id
    limit == 1 -> listOf(id)
    values.size >= limit -> values
    else -> values + id
}

private fun nested(plan: LevelAdvancement, group: String, key: Long, value: JsonElement) =
    JsonObject(plan.input[group].objectValue() + (key.toString() to value))

@Composable
internal fun LevelFeatures(plan: LevelAdvancement, set: (String, JsonElement) -> Unit) {
    val evaluated = remember(plan) { runCatching { advancementPreview(plan) }.getOrNull() }
    val parents = remember(plan) {
        (ownedFeatures(plan.sheet, plan.items).map { it.item } + plan.newFeatures)
            .distinctBy { it.id }.filter { it.data["ability_selection"] is JsonObject }
    }
    val additions = plan.newFeatures + parents.flatMap { plan.selected(it) } +
        listOfNotNull(plan.feat.takeIf { plan.hasAsi && plan.input.text("asiMode") == "feat" })
    if (additions.isNotEmpty() || parents.isNotEmpty()) ShareHeading("Способности и черты")
    for (parent in parents) {
        if (evaluated == null) {
            ShareHint("Завершите выбор класса и подкласса, чтобы увидеть наборы способностей.")
            continue
        }
        val count = abilitySelectionCount(parent, evaluated)
        val chosen = plan.selected(parent).map { it.id }
        if (count < 1 && chosen.isEmpty()) continue
        val options = plan.items.values.filter {
            it.id in chosen || (it.data["selection_parent_id"].referenceId() == parent.id &&
                selectedAbilityEligibility(it, parent, evaluated).isEmpty())
        }
        ChooseRow(parent.name + " · ${chosen.size}/$count",
            options.filter { count == 1 || chosen.size < count || it.id in chosen }.map { it.id.toString() to it.name },
            chosen.map(Long::toString)) { id ->
            val selected = toggleSelection(chosen, id.toLong(), count)
            set("selections", nested(plan, "selections", parent.id, JsonArray(selected.map(::JsonPrimitive))))
        }
    }
    for (feature in additions.distinctBy { it.id }) {
        var description by remember(feature.id) { mutableStateOf(false) }
        val text = feature.data.text("desc").ifBlank { feature.data.text("description") }
        ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised) {
            Row {
                Text(feature.name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                if (text.isNotBlank()) ShareTextButton({ description = !description }) {
                    Text(if (description) "Свернуть" else "Подробнее")
                }
            }
            if (description) RichDescription(text)
            FeatureChoices(feature,plan.choices(feature),plan.items,plan.metadata,plan.sheet.takeIf { feature.typeId==7L }) { next ->
                set("choices", nested(plan, "choices", feature.id, next))
            }
        }
    }
}

@Composable
internal fun LevelSpells(plan: LevelAdvancement, set: (String, JsonElement) -> Unit) {
    val selection = remember(plan) { AdvancementSpellSelection(plan) }
    val rules = selection.rules ?: return
    ShareHeading("Магия")
    ShareHint("Доступный круг · " + selection.maxCircle)
    val ids = selection.selected
    val entries = remember(selection) {
        plan.items.values.asSequence().filter { it.typeId == 5L }
            .filter { it.id in ids || selection.eligibility(it).isEmpty() }
            .sortedWith(compareBy<CatalogueItem> { selection.circle(it.id) }.thenBy { it.name }).toList()
    }
    fun toggle(id: Long) {
        val next = toggleSelection(ids, id, Int.MAX_VALUE)
        set("spells", JsonArray(next.map(::JsonPrimitive)))
    }
    for (cantrips in listOf(true, false)) {
        val label = if (cantrips) "Заговоры" else "Заклинания"
        val known = ids.filter { (selection.circle(it) == 0) == cantrips }
        val limit = if (cantrips) rules.cantrips else rules.spells
        val options = entries.filter { (selection.circle(it.id) == 0) == cantrips }
            .map { it.id.toString() to (if (cantrips) it.name else selection.circle(it.id).toString() + " · " + it.name) }
        if (options.isNotEmpty()) ChooseRow(label + " · " + known.size + (limit?.let { "/$it" } ?: ""),
            options, known.map(Long::toString)) { toggle(it.toLong()) }
    }
    for (id in ids) {
        val spell = plan.items[id]
        ShareValueRow(spell?.name ?: "Заклинание №$id", "Убрать", filled = true, onClick = { toggle(id) })
    }
    for (failure in selection.errors()) Text(failure, color = Share.colors.warning)
}


@Composable
internal fun FeatureChoices(
    feature: CatalogueItem, chosen: JsonObject, items: Map<Long,CatalogueItem>,
    metadata: HandbookMetadata, sheet:CharacterSheet?=null, update: (JsonObject) -> Unit,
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
        val rows = characterChoiceOptions(choice, chosen, items, metadata)
            .filter { it.first in values || (it.first !in unavailable && (count == 1 || values.size < count)) }
        val label = choice.text("label").ifBlank { "Выбор" }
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
