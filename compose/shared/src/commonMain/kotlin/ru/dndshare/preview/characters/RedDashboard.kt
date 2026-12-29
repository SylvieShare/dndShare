package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedDashboard(
    editor:SheetEditor,hp:RedHealth,allowed:Boolean,preview:Boolean,
    go:(Int)->Unit,roll:(JsonObject)->Unit,
) {
    val actor=hp.actor
    val wide=LocalWindow.current==ShareWindow.Desktop
    val phone=LocalWindow.current==ShareWindow.Phone
    var damage by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf(false) }
    RedCondition(editor,hp)
    val wallet:@Composable ()->Unit={
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            SummaryLink("Баланс",actor.cash.toString()+" eb",Modifier.weight(1f)) { go(5) }
            SummaryLink("Развитие",actor.ip.toString()+" IP",Modifier.weight(1f)) { go(6) }
        }
    }
    val commands:@Composable ()->Unit={
        RedPanel {
            RedTitle("Ход") {
                RedIcon(Res.drawable.lucide_footprints)
                Text((hp.stats.score("MOVE")*2).toString()+" м",fontSize=14.sp)
            }
            if (hp.dead && editor.canEdit) ReviveRed(editor,hp,allowed)
            if (hp.dead && editor.owner) {
                var confirm by remember { mutableStateOf(false) }
                ShareSecondaryButton({ confirm=true },enabled=editor.enabled) { Text("Исправить отметку смерти") }
                if (confirm) ShareDialog(onDismissRequest={confirm=false},title={ShareHeading("Убрать отметку смерти?")},
                    text={ Text("Остальные значения листа сохранятся.") },
                    confirmButton={ ShareButton({
                        editor.set(listOf("health","dead"),JsonPrimitive(false))
                        confirm=false
                    },enabled=editor.enabled) { Text("Убрать отметку") } },
                    dismissButton={ ShareTextButton({confirm=false}) { Text("Отмена") } })
            }
            if (hp.current<=0 && !hp.dead && editor.canEdit) {
                ShareButton({ roll(buildJsonObject { put("kind","death");put("title","Проверка смерти") }) },
                    enabled=allowed) {Text("Проверка смерти")}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if (editor.owner) {
                    ShareButton({ roll(buildJsonObject { put("kind","initiative");put("title","Инициатива") }) },
                        Modifier.weight(1.35f),enabled=allowed && !hp.dead) {
                        Text("Инициатива "+signed(hp.stats.initiative))
                    }
                    ShareSecondaryButton({ damage=true },Modifier.weight(1f),enabled=editor.enabled) { Text("Урон") }
                }
            }
            Row(Modifier.fillMaxWidth().clip(redControl).background(Share.colors.raised)
                .clickable(onClickLabel="Перейти к бою") { go(2) }.padding(horizontal=10.dp,vertical=10.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                RedIcon(Res.drawable.lucide_shield)
                for ((key,name) in listOf("head" to "Голова","body" to "Тело")) {
                    Text(name,color=Share.colors.secondary,fontSize=13.sp)
                    Text(hp.armor(key).toString()+" SP",Modifier.weight(1f),fontSize=14.sp,fontWeight=FontWeight.Bold)
                }
                RedIcon(Res.drawable.lucide_chevron_right)
            }
            if (editor.owner) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    ShareTextButton({editor.edit {hp.newTurn()}},enabled=editor.enabled) {Text("Новый ход")}
                    ShareTextButton({session=true},enabled=editor.enabled) {Text("Новая сессия")}
                    if(!preview) {
                        val nav=LocalNav.current
                        ShareIconButton({ nav.printSheet() }) {
                            RedIcon(Res.drawable.lucide_scroll_text,redCoral,"Печать")
                        }
                    }
                }
            }
        }
    }
    val effects:@Composable ()->Unit={
        RedEffects(editor,hp,allowed,roll)
    }
    val actions:@Composable ()->Unit={
        RedActions(editor,hp,allowed,roll)
    }
    val skills:@Composable ()->Unit={
        RedSkills(actor,editor,hp.stats,allowed,roll,quick=true) {go(1)}
    }
    val gap=Arrangement.spacedBy(12.dp)
    when {
        wide -> Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=gap) { RedAttributes(editor,hp,2);wallet() }
            Column(Modifier.weight(1.23f),verticalArrangement=gap) { commands();actions() }
            Column(Modifier.weight(1.22f),verticalArrangement=gap) { skills();effects() }
        }
        !phone -> {
            RedAttributes(editor,hp,5)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=gap) {
                Column(Modifier.weight(1f),verticalArrangement=gap) { commands();actions() }
                Column(Modifier.weight(1f),verticalArrangement=gap) { wallet();skills();effects() }
            }
        }
        else -> {
            commands()
            RedAttributes(editor,hp,5)
            wallet()
            if(hp.injuries.isNotEmpty() || hp.conditions.isNotEmpty()) effects()
            skills()
            actions()
            if(hp.injuries.isEmpty() && hp.conditions.isEmpty()) effects()
        }
    }
    if(damage) DamageDialog(hp,editor) {damage=false}
    if(session) ShareDialog(onDismissRequest={session=false},title={ShareHeading("Новая сессия")},
        text={ShareHint("Восстановить удачу до "+hp.actor.values["stats"].objectValue()["LUCK"].number()+"?")},
        confirmButton={ShareButton({ editor.checked({session=false}) { hp.startSession() } },enabled=editor.enabled) {
            Text("Восстановить")
        }}, dismissButton={ShareTextButton({session=false}) { Text("Отмена") }})
}

@Composable
private fun SummaryLink(label:String,value:String,modifier:Modifier,open:()->Unit) {
    Row(modifier.clip(redControl).background(Share.colors.surface).clickable(onClick=open)
        .heightIn(min=57.dp).padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        RedIcon(if(label=="Баланс") Res.drawable.lucide_backpack else Res.drawable.lucide_award,redGold)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label,fontSize=12.sp,lineHeight=16.sp,color=Share.colors.secondary)
            Text(value,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold)
        }
        RedIcon(Res.drawable.lucide_chevron_right)
    }
}

@Composable
internal fun RedAttributes(editor:SheetEditor,hp:RedHealth,columns:Int) {
    val actor=hp.actor
    var selected by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
        RedTitle("Характеристики") {
            if(editor.owner) RedIcon(Res.drawable.lucide_pencil,Share.colors.muted,"Нажмите для изменения")
        }
        for(line in actor.core.stats.chunked(columns)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                for(stat in line) {
                    val key=stat.text("key")
                    val name=stat.text("name")
                    val raw=actor.values["stats"].objectValue()[key].number()
                    val score=hp.stats.score(key)
                    val ink=when {score>raw->redCyan;score<raw->redCoral;else->Share.colors.text}
                    Column(Modifier.weight(1f).clip(redControl).background(Share.colors.surface)
                        .clickable(role=Role.Button) { selected=key }.semantics { contentDescription=name }
                        .padding(vertical=9.dp,horizontal=3.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Text(key,fontSize=11.sp,lineHeight=14.sp,color=Share.colors.muted,fontWeight=FontWeight.Bold)
                        Text(score.toString(),fontSize=22.sp,lineHeight=26.sp,fontWeight=FontWeight.Bold,color=ink)
                        if (columns==2 || LocalWindow.current!=ShareWindow.Phone) Text(name,fontSize=12.sp,
                            color=Share.colors.secondary,lineHeight=15.sp)
                    }
                }
                repeat(columns-line.size) {Spacer(Modifier.weight(1f))}
            }
        }
    }
    actor.core.stats.firstOrNull { it.text("key")==selected }?.let { stat ->
        val original=remember(selected) { actor.values["stats"].objectValue()[selected].number() }
        var value by remember(selected) { mutableIntStateOf(original) }
        val stale=original!=actor.values["stats"].objectValue()[selected].number()
        ShareDialog(onDismissRequest={selected=""},title={ShareHeading(stat.text("name"))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                val word=LocalRedDictionary.current.stats[selected]
                word?.iconImageUrl?.let { HandbookArtwork(it,stat.text("name"),Modifier.size(42.dp)) }
                ShareValueRow("С учётом эффектов",hp.stats.score(selected).toString(),filled=true)
                word?.desc?.takeIf(String::isNotBlank)?.let { RichDescription(it) }
                if (editor.owner && !stale) Counter("Базовое значение",value,0..100) { value=it }
                else ShareValueRow("База",original.toString())
                if (stale) ShareHint("Значение изменилось. Откройте поле ещё раз.")
            }
        },confirmButton={
            if (editor.owner) ShareButton({
                editor.apply(listOf(SheetPatch(path=sheetPath("values","stats",selected),value=JsonPrimitive(value)))) {selected=""}
            },enabled=editor.enabled && !stale && value!=original) {Text("Сохранить")}
        },dismissButton={ShareTextButton({selected=""}) {Text("Закрыть")}})
    }
}

@Composable
internal fun RedActions(editor:SheetEditor,hp:RedHealth,allowed:Boolean,roll:(JsonObject)->Unit) {
    if (!editor.owner) return
    RedPanel {
        RedTitle("Быстрые проверки")
        val actions=listOf("evasion" to "Уклонение","brawling" to "Захват",
            "concentration" to "Против подавления","first-aid" to "Первая помощь")
        for ((key,title) in actions) {
            val row=hp.actor.skills.firstOrNull { it.text("key")==key }
            val bonus=(hp.stats.bases[key] ?: 0)+row?.get("rank").number()
            ShareValueRow(title,signed(bonus),filled=true,
                onClick=if(allowed && !hp.dead) ({ roll(redSkillRequest(hp.actor,key,title)) }) else null)
        }
    }
}

@Composable
internal fun RedEffects(editor: SheetEditor,hp: RedHealth,allowed: Boolean,roll: (JsonObject)->Unit) {
    val catalogue = hp.actor.catalogue
    for ((field,title) in listOf("conditions" to "Состояния и препараты","injuries" to "Критические травмы")) {
        val rows = if(field=="conditions") hp.conditions else hp.injuries
        RedPanel {
            RedTitle(title)
            if (field=="injuries" && editor.canEdit) {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    for ((zone,label) in listOf("body" to "Тело","head" to "Голова")) {
                        ShareSecondaryButton({ roll(buildJsonObject {
                            put("kind","injury")
                            put("location",zone)
                            put("title",if(zone=="head") "Травма головы" else "Травма тела")
                        }) },enabled=allowed && !hp.dead) { Text("$label · 2d6") }
                    }
                }
            }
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
                ShareValueRow(name,if (editor.canEdit) (if(confirm) "Подтвердить" else if(field=="injuries") "Вылечена" else "Убрать") else "",
                    onClick=if (editor.enabled) ({
                        if (confirm) editor.edit { hp.clear(field,row.text("uid")) } else confirm=true
                    }) else null)
                if (field=="injuries") {
                    val record=catalogue[row.text("key")]
                    val penalty=record?.facts?.get("deathPenalty").number()
                    if (penalty>0) ShareHint("Штраф к проверке смерти · +$penalty")
                    record?.data?.text("description")?.takeIf { it.isNotBlank() }?.let { RichDescription(it) }
                }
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
