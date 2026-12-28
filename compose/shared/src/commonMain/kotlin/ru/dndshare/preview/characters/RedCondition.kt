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
internal fun ResourceDialog(editor:SheetEditor,resource:RedResource,original:RedResource,close:()->Unit) {
    val n=resource.current
    val range=resource.range
    var input by remember { mutableStateOf(n.toString()) }
    val value=input.trim().toIntOrNull()
    val valid=original==resource && value!=null && value in range && value!=n
    ShareDialog(onDismissRequest={close()},title={ShareHeading(resource.label)},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ShareField(input,{input=it},Modifier.fillMaxWidth(),singleLine=true,
                label={Text("Текущее значение")})
            ShareHint(if (original!=resource) "Лист изменился. Откройте поле ещё раз."
                else "Допустимый диапазон от "+range.first+" до "+range.last+".")
        }
    },confirmButton={ ShareButton({
        if(valid) editor.apply(listOf(resource.edit(value))) { close() }
    },enabled=editor.enabled && valid) {Text("Сохранить")} },
        dismissButton={ ShareTextButton({close()}) { Text("Отмена") } })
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
internal fun DamageDialog(hp: RedHealth,editor: SheetEditor,close: () -> Unit) {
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

@Composable
internal fun ReviveRed(editor: SheetEditor, hp: RedHealth, allowed: Boolean) {
    var original by remember { mutableStateOf<RedHealth?>(null) }
    ShareButton({ original = hp }, enabled = allowed) { Text("Воскресить") }
    val before = original ?: return
    val stale = before.health != hp.health || before.stats.maximum != hp.stats.maximum
    var input by remember { mutableStateOf("1") }
    val amount = input.toIntOrNull()
    val valid = !stale && amount != null && amount in 1..hp.stats.maximum
    ShareDialog(onDismissRequest = { original = null }, title = { ShareHeading("Воскресить персонажа?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareLabeledField(input, { input = it.filter(Char::isDigit).take(7) }, "Хиты после возвращения",
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                ShareHint(if (stale) "Здоровье изменилось. Откройте окно заново."
                    else "От 1 до ${hp.stats.maximum}. Штраф проверок смерти сбросится. Травмы сохранятся.")
            }
        },
        confirmButton = { ShareButton({
            if (valid) editor.checked({ original = null }) { hp.revive(requireNotNull(amount)) }
        }, enabled = allowed && valid) { Text("Воскресить") } },
        dismissButton = { ShareTextButton({ original = null }) { Text("Отмена") } })
}
