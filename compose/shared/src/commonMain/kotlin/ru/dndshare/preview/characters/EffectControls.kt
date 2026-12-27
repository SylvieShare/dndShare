package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import ru.dndshare.resources.*

@Composable
internal fun ChargeSetup(
    item:CatalogueItem,input:Map<String,String>,state:JsonObject=JsonObject(emptyMap()),change:(String,String)->Unit,
) {
    for (stock in initialChargeStocks(item.data)) {
        val fixed = stock.rule.text("mode")=="fixed"
        val formula = stock.rule.text("formula")
        val maximum=initialChargeValue(state,stock.key)
        if (maximum!=null) ShareValueRow(stock.title,maximum.toString())
        else if (fixed) ShareValueRow(stock.title,stock.rule.text("value"))
        else {
            val text = input[stock.key].orEmpty()
            ShareLabeledField(text,{ change(stock.key,it.filter(Char::isDigit).take(3)) },stock.title,hint="От 0 до 100")
            if (formula.isNotBlank()) {
                val valid = remember(formula) { runCatching { chargeRange(formula) }.isSuccess }
                if (valid) ShareTextButton({ change(stock.key,rollDice(formula).total.toString()) }) { Text("Бросить · $formula") }
                else ShareHint("Проверьте формулу запаса в справочнике.")
            }
        }
    }
}

@Composable
internal fun LastCharge(editor: SheetEditor,uid: String) {
    val check = lastChargeCheck(editor.sheet,uid)
    val state = check.text("status")
    if (state !in setOf("pending","resolved")) return
    val rule = check["rule"].objectValue()
    if (!lastChargeRuleValid(rule)) return
    val id = check.text("id")
    val sides = rule.text("dice").removePrefix("d").toInt()
    val notices = LocalNotices.current
    val lost = check["lost"] == JsonPrimitive(true)
    val pending = state == "pending"
    val name = check.text("source_name").ifBlank { "Предмет" }
    var confirm by remember(uid,id,state) { mutableStateOf(false) }
    ShareTile(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            SystemDie(sides, 36.dp, if (pending) sides else check["result"].number())
            Column(Modifier.weight(1f)) {
                Text("Последний заряд",fontWeight=FontWeight.Bold)
                if (pending) {
                    val threshold = rule["failure_max"].number()
                    val range = if (threshold == 1) "1" else "1–$threshold"
                    ShareHint("При выпадении $range предмет потеряет магические свойства.")
                } else {
                    Text("Выпало " + check.text("result") + if (lost) " · магия утрачена" else " · магия сохранена",
                        color=if (lost) Share.colors.danger else Share.colors.success)
                    if (lost) ShareHint("Действуют только свойства основы.")
                }
            }
        }
        if (editor.canEdit) {
            if (pending) SheetCommand("Проверить последний заряд", Res.drawable.lucide_dices,
                editor.enabled, value = "d$sides", dismiss = false) {
                val roll = rollDice(rule.text("dice"))
                val event = lastChargeEvent(editor.sheet, uid, roll)
                editor.checked({
                    notices.post(AppNotice("Последний заряд", name, roll.total.toString(),
                        singleDie=sides, parts=roll.parts))
                }, metadata=listOf(event).eventMetadata(editor.eventSession)) {
                    resolveLastChargePatches(editor.sheet, uid, id, roll.total)
                }
            }
            SheetCommand(if (lost) "Отменить утрату магии" else "Отменить проверку",
                Res.drawable.lucide_undo_2, editor.enabled, dismiss = false) { confirm=true }
        } else if (pending) ShareHint("Ожидает броска владельца персонажа")
    }
    if (confirm && editor.canEdit) {
        ShareConfirmation("Отменить проверку?", "Проверка и её последствия будут отменены. Потраченные заряды не вернутся.",
            "Отменить проверку", "Назад", { confirm=false }, enabled=editor.enabled) {
            val event = lastChargeEvent(editor.sheet, uid, null)
            editor.checked({ confirm=false }, metadata=listOf(event).eventMetadata(editor.eventSession)) {
                undoLastChargePatches(editor.sheet,uid,id)
            }
        }
    }
}

@Composable
internal fun ToolCheck(editor: SheetEditor,derived: DndDerivedValues,uid: String,close: () -> Unit) {
    var ability by remember { mutableIntStateOf(1) }
    val request = runCatching { toolRollRequest(editor.sheet,uid,ability.toLong(),derived.items,derived.metadata) }.getOrNull() ?: return
    ChooseRow("Проверка инструмента",statTitles.mapIndexed { i,name -> (i+1).toString() to name },listOf(ability.toString())) {
        ability=it.toInt()
    }
    SheetCommand("Проверка", Res.drawable.lucide_dices, editor.enabled, value = signed(request.bonus)) {
        editor.rolls.prompt(request)
        close()
    }
}

@Composable
internal fun EffectPanel(editor: SheetEditor,derived: DndDerivedValues,mechanic: StatusMechanic,close: () -> Unit) {
    if (!editor.canEdit) return
    val status = mechanic.uid
    val record = mechanic.effect
    val sheet = editor.sheet
    fun prompt(action: String,ability: Int,confirmed: Boolean=false) {
        val key = creationStats.getOrNull(ability-1) ?: return
        val request = derived.checks(key).save.copy(title=record.name+" · "+statTitles[ability-1],
            sourceItemId=record.id,sourceName=record.name,statusAction=mechanic.bind(action,confirmed),repeatable=false)
        close()
        editor.rolls.prompt(request)
    }
    mechanic.repeat?.let { save ->
        val condition = save.text("condition")
        var accepted by remember(mechanic.params) { mutableStateOf(false) }
        if (condition.isNotBlank()) {
            ShareHint(condition)
            Row(verticalAlignment=Alignment.CenterVertically) {
                ShareCheckbox(accepted,{accepted=it})
                Text("Условия выполнены")
            }
        }
        val dc = mechanic.repeatDC
        if (save["dc"].number()<=0) {
            var input by remember(dc) { mutableStateOf(dc?.toString().orEmpty()) }
            ShareLabeledField(input,{ input=it.filter(Char::isDigit).take(3) },"Сложность спасброска")
            if (input.toIntOrNull()!=dc) ShareTextButton({
                editor.edit { listOf(setStatusParameter(sheet,derived.items,status,buildJsonObject {
                    put("key","save_dc");put("value",input.toInt())
                })) }
            },enabled=editor.enabled && input.toIntOrNull() in 1..100) { Text("Задать сложность") }
        }
        val ability = save["ability"].number()
        if (dc!=null && ability in 1..6)
            ShareSecondaryButton({ prompt("repeat",ability,accepted) },enabled=editor.enabled && (condition.isBlank() || accepted)) {
                Text("Повторный спасбросок · Сл $dc")
            }
    }
    mechanic.ongoing?.let { rule ->
        if (mechanic.damagePhase && mechanic.count>0) {
            val formula = mechanic.count.toString()+rule.text("dice")
            ShareSecondaryButton({
                var result: ResultCard? = null
                editor.checked({ editor.rolls.result=result;close() }) {
                    val dice = rollDice(formula)
                    val changes = statusDamagePatches(sheet,derived.items,mechanic.bind("damage"),dice.total)
                    result = ResultCard(SheetRollResult(record.name,"damage",dice.dice,null,0,total=dice.total,
                        expression=formula,sources=listOf("Учитываются временные хиты и защиты.")),null)
                    changes
                }
            },enabled=editor.enabled) { Text("Бросить и применить урон · $formula") }
        } else if (mechanic.phase in setOf("initial_save","turn_save")) {
            val ability=rule["save_ability"].number()
            ShareSecondaryButton({ prompt("save",ability) },enabled=editor.enabled && ability in 1..6 &&
                rule["save_dc"].number() in 1..100) { Text("Спасбросок · Сл "+rule.text("save_dc")) }
        }
    }
    if (record.data["weapon_target"] is JsonObject) {
        val choices = statusWeapons(sheet,derived.items,mechanic)
        val current = mechanic.params.text("weapon_uid")
        val rows = choices.map { it.text("uid") to inventoryName(it,derived.items) }
        if (current.isNotBlank()) ShareValueRow("Цель",rows.firstOrNull { it.first==current }?.second ?: "Не найдена")
        else if (rows.isNotEmpty() && editor.enabled) ChooseRow("Цель эффекта",rows,emptyList()) { id ->
            editor.edit { listOf(setStatusParameter(sheet,derived.items,status,buildJsonObject {
                put("key","weapon_uid");put("value",id)
            })) }
        }
    }
}

/** The player tracks game time. There is deliberately no device clock or automatic expiry. */
@Composable
internal fun CreationLifetime(editor: SheetEditor,entry: JsonObject,close: () -> Unit) {
    val creation = entry["params"].objectValue()["creation"] as? JsonObject ?: return
    val uid = entry.text("uid")
    val duration = creation["duration"].objectValue()
    val expired = creation["expired"]==JsonPrimitive(true)
    val vanish = creation.text("on_expire")=="vanish" && duration.text("kind")!="permanent"
    var confirm by remember(entry) { mutableStateOf(false) }
    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised) {
        Text(if (expired) "Магия закончилась" else "Создано магией · "+statusDurationLabel(duration),
            color=if (expired) Share.colors.secondary else Share.colors.highlight)
        if (vanish) ShareHint("Когда срок закончится, предмет исчезнет.")
        if (editor.canEdit && uid.isNotBlank() && duration.text("kind")!="permanent") {
            if (confirm) {
                val count = entry["count"].number(1)
                Text("Срок по игровому времени закончился? Из этой ячейки исчезнет вся стопка · $count шт.")
                SheetCommand("Предметы исчезли", Res.drawable.lucide_trash, editor.enabled, danger = true) {
                    editor.checked(close) { expireCreatedItemPatches(editor.sheet,uid) }
                }
                SheetCommand("Отмена", Res.drawable.lucide_x, dismiss = false) { confirm = false }
            } else SheetCommand(if (expired) "Вернуть срок действия" else "Отметить окончание срока",
                Res.drawable.lucide_hourglass, editor.enabled, dismiss = !vanish) {
                if (vanish) confirm=true
                else editor.checked(close) { expireCreatedItemPatches(editor.sheet,uid) }
            }
        }
    }
}
