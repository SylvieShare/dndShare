package ru.dndshare.preview.creation

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*
import kotlin.random.Random

@Composable
internal fun Equipment(ctx: CreationContext, change: (CreationDraft) -> Unit) {
    val plan = remember(ctx) { equipmentPlan(ctx) } ?: return
    val draft = ctx.draft
    val selections = draft.equipmentChoices
    fun set(group: String, value: JsonObject) {
        change(draft.copy(equipmentChoices = JsonObject(selections + (group to value))))
    }
    @Composable fun picks(group: String, choices: List<EquipmentPick>) {
        val entry = selections[group].objectValue()
        val picked = entry["picks"].objectValue()
        for (choice in choices) {
            val current = picked[choice.key].arrayValue().map { it.jsonPrimitive.content }
            repeat(choice.count) { i ->
                ChooseRow(choice.label, choice.options.map { it.id.toString() to it.name }, listOfNotNull(current.getOrNull(i))) { next ->
                    val updated = current.toMutableList()
                    if (i >= updated.size) updated.add(next) else updated[i] = next
                    val values = JsonArray(updated.map { JsonPrimitive(it.toLong()) })
                    set(group, JsonObject(entry + ("picks" to JsonObject(picked + (choice.key to values)))))
                }
            }
        }
    }
    ShareHeading("Снаряжение")
    picks("__fixed", plan.fixedPicks)
    plan.groups.forEach { group ->
        val branch = selections[group.id].objectValue().text("optionId")
        if (group.branches.size > 1) ChooseRow(group.label.ifBlank { "Комплект" },
            group.branches.map { it.id to it.label }, listOf(branch)) { option ->
            set(group.id, buildJsonObject { put("optionId", option) })
        }
        val active = group.branches.singleOrNull() ?: group.branches.find { it.id == branch }
        if (active != null) picks(group.id, active.picks)
    }
    val items = selectedEquipment(ctx).first
    if (items.isNotEmpty()) ShareHint(items.joinToString { it.text("name") })
}

@Composable
internal fun Attributes(context: CreationContext, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    var reroll by remember { mutableStateOf(false) }
    fun roll() = change(draft.copy(rolls = List(6) { List(4) { Random.nextInt(1, 7) } }, assignments = emptyMap()))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("array" to "Набор", "point" to "Покупка", "roll" to "Кубики").forEach { (key, title) ->
            ShareChip(draft.method == key, { change(draft.copy(method = key, assignments = emptyMap())) }) { Text(title) }
        }
    }
    if (draft.method == "roll") {
        ShareSecondaryButton({ if (draft.rolls.isEmpty()) roll() else reroll = true }) {
            Text(if (draft.rolls.isEmpty()) "Бросить 4к6 для каждой" else "Перебросить")
        }
        if (reroll) ShareDialog(
            onDismissRequest = { reroll = false }, title = { Text("Перебросить характеристики?") },
            text = { Text("Текущие результаты и назначения будут сброшены.") },
            confirmButton = { ShareButton({ reroll = false; roll() }) { Text("Перебросить") } },
            dismissButton = { ShareTextButton({ reroll = false }) { Text("Отмена") } },
        )
        for (dice in draft.rolls) ShareValueRow(dice.joinToString(" · "), dice.sortedDescending().take(3).sum().toString())
    }
    if (draft.method == "array") ShareSecondaryButton({
        val primary = context.item("charClass")?.data?.get("primary_abilities").arrayValue()
            .mapNotNull { creationStats.getOrNull(it.number() - 1) }
        val ordered = (primary + listOf("CON", "DEX", "WIS", "STR", "INT", "CHA")).distinct()
        change(draft.copy(assignments = ordered.withIndex().associate { it.value to it.index }))
    }) { Text("Быстрая сборка") }
    if (draft.method == "point") ShareHint("Осталось очков · " + pointBuyRemaining(draft))
    val allowed = context.backgroundAbilityOptions()
    if (draft.version == "2024") ShareHint("Бонусы предыстории · +2 и +1 или три раза по +1")
    val pool = if (draft.method == "array") listOf(15, 14, 13, 12, 10, 8)
        else draft.rolls.map { it.sortedDescending().take(3).sum() }
    creationStats.forEachIndexed { index, stat ->
        val name = statTitles[index]
        if (draft.method == "point") {
            val score = draft.scores[stat] ?: 8
            Counter(name, score, 8..15) { change(draft.copy(scores = draft.scores + (stat to it))) }
        } else {
            val taken = (draft.assignments - stat).values
            ChooseRow(name, pool.mapIndexedNotNull { i, n -> if (i in taken) null else i.toString() to n.toString() },
                listOfNotNull(draft.assignments[stat]?.toString())) { indexText ->
                change(draft.copy(assignments = draft.assignments + (stat to indexText.toInt())))
            }
        }
        if (draft.version == "2024" && stat in allowed) Counter("Бонус · $name", draft.backgroundAsi[stat] ?: 0,
            0..(3 - (draft.backgroundAsi - stat).values.sum()).coerceIn(0, 2)) {
            change(draft.copy(backgroundAsi = draft.backgroundAsi + (stat to it)))
        }
    }
}
