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
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

import androidx.compose.ui.unit.sp

@Composable
internal fun RedDashboard(
    editor: SheetEditor,actor: RedPlay,stats: RedModifiers,allowed: Boolean,preview: Boolean,
    roll: (JsonObject)->Unit,
) {
    val hp = remember(actor,stats) { RedHealth(actor,stats) }
    val wide = LocalWindow.current==ShareWindow.Desktop
    val attributes: @Composable () -> Unit = {
        ShareHeading("Характеристики")
        for (pair in actor.core.stats.chunked(2)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for (stat in pair) {
                val key = stat.text("key")
                val label = stat.text("name")
                val original = actor.values["stats"].objectValue()[key].number()
                val score = stats.score(key)
                var editing by remember { mutableStateOf(false) }
                ShareTile(Modifier.weight(1f),gap=3.dp,padding=PaddingValues(10.dp),
                    onClick=if(editor.owner) ({ editing=true }) else null) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        ShareHint(key,Modifier.weight(1f))
                        Text(score.toString(),fontSize=19.sp,color=if (score==original) Share.colors.text else Share.colors.highlight,
                            fontWeight=FontWeight.Bold)
                    }
                    Text(label,fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.Bold)
                    if (score!=original) ShareHint("База · $original")
                }
                if (editing) {
                    var value by remember(original) { mutableIntStateOf(original) }
                    ShareDialog(onDismissRequest={ editing=false },title={ ShareHeading(label) },
                        text={ Counter("Базовое значение",value,0..100) { value=it } },
                        confirmButton={ ShareButton({
                            editor.set(listOf("stats",key),JsonPrimitive(value));editing=false
                        },enabled=editor.enabled && value!=original) { Text("Сохранить") } },
                        dismissButton={ ShareTextButton({ editing=false }) { Text("Отмена") } })
                }
            }
        }
        if (wide) {
            ShareHeading("Навыки")
            var term by remember { mutableStateOf("") }
            SearchField(term,"Название навыка") { term=it }
            for (row in actor.skills) {
                val item = actor.core.byKey[row.text("key")] ?: continue
                val name = item.text("name") + row.text("specialization").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                if (!name.contains(term,true)) continue
                val total = stats.score(item.text("statKey")) + row["rank"].number()
                ShareValueRow(name,total.toString(),filled=true,onClick=if(allowed) ({ roll(redSkillRequest(actor,row.text("key"),name,row)) }) else null)
            }
        }
    }
    val middle: @Composable () -> Unit = {
        RedProtection(editor,hp,preview)
        RedActions(editor,hp,allowed,roll)
        RedEffects(editor,hp,allowed,roll)
    }
    if (wide) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(.265f),verticalArrangement=Arrangement.spacedBy(8.dp)) { attributes() }
        Column(Modifier.weight(.485f),verticalArrangement=Arrangement.spacedBy(14.dp)) { middle() }
        Column(Modifier.weight(.25f),verticalArrangement=Arrangement.spacedBy(12.dp)) { RedCondition(editor,hp,allowed,roll) }
    } else {
        RedCondition(editor,hp,allowed,roll)
        middle()
        attributes()
    }
}

private fun redSkillRequest(actor: RedPlay,key: String,title: String,
                            row: JsonObject?=actor.skills.firstOrNull { it.text("key")==key }) = buildJsonObject {
    put("kind","check");put("title",title);put("skillKey",key)
    row?.let { put("skillUid",it.text("uid")) }
    actor.core.byKey[key]?.let { put("statKey",it.text("statKey")) }
}

@Composable
private fun RedActions(editor: SheetEditor,hp: RedHealth,allowed: Boolean,roll: (JsonObject)->Unit) {
    val actor = hp.actor
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading("Действия в бою")
        ShareHint("В ходу одно перемещение и одно действие. Дистанция · " + hp.stats.score("MOVE")*2 + " м.")
        if (editor.owner) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareButton({ editor.edit { hp.newTurn() } },enabled=editor.enabled) { Text("Новый ход") }
            for ((key,title) in listOf("evasion" to "Уклонение","brawling" to "Захват",
                "concentration" to "Против подавления","first-aid" to "Первая помощь"))
                ShareButton({ roll(redSkillRequest(actor,key,title)) },enabled=allowed) { Text(title) }
        }
    }
}

@Composable
private fun RedEffects(editor: SheetEditor,hp: RedHealth,allowed: Boolean,roll: (JsonObject)->Unit) {
    val catalogue = hp.actor.catalogue
    for ((field,title) in listOf("conditions" to "Состояния и препараты","injuries" to "Критические травмы")) {
        val rows = if(field=="conditions") hp.conditions else hp.injuries
        ShareTile(Modifier.fillMaxWidth()) {
            ShareHeading(title)
            if (rows.isEmpty()) ShareHint(if (field=="conditions") "Нет активных состояний." else "Нет критических травм.")
            for (row in rows) {
                val name = catalogue[row.text("key")]?.name ?: row.text("name").ifBlank { row.text("key") }
                if (field=="conditions" && row.text("phase")=="primary") {
                    Text(name,fontWeight=FontWeight.Bold)
                    ShareHint(row.text("duration"))
                    if (editor.owner) FlowRow {
                        ShareTextButton({
                            val base=redSkillRequest(hp.actor,"resist-torture-drugs","Сопротивление зависимости")
                            val dc=catalogue[row.text("key")]?.facts?.get("addictionDV")
                            roll(if (dc==null) base else JsonObject(base+("dv" to dc)))
                        },enabled=allowed) { Text("Проверка зависимости") }
                        for (success in listOf(true,false)) ShareTextButton({
                            editor.edit { hp.endEffect(row.text("uid"),success) }
                        },enabled=editor.enabled) { Text(if (success) "Завершить · успех" else "Завершить · провал") }
                    }
                    continue
                }
                var confirm by remember(row.text("uid")) { mutableStateOf(false) }
                ShareValueRow(name,if (editor.owner) (if(confirm) "Подтвердить" else "Убрать") else "",
                    onClick=if (editor.enabled) ({
                        if (confirm) editor.edit { hp.clear(field,row.text("uid")) } else confirm=true
                    }) else null)
            }
            if (editor.enabled && field=="conditions") {
                val choices = redConditions.filterKeys { key -> rows.none { it.text("key")==key } }
                if (choices.isNotEmpty()) ChooseRow("Добавить состояние",choices.toList(),emptyList()) { id ->
                    editor.edit { hp.condition(id) }
                }
                if (rows.any { it["damagePerTurn"].number()>0 }) ShareSecondaryButton({
                    editor.edit { hp.endTurn() }
                },enabled=!hp.dead) { Text("Применить в конце хода") }
                if (hp.health["medicineUsed"].arrayValue().isNotEmpty()) FlowRow {
                    ShareTextButton({ editor.edit { hp.resetPeriod(false) } }) { Text("Новый день") }
                    ShareTextButton({ editor.edit { hp.resetPeriod(true) } }) { Text("Новая неделя") }
                }
            }
            if (editor.enabled && field=="injuries") {
                val choices = catalogue.values.filter { item ->
                    item.redKind=="criticalInjury" && rows.none { it.text("key")==item.redKey }
                }
                if (choices.isNotEmpty()) ChooseRow("Добавить травму",choices.map { it.redKey to it.name },emptyList()) { id ->
                    editor.edit { hp.injury(catalogue.getValue(id)) }
                }
            }
        }
    }
}
