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
import ru.dndshare.data.*
import ru.dndshare.resources.Res
import ru.sylvieshare.ui.*
import kotlin.random.Random
import kotlin.uuid.Uuid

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

private fun instantiate(value: JsonElement): JsonElement = when (value) {
    is JsonObject -> JsonObject(value.mapValues { (key, v) ->
        if (key == "uid") JsonPrimitive(Uuid.random().toString()) else instantiate(v)
    })
    is JsonArray -> JsonArray(value.map(::instantiate))
    else -> value
}

@Composable
internal fun RedCreator(template: CharacterTemplate, context: GameContext) {
    val nav = LocalNav.current
    val space = LocalSpace.current
    val action = rememberAction()
    val red = rememberRequest(Unit) { WireJson.parseToJsonElement(Res.readBytes("files/red.json").decodeToString()).jsonObject }
    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("solo") }
    var roll by remember { mutableIntStateOf(1) }
    Loaded(red) { source ->
        val roles = source["templates"].arrayValue().map { it.jsonObject }
        val entry = roles.first { it.text("key") == role }
        val stats = entry["tables"].arrayValue()[roll - 1].jsonObject
        Page {
            ShareHeading("Cyberpunk RED · Уличная крыса")
            ShareField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Псевдоним") })
            ChooseRow("Роль", roles.map { it.text("key") to it.text("name") }, listOf(role)) { role = it }
            ShareSecondaryButton({ roll = Random.nextInt(1, 11) }) { Text("Перебросить характеристики · $roll") }
            source["stats"].arrayValue().forEach { row ->
                ShareValueRow(row.jsonObject.text("name"), stats.text(row.jsonObject.text("key")))
            }
            ShareHint("Будет создан неполный лист. Снаряжение и дополнительные выборы роли нужно заполнить отдельно.")
            Feedback(action)
            ShareButton({
                if (space.user == null) nav.login() else action.run {
                    val doc = instantiate(entry.getValue("doc")).jsonObject
                    val values = doc.getValue("values").jsonObject
                    val next = values.toMutableMap()
                    next["identity"] = JsonObject(values["identity"].objectValue() + ("handle" to JsonPrimitive(name.trim())))
                    next["stats"] = stats
                    next["creation"] = JsonObject(values["creation"].objectValue() + ("statRolls" to JsonArray(listOf(JsonPrimitive(roll)))))
                    val hp = 10 + 5 * ((stats["BODY"].number() + stats["WILL"].number() + 1) / 2)
                    for ((key, amount) in mapOf("luck" to stats["LUCK"].number(), "humanity" to stats["EMP"].number() * 10, "health" to hp)) {
                        next[key] = JsonObject(values[key].objectValue() + ("current" to JsonPrimitive(amount)))
                    }
                    val uuid = space.characters.create(template.id, context.sourceVersionId, JsonObject(doc + ("values" to JsonObject(next))))
                    nav.go("/char/$uuid")
                }
            }, enabled = name.isNotBlank(), busy = action.busy) { Text(if (space.user == null) "Войти" else "Создать неполный лист") }
        }
    }
}
