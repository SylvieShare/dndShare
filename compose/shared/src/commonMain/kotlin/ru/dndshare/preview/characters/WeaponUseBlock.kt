package ru.dndshare.preview.characters

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

import ru.dndshare.client.character.creation.statTitles

@Composable
private fun StepRequirements(step: JsonObject, rule: JsonObject) {
    val notes = step["requirements"].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    val lines = buildList {
        addAll(notes)
        val area = step["area"].objectValue()
        if (area.text("shape") == "line") {
            val length = area["length_ft"].number(rule["range_ft"].number())
            val width = area["width_ft"].number()
            add("Линия " + length + (if (width > 0) " × $width" else "") + " фт")
        }
        val save = step["save"].objectValue()
        if (save.isNotEmpty()) {
            val stat = statTitles.getOrNull(save["ability"].number() - 1).orEmpty()
            val half = if (save["half"] == JsonPrimitive(true)) " · половина при успехе" else ""
            add("Спасбросок · $stat · Сл " + save["dc"].number() + half)
        }
        if (step.text("kind") == "weapon_damage" && notes.isEmpty()) add("При попадании по цели")
        if (step.text("condition").isNotBlank()) add(step.text("condition"))
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (line in lines.distinct()) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("•", color = Share.colors.highlight, lineHeight = 17.sp)
            Text(line, color = Share.colors.secondary, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
internal fun WeaponUseBlock(
    editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout,
    use: WeaponUseRule, pools: List<ResourceControl>,
) {
    val rule = use.rule
    val uid = view.entry.text("uid")
    val key = rule.text("key")
    val title = rule.text("title")
    val eventId = rule.text("id").takeIf { rule.text("status") == "active" }.orEmpty()
    val started = eventId.isNotBlank()
    val steps = rule["steps"].arrayValue().filterIsInstance<JsonObject>()
    val cost = rule["resource_cost"].number()
    val allowed = editor.enabled && use.error == null
    var selected by remember(key, eventId) { mutableStateOf<JsonObject?>(null) }
    var finish by remember(eventId) { mutableStateOf(false) }
    for (step in steps.filter { it.text("kind") == "damage" }) {
        val pending = !started || step.text("status") == "pending"
        val expression = step.text("expression").ifBlank { step["dice_count"].number(1).toString() + step.text("dice") }
        val type = derived.metadata.suggests["12"]?.find { it.id == step["damage_type"].referenceId() }
        val color = colorFromHex(type?.color.orEmpty(), Share.colors.info)
        Row(Modifier.padding(top = 6.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(Share.colors.raised).clickable(enabled = allowed && pending) { selected = step }
            .padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(Res.drawable.lucide_sparkles), null, Modifier.size(30.dp), tint = Share.colors.secondary)
                Text("Урон", fontSize = 11.sp, color = Share.colors.secondary)
            }
            VerticalDivider(Modifier.height(48.dp), color = Share.colors.outline)
            Column(Modifier.weight(1f)) {
                Text(step.text("title"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                WeaponFormula(listOf(FormulaSource(
                    if (pending) title else "Выпало · " + step["result"].objectValue().text("total"), expression,
                )), color, type?.value.orEmpty(), type?.color.orEmpty())
            }
        }
    }
    val summary = buildList {
        if (started) add("Применение начато")
        if (cost > 0) add("Расход · $cost")
        val range = rule["range_ft"].number()
        if (range > 0) add("До $range фт")
    }.joinToString(" · ").ifBlank { "Особое применение" }
    WeaponMechanic(editor, derived, summary,
        title, Res.drawable.lucide_zap, pools, expanded = started) {
        val range = rule["range_ft"].number()
        val info = listOfNotNull("До $range фт".takeIf { range > 0 },
            (if (started) "Потрачено · $cost" else "Расход при первом броске · $cost").takeIf { cost > 0 })
        if (info.isNotEmpty()) ShareHint(info.joinToString(" · "))
        use.error?.let { ShareHint(it) }
        if (!started && editor.owner) {
            val attack = remember(derived, key) {
                runCatching { weaponAttackRequest(editor.sheet, uid, WeaponRollOptions(useKey = key),
                    derived.items, derived.metadata) }.getOrNull()
            }
            ShareSecondaryButton({ attack?.let { editor.rolls.prompt(it) } },
                enabled = allowed && attack != null) { Text("Бросить атаку") }
        }
        val attackResult = rule["attack_result"].objectValue()
        if (attackResult.isNotEmpty()) ShareValueRow("Атака", attackResult.text("total"))
        for (step in steps) {
            val hit = step.text("kind") == "weapon_damage"
            val pending = !started || step.text("status") == "pending"
            val expressionKey = if (step["critical"] == JsonPrimitive(true)) "critical_expression" else "expression"
            val type = derived.metadata.suggests["12"]?.find { it.id == step["damage_type"].referenceId() }
            val sourcesKey = if (step["critical"] == JsonPrimitive(true)) "critical_sources" else "sources"
            val sources = step[sourcesKey].arrayValue().map { it.objectValue().text("expression") }
            val formula = sources.takeIf { it.isNotEmpty() }?.joinToString("+")?.replace("+-", "-")
                ?: step.text(expressionKey).ifBlank {
                    val extra = SheetDamageTerm(step["dice_count"].number(1).toString() + step.text("dice"),
                        type?.value.orEmpty(), type?.color.orEmpty())
                    ((if (hit) view.baseTerms(false, false) else emptyList()) + extra).typedFormula()
                }
            HorizontalDivider(color = Share.colors.border)
            Text(step.text("title"), fontWeight = FontWeight.SemiBold)
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { DiceExpression(formula, Share.colors.info) }
            StepRequirements(step, rule)
            if (!pending) {
                if (step.text("status") == "missed") ShareHint("Промах")
                else {
                    val result = step["result"].objectValue()
                    RolledDice(result["parts"].arrayValue().filterIsInstance<JsonObject>())
                    val half = step["half_result"]?.let { " · при успехе " + it.number() }.orEmpty()
                    Text("Выпало " + result.text("total") + half, color = Share.colors.highlight,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            } else if (editor.owner) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShareSecondaryButton({ selected = step }, enabled = allowed) {
                        Text(if (hit) "Попадание" else "Бросить урон")
                    }
                    if (started && hit) ShareTextButton({
                        editor.edit {
                            listOf(weaponUsePatch(editor.sheet, uid,
                                completeWeaponUseStep(rule, step.text("key"), null, false)))
                        }
                    }, enabled = allowed) { Text("Промах") }
                }
            }
        }
        if (started && editor.owner) {
            ShareTextButton({ finish = true }, enabled = editor.enabled) { Text("Завершить применение") }
        }
    }
    if (finish) ShareDialog(onDismissRequest = { finish = false },
        title = { ShareHeading("Завершить применение?") },
        text = { Text("Оставшиеся шаги будут закрыты. Потраченные заряды не восстановятся.") },
        confirmButton = { ShareButton({ editor.checked({ finish = false }) {
            listOf(editor.sheet.finishWeaponUse(uid, eventId))
        } }, enabled = editor.enabled) { Text("Завершить") } },
        dismissButton = { ShareTextButton({ finish = false }) { Text("Отмена") } })
    selected?.let { step ->
        val stepKey = step.text("key")
        if (step.text("kind") == "weapon_damage") {
            val options = WeaponRollOptions(useKey = if (started) "" else key, useEventId = eventId, hitStep = stepKey,
                critical = rule["critical"] == JsonPrimitive(true))
            AttackOptions(editor, derived, view, true, close = { selected = null }, canRoll = allowed, initial = options)
        } else {
            val plan = remember(derived, stepKey, eventId) {
                runCatching { derived.weaponStepPlan(uid, key, stepKey, eventId) }
            }
            val prepared = plan.getOrNull()
            FormDialog(onDismissRequest = { selected = null }, scrollable = true,
                title = { ShareHeading(step.text("title")) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (prepared != null) {
                        DiceExpression(prepared.request.formula.orEmpty(), Share.colors.info)
                        StepRequirements(prepared.step, prepared.event)
                        if (prepared.cost > 0) ShareHint("Будет потрачено · " + prepared.cost)
                    } else ShareHint(plan.exceptionOrNull()?.message ?: "Шаг недоступен")
                } },
                confirmButton = { ShareButton({
                    if (prepared != null) {
                        val result = rollSheet(prepared.request, derived)
                        editor.checked({
                            selected = null
                            editor.rolls.result = formulaCard(prepared.request, result)
                        }) { prepared.resolve(editor.sheet, result) }
                    }
                }, enabled = allowed && prepared != null) { Text("Бросить") } },
                dismissButton = { ShareTextButton({ selected = null }) { Text("Отмена") } })
        }
    }
}

@Composable
internal fun WeaponTarget(editor: SheetEditor, derived: DndDerivedValues, target: SelectedWeaponTarget) {
    val state = target.state
    val status = state.text("status")
    var name by remember(target.uid) { mutableStateOf("") }
    fun commit(op: String, selected: Boolean = false) {
        editor.edit { selectedTargetPatch(editor.sheet, derived.items, target.uid, op, buildJsonObject {
            put("id", state.text("id"))
            put("name", name)
            put("selected", selected)
        }) }
    }
    WeaponMechanic(editor, derived, "Выбранная цель", target.rule.text("title"), Res.drawable.lucide_crosshair) {
        for (field in listOf("description", "condition")) {
            target.rule.text(field).takeIf(String::isNotBlank)?.let { RichDescription(it) }
        }
        val damage = target.rule["damage"].objectValue()
        if (damage.text("dice").isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareHint("При попадании")
                val type = derived.metadata.suggests["12"]?.find { it.id == damage["damage_type"].referenceId() }
                val term = SheetDamageTerm(damage["dice_count"].number(1).toString() + damage.text("dice"),
                    type?.value.orEmpty(), type?.color.orEmpty())
                DiceExpression(term.typedExpression(), Share.colors.warning)
            }
        }
        if (target.rule["attack_advantage"] == JsonPrimitive(true)) ShareHint("Преимущество против цели")
        if (target.penaltyActive && target.rule["other_weapons_disadvantage"] == JsonPrimitive(true))
            ShareHint("Помеха при атаках другим оружием")
        if (target.available) {
            if (editor.owner) {
                ShareLabeledField(name, { name = it.take(120) }, "Имя цели", Modifier.fillMaxWidth())
                ShareButton({ commit("declare") }, enabled = editor.enabled && target.active && name.isNotBlank()) {
                    Text("Назначить цель")
                }
            } else ShareHint("Цель не назначена")
        } else {
            Text(state.text("name"), fontWeight = FontWeight.Bold)
            ShareHint((if (status == "defeated") "До новой цели" else "Осталось рассветов") + " · " + state["dawns_left"].number())
            if (status == "active" && editor.owner) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Атакую эту цель", Modifier.weight(1f))
                    ShareSwitch(state["selected"] == JsonPrimitive(true), { commit("select", it) }, enabled = editor.enabled && target.active)
                }
                ShareSecondaryButton({ commit("defeat") }, enabled = editor.enabled) { Text("Цель побеждена") }
            }
            if (editor.owner) {
                var confirm by remember(state) { mutableStateOf(false) }
                ShareTextButton({ if (confirm) commit("correct") else confirm = true }, enabled = editor.enabled) {
                    Text(if (confirm) "Подтвердить сброс" else "Исправить выбор")
                }
            }
        }
    }
}
