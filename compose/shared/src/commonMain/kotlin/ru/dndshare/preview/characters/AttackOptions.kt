package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.resources.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun AttackOptions(
    editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout, damage: Boolean, close: () -> Unit,
    canRoll: Boolean = true, feedback: @Composable () -> Unit = {},
    submit: ((SheetRollRequest) -> Unit)? = null, initial: WeaponRollOptions = WeaponRollOptions(),
) {
    val entry = view.entry
    val uid = entry.text("uid")
    val sheet = editor.sheet
    val actions = remember(derived,entry) { weaponDamageActions(sheet,entry,derived.items,derived.metadata) }
    var options by remember(uid, initial) {
        val selected = actions.filter { it["target_choice"].objectValue()["selected"] == JsonPrimitive(true) }
            .map { it.text("key") }
        mutableStateOf(if (damage) initial.copy(actionKeys = (initial.actionKeys + selected).distinct()) else initial)
    }
    var error by remember { mutableStateOf<String?>(null) }
    val uses = remember(derived, uid) { weaponUseRules(sheet, uid, derived.items) }
    val special = uses.find { it.rule.text("key") == options.useKey }
    val throwing = special?.rule?.let { it.text("attack_mode") == "thrown" }
        ?: selectedWeaponDamageRules(actions,options.actionKeys).any { it.text("attack_mode") == "thrown" }
    val second = twoWeaponAbilityModifier(sheet,view,derived.items,derived.metadata,throwing)
    val details = remember(derived,options) {
        runCatching { weaponDamagePlan(sheet,uid,options,derived.items,derived.metadata) }
    }
    val plan = details.getOrNull()
    val attack = remember(derived,options) {
        runCatching { weaponAttackRequest(sheet,uid,options,derived.items,derived.metadata) }.getOrNull()
    }
    val visible = actions.filter { rule ->
        val changesAttack = rule.text("attack_mode").isNotBlank()
        val required = rule.text("requires_damage_key")
        (damage || changesAttack) &&
            (!changesAttack || plan?.hit == null && special == null) &&
            (required.isBlank() || required in options.actionKeys)
    }
    fun toggle(rule: JsonObject) {
        val key = rule.text("key")
        val selected = key in options.actionKeys
        val keys = if (selected) options.actionKeys - key else options.actionKeys + key
        val thrown = rule.text("attack_mode") == "thrown"
        options = options.copy(
            actionKeys = selectedWeaponDamageRules(actions, keys).map { it.text("key") },
            amounts = if (selected) options.amounts - key else options.amounts + (key to 1),
            bonusAction = options.bonusAction && !thrown,
            twoHanded = options.twoHanded && !thrown,
        )
    }
    val actionButtons: @Composable FlowRowScope.() -> Unit = {
        if (!damage && editor.owner) for (choice in uses) {
            val rule = choice.rule
            val key = rule.text("key")
            val selected = key == options.useKey
            RollOption(rule.text("title"), selected, Res.drawable.lucide_zap, choice.error == null || selected) {
                options = options.copy(useKey = if (selected) "" else key, actionKeys = emptyList(), amounts = emptyMap())
            }
        }
        for (rule in visible) {
            val key = rule.text("key")
            val label = rule.text("label").ifBlank { rule.text("source_label") }.ifBlank { "Дополнительный эффект" }
            val icon = when {
                rule.text("attack_mode") == "thrown" -> Res.drawable.lucide_crosshair
                label.equals("Скрытая атака", ignoreCase = true) ||
                    key.substringAfterLast(':') in setOf("sneak", "sneak_attack") -> Res.drawable.lucide_eye_off
                else -> Res.drawable.lucide_sparkles
            }
            RollOption(label, key in options.actionKeys, icon,
                image = derived.items[rule["source_item_id"].referenceId()]?.iconImageUrl) { toggle(rule) }
        }
    }
    val costs = plan?.costs.orEmpty()
    val changes = plan?.patches?.isNotEmpty() == true
    FormDialog(onDismissRequest = close, scrollable = true,
        title = { ShareHeading((if (damage) "Урон · " else "Атака · ") + view.item.name) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (damage) {
                plan?.let {
                    WeaponFormula(it.preview.ifEmpty { listOf(FormulaSource("Урон", it.request.formula.orEmpty())) },
                        Share.colors.warning)
                }
                RollOptionRow {
                    RollOption("Критическое", options.critical, Res.drawable.lucide_zap) {
                        options = options.copy(critical = !options.critical)
                    }
                    if (plan?.hit == null && view.twoHanded.isNotEmpty())
                        RollOption("Двумя руками", options.twoHanded, Res.drawable.lucide_swords,
                            !throwing && !options.bonusAction) {
                            options = options.copy(twoHanded = !options.twoHanded)
                        }
                    if (plan?.hit == null && second != null)
                        RollOption("Бонусное действие", options.bonusAction, Res.drawable.lucide_zap, !throwing) {
                            options = options.copy(bonusAction = !options.bonusAction, twoHanded = false)
                        }
                    actionButtons()
                }
            } else if (attack != null) {
                val current = weaponReadout(sheet, entry, derived.items, derived.metadata, throwing) ?: view
                AttackPreview(derived, attack, current.attackSources, options.mode,
                    { options = options.copy(mode = it) }, { options = options.copy(excludedBonuses = it) }, actionButtons)
            } else {
                RollOptionRow(actionButtons)
            }
            if (!damage && editor.owner) {
                val cost = special?.rule?.get("resource_cost").number()
                if (cost > 0) ShareHint("Будет потрачено · $cost")
                for (choice in uses) choice.error?.let { problem ->
                    ShareHint(choice.rule.text("title") + " · " + problem)
                }
            }
            for (rule in visible.filter { it.text("key") in options.actionKeys }) {
                if (rule.text("attack_mode") == "thrown") {
                    val condition = rule.text("attack_condition").ifBlank { rule.text("condition") }
                    if (condition.isNotBlank()) ShareHint(condition)
                }
                val key = rule.text("key")
                val limit = rule["resource_units_max"].number()
                if (limit in 2..20) Counter("Заряды", options.amounts[key] ?: 1, 1..limit) {
                    options = options.copy(amounts = options.amounts + (key to it))
                }
            }
            if (damage) {
                for (cost in costs) ShareHint("Будет потрачено · " + cost.resource.title + " × " + cost.amount)
                if (plan == null) ShareHint(details.exceptionOrNull()?.message ?: "Не удалось рассчитать урон.")
            }
            feedback()
            error?.let { Text(it,color = Share.colors.danger) }
        } },
        confirmButton = {
            ShareButton({
                if (damage && plan != null) {
                    try {
                        val result = rollSheet(plan.request,derived)
                        val patches = plan.resultPatches(sheet,uid,options.critical,result)
                        fun complete() {
                            editor.rolls.result = formulaCard(plan.request, result)
                            close()
                        }
                        if (patches.isEmpty()) complete() else editor.apply(patches, ::complete)
                    } catch (e: IllegalArgumentException) { error = e.message ?: "Проверьте формулу." }
                } else if (attack != null) {
                    submit?.invoke(attack)
                }
            },enabled = canRoll && if (damage) plan != null && (!(changes || plan.hit != null) || editor.enabled) else attack != null && submit != null) {
                Text("Бросить")
            }
        },dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
