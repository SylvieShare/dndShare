package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedWeaponControls(weapon:RedWeapon,editor:SheetEditor,hp:RedHealth,ready:Boolean,roll:(JsonObject)->Unit) {
    val body=hp.stats.score("BODY")
    val reason=weapon.unavailable(body)
    val ammo=weapon.capacity>0
    var reload by remember(weapon.row) { mutableStateOf(false) }
    val facts=weapon.item.facts
    Text(listOfNotNull(weapon.damageLabel(body).takeIf(String::isNotBlank),
        facts.text("rof").takeIf(String::isNotBlank)?.let { "ROF $it" },
        if(ammo) "${weapon.loaded} / ${weapon.capacity} патр." else null).joinToString("  ·  "),color=redCyan)
    if (ammo && weapon.loaded>0) weapon.ammoName?.let { ShareHint(it) }
    if (reason!=null) ShareHint(reason)
    if (!editor.canEdit) return
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        ShareButton({ roll(weapon.request()) },enabled=ready && reason==null && !hp.dead) { Text("Атака") }
        ShareSecondaryButton({ roll(weapon.request(true)) },enabled=ready && weapon.canDamage && !hp.dead) { Text("Урон") }
        if (ammo) ShareSecondaryButton({reload=true},enabled=editor.enabled) {
            Text(if (weapon.reloadSteps>1) "Зарядить · ${weapon.progress+1}/${weapon.reloadSteps}" else "Зарядить")
        }
        fun toggle(key:String) { editor.edit { weapon.change(key) } }
        if (weapon.jammed) ShareTextButton({toggle("jammed")},enabled=editor.enabled) { Text("Устранить клин") }
        if (weapon.needsMount>0) ShareTextButton({toggle("mounted")},enabled=editor.enabled) {
            Text(if (weapon.mounted) "Снять со станка" else "На станок")
        }
        if (weapon.biometric) ShareTextButton({toggle("biometricKey")},enabled=editor.enabled) {
            Text(if (weapon.row["biometricKey"]==JsonPrimitive(true)) "Выключить биометрию" else "Включить биометрию")
        }
    }
    if (reload) ShareDialog(onDismissRequest={reload=false},title={ RedTitle("Перезарядка") },
        text={ Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(weapon.item.name)
            if (weapon.reloadSteps>1) ShareHint("Действие ${weapon.progress+1} из ${weapon.reloadSteps}. Патроны сменятся после последнего действия.")
            if (weapon.missingStock) ShareHint("Не найден запас патронов из магазина. Сначала восстановите запись.")
            else if (weapon.loaded>0) ShareHint("Остаток магазина вернётся в исходный запас · ${weapon.loaded}")
            val sources=weapon.ammunition
            if (sources.isEmpty()) ShareHint("В инвентаре нет подходящих патронов.")
            for (stock in sources) ShareValueRow(stock.name,"× ${stock.count}",filled=true,
                onClick=if(editor.enabled && !weapon.missingStock) ({editor.checked({reload=false}) { weapon.reload(stock.uid) }}) else null)

        } },confirmButton={ ShareTextButton({reload=false}) { Text("Закрыть") } })
}

@Composable
internal fun RedWeaponRollDialog(hp:RedHealth,request:JsonObject,ready:Boolean,busy:Boolean,close:()->Unit,roll:(JsonObject)->Unit) {
    val actor=hp.actor
    val original=remember(request) { actor.values }
    val weapon=actor.entries.singleOrNull { it.text("uid")==request.text("entryUid") }?.let(actor::weapon)
    val damage=request.text("kind")=="damage"
    var mode by remember(request) { mutableStateOf(weapon?.modes?.firstOrNull()?.key.orEmpty()) }
    var head by remember { mutableStateOf(true) }
    var distance by remember { mutableStateOf("6") }
    var dv by remember { mutableStateOf("") }
    var style by remember { mutableStateOf<String?>(null) }
    var modifier by remember { mutableIntStateOf(0) }
    var luck by remember { mutableIntStateOf(0) }
    val range=weapon?.ranged==true && mode!="suppressive" && dv.isEmpty()
    val maxLuck=actor.values["luck"].objectValue()["current"].number().coerceIn(0,20)
    val selected=weapon?.modes?.singleOrNull { it.key==mode }
    val issue=when {
        weapon==null || original!=actor.values -> "Лист изменился. Откройте оружие заново."
        damage -> if (weapon.canDamage) null else "Нужна новая успешная атака."
        selected==null -> "Выберите режим атаки."
        weapon.loaded<selected.cost -> "Для этого режима нужно ${selected.cost} патр."
        weapon.martial && weapon.styles.none { it.first==style } -> "Выберите изученный стиль."
        dv.isNotEmpty() && dv.toIntOrNull() !in 0..200 -> "Сложность должна быть от 0 до 200."
        range && distance.toIntOrNull() !in 0..800 -> "Укажите расстояние от 0 до 800 м."
        range && weapon.shell && distance.toInt()>6 -> "Дробь действует в пределах 6 м."
        else -> weapon.unavailable(hp.stats.score("BODY"))
    }
    ShareDialog(onDismissRequest={if(!busy)close()},title={ RedTitle(request.text("title")) },
        text={ Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (weapon!=null && !damage) {
                val modes=weapon.modes
                if (modes.size>1) ChooseRow("Режим",modes.map { it.key to it.name },listOf(mode)) { mode=it }
                if (selected!=null && selected.cost>0) ShareHint("Расход · ${selected.cost} из ${weapon.loaded} патр.")
                if (mode=="aimed") ScrollTabs(listOf("Голова ×2","Конечность / предмет"),if(head)0 else 1) { head=it==0 }
                if (weapon.martial) ChooseRow("Стиль",weapon.styles,listOfNotNull(style)) {style=it}
                if (mode=="suppressive") ShareHint("Цели проверяют Концентрацию. Урон не бросается.")
                else {
                    ShareLabeledField(dv,{dv=it.filter(Char::isDigit).take(3)},"DV или уклонение",hint="Необязательно",
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                    if (range) ShareLabeledField(distance,{distance=it.filter(Char::isDigit).take(3)},"Дистанция, м · DV по таблице",
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
                }
                Counter("Модификатор",modifier,-99..99) { modifier=it }
                if (maxLuck>0) Counter("Потратить удачу",luck,0..maxLuck) { luck=it }
            } else if (weapon!=null) {
                ShareValueRow("Последняя атака",weapon.last.text("total"))
                ShareHint("Урон можно бросить один раз. Патроны уже учтены.")
            }
            issue?.let { ShareHint(it) }
        } },confirmButton={ ShareButton({
            if (weapon!=null && issue==null) roll(if (damage) request else weapon.attack(mode,mode=="aimed" && head,
                distance.toIntOrNull().takeIf { range },dv.toIntOrNull().takeUnless { mode=="suppressive" },style,modifier,luck))
        },enabled=ready && !hp.dead && issue==null,busy=busy) { Text("Бросить") } },
        dismissButton={ ShareTextButton(close,enabled=!busy) { Text("Отмена") } })
}

internal fun redWeaponOutcome(result:JsonObject):String=buildList {
    result["ammoSpent"].number().takeIf { it>0 }?.let { add("Расход · $it патр.") }
    val options=result["damageOptions"].objectValue()
    if (options.isNotEmpty()) {
        result.text("expression").takeIf(String::isNotBlank)?.let { add(it) }
        if (options["critical"]==JsonPrimitive(true)) add("Критическая травма")
        if (options.text("location")=="head") add("Голова")
        if (options["nonlethal"]==JsonPrimitive(true)) add("Оглушение")
        when(options.text("armorMode")) { "half"->add("Половина SP"); "ignore"->add("Обход брони") }
        if (options["ablationOnly"]==JsonPrimitive(true)) add("Только износ")
        if (options["ignoreSPBelow"].number()>0) add("Обход при SP < "+options.text("ignoreSPBelow"))
        if (options["ablation"].number()>0) add("Износ "+options.text("ablation")+" SP")
    }
}.joinToString(" · ")
