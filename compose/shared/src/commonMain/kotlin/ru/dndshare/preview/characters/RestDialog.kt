package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val rests=linkedMapOf("short" to "Короткий отдых","long" to "Длинный отдых","dawn" to "Рассвет")

@Composable
internal fun RestControls(editor:SheetEditor,derived:DndDerivedValues) {
    if (!editor.canEdit) return
    var rest by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((key,name) in rests) ShareSecondaryButton({ rest=key }, Modifier.fillMaxWidth(), enabled=editor.enabled) {
            Icon(painterResource(restIcon(key)), null, Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(name)
        }
    }
    if (rest.isNotBlank()) RestDialog(rest,editor,derived) { rest="" }
}

@Composable
private fun RestDialog(kind:String,editor:SheetEditor,derived:DndDerivedValues,close:()->Unit) {
    val sheet=editor.sheet
    val policy=derived.metrics.rest
    val items=derived.items
    val hp=sheet.values["hp"].objectValue()
    val pools=remember(sheet) { sheet.hitPools() }
    val resources=remember(derived) { resourceControls(sheet,items,includeInactive=true,limits=derived.metrics.rest.pools) }
    var selected by remember(sheet) { mutableStateOf(emptyMap<String,Int>()) }
    var outcome by remember { mutableStateOf<RestResult?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    val result=outcome
    val missing=featureOwnerIds(sheet).any { it !in items }
    fun apply() {
        issue=null
        val prepared=try { prepareRest(derived,kind,selected) }
        catch (e:IllegalArgumentException) { issue=e.message ?: "Проверьте формулу.";return }
        catch (e:IllegalStateException) { issue=e.message ?: "Проверьте ресурсы.";return }
        if (prepared.changes.isEmpty()) outcome=prepared
        else {
            val metadata=if (editor.eventSession==null) emptyList() else prepared.events(derived,kind).eventMetadata(editor.eventSession)
            editor.checked({ outcome=prepared },metadata=metadata) { prepared.changes }
        }
    }
    ShareDialog(onDismissRequest=close,title={ ShareHeading(rests.getValue(kind)) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (result!=null) {
                if (result.recovered!=0) ShareValueRow("Изменение хитов",signed(result.recovered))
                if (result.dawn != null) DawnDetails(requireNotNull(result.dawn))
                else for (line in result.rolls) {
                    ShareValueRow(line.title,"+"+line.amount,filled=true)
                    ShareHint(listOf(line.formula,line.dice.joinToString()).filter { it.isNotBlank() }.joinToString(" · "))
                }
                if (result.changes.isEmpty()) Text("Все доступные значения уже восстановлены.")
                else ShareHint("Изменения записаны в лист.")
            } else {
                if (missing) ShareHint("Не все источники доступны. Проверьте справочник перед восстановлением.")
                if (kind!="dawn") {
                    val maximum=sheet.hpMaximum()+featureHpBonus(sheet,items)
                    ShareValueRow("Хиты",hp["current"].number().toString()+" / "+maximum)
                }
                if (kind=="short") {
                    ShareHint("Выберите кости хитов. Бросок произойдёт при подтверждении. Можно отдохнуть без расхода костей.")
                    if (pools.isNotEmpty()) ShareValueRow("Модификатор Телосложения",signed(derived.metrics.stats.getValue("CON").modifier))
                    for (pool in pools) {
                        if (pool.remaining>0) Counter(pool.die+" · доступно "+pool.remaining,
                            selected[pool.die] ?: 0,0..pool.remaining) { count -> selected=selected+(pool.die to count) }
                        else ShareHint(pool.die+" · нет доступных костей")
                    }
                    Text("Восстановятся ячейки и ресурсы короткого отдыха.")
                }
                if (kind=="long") {
                    Text("Хиты и ячейки восстановятся полностью. Временные хиты и отметки спасбросков от смерти обнулятся.")
                    ShareValueRow("Вернётся костей хитов",policy.hitDice.toString())
                    val level=sheet.values["exhaustion"].objectValue()["level"].number()
                    if (level>0) ShareValueRow("Истощение","Было $level, станет "+policy.nextExhaustion)
                }
                val listed=resources.filter { row -> when (kind) {
                    "dawn" -> row.dawnRule().text("mode") in setOf("full","roll")
                    "long" -> policy.pools.getValue(row.key).fullLong
                    else -> policy.pools.getValue(row.key).let { it.fullShort || it.onShort>row.value }
                } }
                for (row in listed) {
                    ShareValueRow(row.title,row.value.toString()+" / "+row.total,filled=true)
                    if (kind=="dawn") {
                        val rule=row.dawnRule()
                        ShareHint(if (rule.text("mode")=="roll") "Восстановить "+rule.text("formula") else "Восстановить полностью")
                    }
                }
                if (kind=="dawn") {
                    val cooldowns=itemUseDawnCandidates(sheet,items)
                    val targets=selectedWeaponTargets(sheet,items).filter { it.state.text("status") in setOf("active","defeated") }
                    for (row in cooldowns) ShareValueRow(row.title,"Было "+row.before+", станет "+row.after)
                    for (row in targets) {
                        val left=row.state["dawns_left"].number()
                        ShareValueRow(row.item.name,"Было $left, станет "+(left-1).coerceAtLeast(0))
                    }
                    if (listed.isEmpty() && cooldowns.isEmpty() && targets.isEmpty()) ShareHint("Нет ресурсов, зависящих от рассвета.")
                }
                issue?.let { Text(it,color=Share.colors.danger) }
            }
        }
    },confirmButton={
        if (result!=null) ShareButton(close) { Text("Готово") }
        else ShareButton(::apply,enabled=editor.enabled) { Text(if (kind=="dawn") "Применить" else "Отдохнуть") }
    },dismissButton={ if (result==null) ShareTextButton(close) { Text("Отмена") } })
}
