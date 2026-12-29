package ru.dndshare.preview.characters

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun DamageDialog(hp:RedHealth,editor:SheetEditor,close:()->Unit) {
    val original=remember { hp }
    val stale=original.actor.values!=hp.actor.values || original.armor("body")!=hp.armor("body") ||
        original.armor("head")!=hp.armor("head")
    var text by remember { mutableStateOf("") }
    var target by remember { mutableIntStateOf(0) }
    var mode by remember { mutableIntStateOf(0) }
    var hit by remember { mutableIntStateOf(0) }
    var wear by remember { mutableIntStateOf(1) }
    val location=if(target==0) "body" else "head"
    val sp=hp.armor(location)
    val critical=hit==1
    val nonlethal=hit==2
    val amount=text.toIntOrNull()?.takeIf { it in 0..10000 }
    val change=remember(hp,amount,target,mode,wear,hit,stale) {
        if (stale || amount==null) null else
            hp.damage(amount,location,listOf("full","half","ignore")[mode],wear,critical,nonlethal)
    }
    ShareDialog(onDismissRequest=close,title={
        RedTitle("Получить урон") {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(hp.current.toString(),color=Share.colors.secondary,fontSize=15.sp)
                RedIcon(Res.drawable.lucide_chevron_right)
                Text("${change?.remaining ?: "—"} HP",fontWeight=FontWeight.Bold,color=redCoral,fontSize=17.sp)
            }
        }
    },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            ShareLabeledField(text,{ if (it.length<=5 && it.all(Char::isDigit)) text=it },"Урон до брони",
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            if (stale) ShareHint("Здоровье или защита изменились. Откройте расчёт заново.")
            else if (text.isNotBlank() && amount==null) ShareHint("Введите число от 0 до 10 000.")
            ShareEditorSegments(listOf("Тело","Голова ×"+hp.headMultiplier),target,true,{target=it}) { i,color ->
                RedIcon(if (i==0) Res.drawable.lucide_user_round else Res.drawable.lucide_skull,color)
            }
            ShareEditorSegments(listOf("Полная","Половина","Обход"),mode,true,{mode=it}) { i,color ->
                val protection=when(i) { 0->sp; 1->(sp+1)/2; else->0 }
                Text("$protection SP",color=color,fontSize=15.sp,fontWeight=FontWeight.Bold)
            }
            ShareEditorSegments(listOf("Обычный","Критический","Оглушение"),hit,true,{hit=it}) { i,color ->
                RedIcon(when(i) {
                    0->Res.drawable.lucide_crosshair
                    1->Res.drawable.lucide_skull
                    else->Res.drawable.lucide_activity
                },color)
            }
            when {
                nonlethal -> ShareHint("Не снижает HP ниже 1. Без износа и травмы.")
                mode==2 -> ShareHint("Броня и отражение урона не действуют. Износа нет.")
                else -> Counter("Износ при пробитии",wear,0..10) { wear=it }
            }
            if (change!=null) DamagePreview(change,if(target==0) 1 else hp.headMultiplier,critical)
        }
    },confirmButton={
        ShareButton({ if (change!=null) editor.apply(change.edits,close) },
            enabled=editor.enabled && change?.edits?.isNotEmpty()==true) { Text("Применить") }
    },dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}

@Composable
private fun DamagePreview(change:RedHealthChange,factor:Int,critical:Boolean) {
    Column(Modifier.fillMaxWidth().background(Share.colors.header,redPanel).padding(12.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            val formula=buildString {
                append(change.penetrating)
                if (factor>1) append(" × $factor")
                if (critical) append(" + 5")
            }
            Text("После брони · $formula",Modifier.weight(1f),fontSize=13.sp,color=Share.colors.secondary)
            Text("${change.hpLoss} урона",fontWeight=FontWeight.Bold,color=redCoral)
        }
        ShareHint("Защита ${change.protection} SP · Износ ${change.wear} SP")
        if (change.deflected>0) ShareHint("Соло отразил ${change.deflected} урона")
        if (change.criticalInjury) Text("После удара выберите критическую травму.",color=redGold,fontSize=13.sp)
    }
}
