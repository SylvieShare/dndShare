package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun AttackOptions(
    editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout, damage: Boolean, close: () -> Unit,
    canRoll: Boolean = true, feedback: @Composable () -> Unit = {},
    submit: ((SheetRollRequest) -> Unit)? = null,
) {
    val entry = view.entry
    val uid = entry.text("uid")
    val sheet = editor.sheet
    val actions = remember(derived,entry) { weaponDamageActions(sheet,entry,derived.items,derived.metadata) }
    var options by remember { mutableStateOf(WeaponRollOptions()) }
    var error by remember { mutableStateOf<String?>(null) }
    val throwing = selectedWeaponDamageRules(actions,options.actionKeys).any { it.text("attack_mode") == "thrown" }
    val second = twoWeaponAbilityModifier(sheet,view,derived.items,derived.metadata,throwing)
    val details = remember(derived,options) {
        runCatching { weaponDamagePlan(sheet,uid,options,derived.items,derived.metadata) }
    }
    val plan = details.getOrNull()
    val attack = remember(derived,options) {
        runCatching { weaponAttackRequest(sheet,uid,options,derived.items,derived.metadata) }.getOrNull()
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
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeaponChoice("Критическое", options.critical) { options = options.copy(critical = !options.critical) }
                    if (view.twoHanded.isNotEmpty())
                        WeaponChoice("Двумя руками", options.twoHanded, !throwing && !options.bonusAction) {
                            options = options.copy(twoHanded = !options.twoHanded)
                        }
                    if (second != null) WeaponChoice("Бонусное действие", options.bonusAction, !throwing) {
                        options = options.copy(bonusAction = !options.bonusAction, twoHanded = false)
                    }
                }
            } else if (attack != null) {
                val current = weaponReadout(sheet, entry, derived.items, derived.metadata, throwing) ?: view
                AttackPreview(derived, attack, current.attackSources, options.mode,
                    { options = options.copy(mode = it) }, { options = options.copy(excludedBonuses = it) })
            }
            for (row in actions) {
                val key = row.text("key")
                if (!damage && row.text("attack_mode").isBlank()) continue
                val requires = row.text("requires_damage_key")
                if (requires.isNotBlank() && requires !in options.actionKeys) continue
                val checked = key in options.actionKeys
                val name = row.text("label").ifBlank { row.text("source_label") }.ifBlank { "Дополнительный эффект" }
                val limit = row["resource_units_max"].number()
                fun toggle() {
                    val keys = if (checked) options.actionKeys - key else options.actionKeys + key
                    options = options.copy(
                        actionKeys = selectedWeaponDamageRules(actions,keys).map { it.text("key") },
                        amounts = if (checked) options.amounts - key else options.amounts + (key to 1),
                        bonusAction = options.bonusAction && row.text("attack_mode") != "thrown",
                        twoHanded = options.twoHanded && row.text("attack_mode") != "thrown",
                    )
                }
                if (row.text("attack_mode") == "thrown") {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        WeaponChoice(name, checked, change = ::toggle)
                        Box(Modifier.weight(1f)) {
                            ShareHint(row.text("attack_condition").ifBlank { row.text("condition") })
                        }
                    }
                } else {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f))
                        ShareSwitch(checked, { toggle() })
                    }
                }
                if (checked && limit in 2..20) Counter("Заряды",options.amounts[key] ?: 1,1..limit) {
                    options = options.copy(amounts = options.amounts + (key to it))
                }
            }
            if (damage) {
                for (cost in costs) ShareHint("Будет потрачено · " + cost.resource.title + " × " + cost.amount)
                ShareHint("Урон рассчитывается на устройстве.")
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
                        if (patches.isEmpty()) editor.rolls.result = formulaCard(plan.request,result)
                        else editor.apply(patches) { editor.rolls.result = formulaCard(plan.request,result) }
                        close()
                    } catch (e: IllegalArgumentException) { error = e.message ?: "Проверьте формулу." }
                } else if (attack != null) {
                    submit?.invoke(attack)
                }
            },enabled = canRoll && if (damage) plan != null && (!changes || editor.enabled) else attack != null && submit != null) {
                Text("Бросить")
            }
        },dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
