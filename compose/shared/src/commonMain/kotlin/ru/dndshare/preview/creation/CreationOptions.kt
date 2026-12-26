package ru.dndshare.preview.creation

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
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
    val (items, gold) = selectedEquipment(ctx)
    EquipmentSummary(ctx, items, gold)
}

@Composable
internal fun EquipmentSummary(ctx: CreationContext, items: List<JsonObject>, gold: Int) {
    if (items.isEmpty() && gold <= 0) return
    WizardPanel("Стартовый комплект") {
        for (row in items) {
            val item = ctx.items[row["item_id"].referenceId()]
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                if (item?.iconImageUrl != null) Artwork(item.iconImageUrl, item.name, Modifier.size(32.dp), handbook = true, fit = true)
                Text(item?.name ?: row.text("name"), Modifier.weight(1f), fontSize = 14.sp)
                Text("× " + row["count"].number(1), color = Share.colors.secondary)
            }
        }
        if (gold > 0) ShareValueRow("Золото", "$gold зм")
    }
}

@Composable
internal fun Attributes(context: CreationContext, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    val primary = context.item("charClass")?.data?.get("primary_abilities").arrayValue()
        .mapNotNull { creationStats.getOrNull(it.number() - 1) }
    var spinning by remember { mutableStateOf(false) }
    var reroll by remember { mutableStateOf(false) }
    fun roll() {
        spinning = true
        change(draft.copy(rolls = List(6) { List(4) { Random.nextInt(1, 7) } }, assignments = emptyMap()))
    }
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
        var frame by remember { mutableIntStateOf(0) }
        LaunchedEffect(draft.rolls) {
            if (spinning) {
                repeat(12) { frame = it; delay(65) }
                spinning = false
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((series, dice) in draft.rolls.withIndex()) {
                val moving = spinning && frame < series + 7
                val dropped = dice.indexOf(dice.minOrNull() ?: 0)
                Row(Modifier.width(162.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(if (moving) "…" else dice.sortedDescending().take(3).sum().toString(),
                        Modifier.width(28.dp), fontWeight = FontWeight.Bold)
                    dice.forEachIndexed { index, value ->
                        val face = if (moving) (value + frame + index) % 6 + 1 else value
                        SystemDie(6, 28.dp, face, modifier = Modifier.alpha(if (!moving && index == dropped) .3f else 1f))
                    }
                }
            }
        }
    }
    if (draft.method == "array") ShareSecondaryButton({
        val ordered = (primary + listOf("CON", "DEX", "WIS", "STR", "INT", "CHA")).distinct()
        change(draft.copy(assignments = ordered.withIndex().associate { it.value to it.index }))
    }) { Text("Быстрая сборка") }
    if (draft.method == "point") ShareHint("Осталось очков · " + pointBuyRemaining(draft))
    val allowed = context.backgroundAbilityOptions()
    if (draft.version == "2024") ShareHint("Бонусы предыстории · +2 и +1 или три раза по +1")
    val pool = draft.scorePool()
    val base = creationScores(draft)
    val preview = remember(context) { creationEvaluation(context) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / 292).toInt().coerceIn(1, 3)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (line in creationStats.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (stat in line) key(stat) {
                    val index = creationStats.indexOf(stat)
                    val meta = context.metadata.suggests["16"]?.find { it.id == index + 1L }
                    val tint = colorFromHex(meta?.color.orEmpty(), Share.colors.highlight)
                    val score = base[stat]?.let { preview.statScore(stat) }
                    ShareTile(Modifier.weight(1f), padding = PaddingValues(13.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            if (meta?.iconImageUrl != null) Artwork(meta.iconImageUrl, statTitles[index], Modifier.size(32.dp), handbook = true, fit = true)
                            Text(statTitles[index], Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            if (stat in primary) Text("★ Ключевая", color = Share.colors.warning, fontSize = 12.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(score?.toString() ?: "?", fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, color = tint)
                            Text(score?.let { signed(abilityModifier(it)) } ?: "—", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            if (score != null && score != base[stat]) ShareHint("Бонус " + signed(score - base.getValue(stat)))
                        }
                        if (draft.method == "point") {
                            val value = base.getValue(stat)
                            val next = draft.copy(scores = draft.scores + (stat to (value + 1)))
                            val max = if (value < 15 && pointBuyRemaining(next) >= 0) value + 1 else value
                            Counter("База", value, 8..max) { change(draft.copy(scores = draft.scores + (stat to it))) }
                        } else if (pool.isNotEmpty()) {
                            ChooseRow("База", pool.mapIndexed { i, n ->
                                val other = draft.assignments.entries.find { it.value == i && it.key != stat }
                                i.toString() to (n.toString() + (other?.let { " · " + it.key } ?: ""))
                            }, listOfNotNull(draft.assignments[stat]?.toString())) { change(draft.assignScore(stat, it.toInt())) }
                        }
                        if (draft.version == "2024" && stat in allowed) Counter("Предыстория", draft.backgroundAsi[stat] ?: 0,
                            0..(3 - (draft.backgroundAsi - stat).values.sum()).coerceIn(0, 2)) {
                            change(draft.copy(backgroundAsi = draft.backgroundAsi + (stat to it)))
                        }
                    }
                }
            }
        }
    }
}
