package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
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
internal fun RedCondition(
    editor: SheetEditor,hp: RedHealth,allowed: Boolean,roll: (JsonObject)->Unit,
) {
    val resources=remember(hp) { hp.resources() }
    val tablet=LocalWindow.current==ShareWindow.Tablet
    ShareTile(Modifier.fillMaxWidth(),gap=if (tablet) 12.dp else 9.dp) {
        Text("Состояние",fontSize=24.sp,lineHeight=29.sp,fontWeight=FontWeight.Bold)
        // Keep the dialog and its tentative value mounted as the window changes width.
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),
            verticalArrangement=Arrangement.spacedBy(9.dp)) {
            for (resource in resources) key(resource.key) {
                val slot=if (tablet) Modifier.weight(1f).widthIn(min=164.dp) else Modifier.fillMaxWidth()
                ResourceInput(editor,resource,slot)
            }
        }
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
        if (editor.owner) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            ShareButton({ editor.edit { hp.startSession() } },enabled=editor.enabled) { Text("Новая сессия") }
            for ((kind,name) in listOf("initiative" to "Инициатива","death" to "Проверка смерти")) {
                if (kind=="death" && (hp.dead || hp.current>0)) continue
                ShareButton({ roll(buildJsonObject { put("kind",kind);put("title",name) }) },enabled=allowed) { Text(name) }
            }
        }
    }
}

@Composable
private fun ResourceInput(editor:SheetEditor,resource:RedResource,modifier:Modifier) {
    val n=resource.current
    val range=resource.range
    var manual by remember { mutableStateOf(false) }
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(resource.label.uppercase(),fontSize=10.sp,lineHeight=14.sp,letterSpacing=.9.sp,
            fontWeight=FontWeight.Bold,color=Share.colors.muted)
        if (editor.owner) {
            fun adjust(amount:Int) {
                val next=n+amount
                if (next !in range) manual=true else editor.edit { listOf(resource.edit(next)) }
            }
            Row(Modifier.background(Share.colors.raised,MaterialTheme.shapes.small),
                verticalAlignment=Alignment.CenterVertically) {
                ShareIconButton({ adjust(-1) },enabled=editor.enabled && n>range.first) { Text("−") }
                Text(n.toString(),Modifier.widthIn(min=36.dp).heightIn(min=40.dp)
                    .clip(MaterialTheme.shapes.small).clickable(enabled=editor.enabled,
                        onClickLabel="Ввести значение") { manual=true }.padding(7.dp),
                    fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                ShareIconButton({ adjust(1) },enabled=editor.enabled && n<range.last) { Text("+") }
            }
        } else Text(if(resource.key=="luck") "$n / "+range.last else n.toString(),fontSize=19.sp)
        if (resource.detail.isNotBlank()) ShareHint(resource.detail)
        if (resource.notice.isNotBlank()) Text(resource.notice,color=Share.colors.danger)
    }
    if (manual) {
        val original=remember { resource }
        var input by remember { mutableStateOf(n.toString()) }
        val value=input.trim().toIntOrNull()
        val valid=original==resource && value!=null && value in range && value!=n
        ShareDialog(onDismissRequest={manual=false},title={ShareHeading(resource.label)},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                ShareField(input,{input=it},Modifier.fillMaxWidth(),singleLine=true,
                    label={Text("Текущее значение")})
                ShareHint(if (original!=resource) "Лист изменился. Откройте поле ещё раз."
                    else "Допустимый диапазон от "+range.first+" до "+range.last+".")
            }
        },confirmButton={ ShareButton({
            if(valid) editor.apply(listOf(resource.edit(value))) { manual=false }
        },enabled=editor.enabled && valid) {Text("Сохранить")} },
            dismissButton={ ShareTextButton({manual=false}) { Text("Отмена") } })
    }
}

@Composable
internal fun RedProtection(editor: SheetEditor,hp: RedHealth,preview: Boolean) {
    var open by remember { mutableStateOf(false) }
    val nav = LocalNav.current
    val tablet=LocalWindow.current==ShareWindow.Tablet
    ShareTile(Modifier.fillMaxWidth(),gap=if (tablet) 16.dp else Share.sizes.small) {
        Text("Защита и здоровье",fontSize=24.sp,lineHeight=29.sp,fontWeight=FontWeight.Bold)
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            for ((key,name) in listOf("body" to "Тело","head" to "Голова"))
                Row(if(tablet) Modifier.weight(1f) else Modifier.widthIn(min=150.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(name)
                    Text(" SP " + hp.armor(key),fontSize=26.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold)
                }
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if (editor.owner) {
                ShareButton({ open=true },enabled=editor.enabled) { Text("Получить урон") }
                ShareButton({ editor.edit { hp.stabilize() } },enabled=editor.enabled && !hp.dead) { Text("Стабилизирован") }
                ShareButton({ editor.edit { hp.recover(1) } },enabled=editor.enabled && !hp.dead &&
                    hp.current in 1 until hp.stats.maximum && hp.health["stabilized"]==JsonPrimitive(true)) { Text("День восстановления") }
            }
            if (!preview) ShareButton({ nav.go(nav.current+"/print") }) { Text("Печать") }
        }
        ShareHint("Стабилизацию подтверждает ведущий после успешной проверки.")
    }
    if (open) DamageDialog(hp,editor) { open=false }
}

@Composable
private fun DamageDialog(hp: RedHealth,editor: SheetEditor,close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("body") }
    var mode by remember { mutableStateOf("full") }
    var critical by remember { mutableStateOf(false) }
    var nonlethal by remember { mutableStateOf(false) }
    var wear by remember { mutableIntStateOf(1) }
    val change = text.toIntOrNull()?.takeIf { it in 0..100000 }?.let {
        hp.damage(it,location,mode,wear,critical,nonlethal)
    }
    ShareDialog(onDismissRequest=close,title={ ShareHeading("Получить урон") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(9.dp)) {
            ShareLabeledField(text,{ text=it.filter(Char::isDigit).take(6) },"Урон")
            ScrollTabs(listOf("Тело","Голова"),if(location=="body")0 else 1) { location=if(it==0)"body" else "head" }
            ChooseRow("Защита",listOf("full" to "Полная","half" to "Половина","ignore" to "Не учитывать"),
                listOf(mode)) { mode=it }
            Counter("Износ SP",wear,0..10) { wear=it }
            Row(verticalAlignment=Alignment.CenterVertically) {
                ShareCheckbox(critical,{ critical=it },enabled=!nonlethal)
                Text("Критическое попадание")
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                ShareCheckbox(nonlethal,{ nonlethal=it;if(it)critical=false })
                Text("Несмертельный урон")
            }
            if (change!=null) {
                ShareValueRow("Защита",change.protection.toString())
                ShareValueRow("Потери HP",change.hpLoss.toString(),filled=true)
                ShareValueRow("Износ SP",change.wear.toString())
            }
        }
    },confirmButton={ ShareButton({
        if(change!=null) editor.apply(change.edits,close)
    },enabled=editor.enabled && change?.edits?.isNotEmpty()==true) { Text("Применить") } },
        dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}
