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
internal fun AttackSettings(
    editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout, close: () -> Unit,
) {
    val entry = view.entry
    val uid = entry.text("uid")
    val sheet = editor.sheet
    var stat by remember { mutableStateOf(entry["stat_suggest_id"].referenceId()) }
    var prof by remember { mutableStateOf(entry["proficient"] == JsonPrimitive(true)) }
    var deleting by remember { mutableStateOf(false) }
    ShareDialog(onDismissRequest = close,title = { ShareHeading(if (deleting) "Удалить запись?" else view.item.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (deleting) Text(view.item.name) else {
                    if (view.item.data.text("desc").isNotBlank()) RichDescription(view.item.data.text("desc"))
                    ItemUseButton(editor,derived,"weapon",entry,close)
                    CreationLifetime(editor,entry,close)
                    for (line in view.attackSources) ShareValueRow(line.source,line.expression)
                    if (editor.owner && uid.isNotBlank()) {
                        val abilities = listOf("Автоматически","Сила","Ловкость","Телосложение","Интеллект","Мудрость","Харизма")
                        ChooseRow("Характеристика",abilities.mapIndexed { i,name -> i.toString() to name },
                            listOf((stat ?: 0L).toString())) { key -> stat = key.toLong().takeUnless { it == 0L } }
                        ShareValueRow("Владение вручную",if (prof) "Включено" else "Нет",onClick = { prof = !prof })
                        if (entry["item_id"].referenceId() != null) ShareTextButton({
                            editor.edit { weaponItemMenuPatches(sheet,uid,"weapon-to-inventory",buildJsonObject {},derived.items) }
                            close()
                        },enabled = editor.enabled) { Text("Перенести в снаряжение") }
                        val magic = entry["params"].objectValue()["magic"].objectValue()
                        val item = derived.items[(entry["magic_item_id"] ?: entry["item_id"]).referenceId()]
                        if (item?.typeId == 19L && item.data.text("attunement") != "none" && magic["lost"] != JsonPrimitive(true)) {
                            val active = magic["attuned"] == JsonPrimitive(true)
                            ShareTextButton({
                                editor.edit { weaponItemMenuPatches(sheet,uid,"weapon-attunement",
                                    buildJsonObject { put("attuned",!active) },derived.items) }
                                close()
                            },enabled = editor.enabled) { Text(if (active) "Снять настройку" else "Настроиться") }
                        }
                        ShareTextButton({ deleting = true },enabled = editor.enabled) { Text("Удалить",color = Share.colors.danger) }
                    }
                }
            }
        },
        confirmButton = {
            if (editor.owner && uid.isNotBlank()) ShareButton({
                editor.edit { if (deleting) weaponRemovalPatches(sheet,uid) else listOf(sheet.customizeAttack(uid,stat,prof)) }
                close()
            },enabled = editor.enabled,destructive = deleting) { Text(if (deleting) "Удалить" else "Сохранить") }
        },
        dismissButton = { ShareTextButton(close) { Text("Закрыть") } })
}

@Composable
internal fun AttackOptions(
    editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout, damage: Boolean, close: () -> Unit,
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
    ShareDialog(onDismissRequest = close,
        title = { ShareHeading((if (damage) "Урон · " else "Атака · ") + view.item.name) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (damage) {
                plan?.request?.formula?.let { Display(it,27f) }
                for (line in plan?.preview.orEmpty()) ShareValueRow(line.source,line.expression)
                ShareValueRow("Критическое попадание",if (options.critical) "Да" else "Нет",
                    onClick = { options = options.copy(critical = !options.critical) })
                if (!throwing && !options.bonusAction && view.twoHanded.isNotEmpty())
                    ShareValueRow("Двумя руками",if (options.twoHanded) "Да" else "Нет",
                        onClick = { options = options.copy(twoHanded = !options.twoHanded) })
                if (second != null) ShareValueRow("Урон бонусным действием",if (options.bonusAction) "Да" else "Нет",
                    onClick = { options = options.copy(bonusAction = !options.bonusAction,twoHanded = false) })
            } else if (attack != null) {
                Display("1d20 " + signed(attack.bonus),27f)
                for (line in view.attackSources) ShareValueRow(line.source,line.expression)
            }
            for (row in actions) {
                val key = row.text("key")
                if (!damage && row.text("attack_mode").isBlank()) continue
                val requires = row.text("requires_damage_key")
                if (requires.isNotBlank() && requires !in options.actionKeys) continue
                val checked = key in options.actionKeys
                val name = row.text("label").ifBlank { row.text("source_label") }.ifBlank { "Дополнительный эффект" }
                val limit = row["resource_units_max"].number()
                ShareValueRow(name,if (checked) "Да" else "Нет",onClick = {
                    val keys = if (checked) options.actionKeys - key else options.actionKeys + key
                    options = options.copy(
                        actionKeys = selectedWeaponDamageRules(actions,keys).map { it.text("key") },
                        amounts = if (checked) options.amounts - key else options.amounts + (key to 1),
                        bonusAction = options.bonusAction && row.text("attack_mode") != "thrown",
                    )
                })
                if (checked && limit in 2..20) Counter("Заряды",options.amounts[key] ?: 1,1..limit) {
                    options = options.copy(amounts = options.amounts + (key to it))
                }
            }
            if (damage) {
                for (cost in costs) ShareHint("Будет потрачено · " + cost.resource.title + " × " + cost.amount)
                ShareHint("Урон рассчитывается на устройстве.")
                if (plan == null) ShareHint(details.exceptionOrNull()?.message ?: "Не удалось рассчитать урон.")
            }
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
                    editor.rolls.prompt(attack)
                    close()
                }
            },enabled = if (damage) plan != null && (!changes || editor.enabled) else attack != null) {
                Text(if (damage) "Бросить" else "К броску")
            }
        },dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
