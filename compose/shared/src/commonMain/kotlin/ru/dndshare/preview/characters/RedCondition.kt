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
internal fun RedCondition(
    editor: SheetEditor,hp: RedHealth,allowed: Boolean,roll: (JsonObject)->Unit,
) {
    val actor = hp.actor
    val values = actor.values
    ShareTile(Modifier.fillMaxWidth(),gap=12.dp) {
        ShareHeading("Состояние")
        for ((key,label) in listOf("health" to "Здоровье","humanity" to "Человечность","luck" to "Удача")) {
            val n = values[key].objectValue()["current"].number()
            Kicker(label)
            if (editor.enabled) {
                val range = when(key) {
                    "luck" -> 0..values["stats"].objectValue()["LUCK"].number().coerceAtLeast(0)
                    "humanity" -> -1000..1000
                    else -> 0..1000
                }
                Row(Modifier.background(Share.colors.raised,MaterialTheme.shapes.small),
                    verticalAlignment=Alignment.CenterVertically) {
                    ShareIconButton({ editor.set(listOf(key,"current"),JsonPrimitive(n-1)) },enabled=n>range.first) { Text("−") }
                    Text(n.toString(),fontWeight=FontWeight.Bold)
                    ShareIconButton({ editor.set(listOf(key,"current"),JsonPrimitive(n+1)) },enabled=n<range.last) { Text("+") }
                }
            } else Text(n.toString(),fontSize=19.sp)
            if (key=="health") ShareHint("Из " + hp.stats.maximum + " · " + hp.stats.condition)
            if (key=="humanity") ShareHint("Максимум " + RedImplants(actor).cap + " · EMP " + hp.stats.score("EMP"))
        }
        if (hp.dead) Text("Персонаж погиб",color=Share.colors.danger)
        if (editor.owner) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            ShareButton({ editor.edit { hp.startSession() } },enabled=editor.enabled) { Text("Новая сессия") }
            for ((kind,name) in listOf("initiative" to "Инициатива","death" to "Спасбросок от смерти")) {
                if (kind=="death" && (hp.dead || hp.current>0)) continue
                ShareButton({ roll(buildJsonObject { put("kind",kind);put("title",name) }) },enabled=allowed) { Text(name) }
            }
        }
    }
}

@Composable
internal fun RedProtection(editor: SheetEditor,hp: RedHealth,preview: Boolean) {
    var open by remember { mutableStateOf(false) }
    val nav = LocalNav.current
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading("Защита и здоровье")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            for ((key,name) in listOf("body" to "Тело","head" to "Голова")) Column(Modifier.weight(1f)) {
                Text(name)
                Text("SP " + hp.armor(key),fontSize=26.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold)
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
