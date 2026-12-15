package ru.dndshare.preview.characters

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.WireJson
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Serializable
internal data class TurnEntry(val id:String,val title:String,val icon:String,val tone:String,val summary:String,
                              val cost:String,val details:List<String>,val example:String?=null)

@Serializable
internal data class TurnReference(val entries:List<TurnEntry>,val source:String)

private fun turnIcon(key:String)=when(key) {
    "swords" -> Res.drawable.lucide_swords
    "footprints" -> Res.drawable.lucide_footprints
    "sparkles" -> Res.drawable.lucide_sparkles
    "zap" -> Res.drawable.lucide_zap
    "exit" -> Res.drawable.lucide_door_open
    "shield" -> Res.drawable.lucide_shield
    "help" -> Res.drawable.lucide_hand_helping
    "eye-off" -> Res.drawable.lucide_eye_off
    "hourglass" -> Res.drawable.lucide_hourglass
    "search" -> Res.drawable.lucide_search
    "book" -> Res.drawable.lucide_book_open
    "message" -> Res.drawable.lucide_message_circle
    "package" -> Res.drawable.lucide_package_open
    else -> Res.drawable.lucide_lightbulb
}

@Composable
private fun TurnEntry.tint():Color=when(tone) {
    "warning" -> Share.colors.warning
    "danger" -> Share.colors.danger
    "info" -> Share.colors.info
    "success" -> Share.colors.success
    else -> Share.colors.highlight
}

@Composable
private fun TurnEntry.Description() {
    Text(title,color=Share.colors.text,fontSize=14.sp,fontWeight=FontWeight.Bold,lineHeight=19.sp)
    Text(summary,color=Share.colors.secondary,fontSize=13.sp,lineHeight=18.sp)
}

@Composable
private fun TurnRows(rows:List<TurnEntry>,compact:Boolean,open:(String)->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns=when {
            compact -> if (maxWidth>=680.dp) 4 else 2
            maxWidth>=880.dp -> 3
            maxWidth>=510.dp -> 2
            else -> 1
        }
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            for (group in rows.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    for(entry in group) {
                        val tone=entry.tint()
                        ShareTile(Modifier.weight(1f).fillMaxHeight(),color=if (compact) tone.copy(alpha=.12f) else Share.colors.raised,
                            onClick={open(entry.id)},padding=PaddingValues(12.dp),gap=5.dp) {
                            if (compact) {
                                Icon(painterResource(turnIcon(entry.icon)),null,Modifier.size(21.dp),tint=tone)
                                entry.Description()
                            } else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.size(36.dp).background(tone.copy(alpha=.12f),MaterialTheme.shapes.medium),
                                    contentAlignment=Alignment.Center) {
                                    Icon(painterResource(turnIcon(entry.icon)),null,Modifier.size(20.dp),tint=tone)
                                }
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) { entry.Description() }
                                Icon(painterResource(Res.drawable.lucide_chevron_right),null,Modifier.size(16.dp),tint=Share.colors.muted)
                            }
                        }
                    }
                    repeat(columns-group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun QuickRules(edition:String) {
    val nav=LocalNav.current
    val version=if(edition=="2024") "2024" else "2014"
    val guide=rememberRequest(version) {
        WireJson.decodeFromString<TurnReference>(Res.readBytes("files/turn-$version.json").decodeToString())
    }
    var selected by rememberSaveable(version) { mutableStateOf<String?>(null) }
    Loaded(guide) { reference ->
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Kicker("Памятка игрока")
                Display("Твой ход",30f)
            }
            ShareChip(false,{nav.go("/rules/dnd5e/$version")}) { Text("D&D $version") }
        }
        Text("Двигайся, действуй и помогай группе. Нажми на карточку, чтобы узнать подробности.",
            color=Share.colors.secondary,fontSize=14.sp,lineHeight=21.sp)
        val rows=reference.entries
        TurnRows(rows.take(4),true) {selected=it}
        FlowRow(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("На что потратить действие",fontWeight=FontWeight.Bold,fontSize=15.sp)
            ShareHint("Выбери один вариант")
        }
        TurnRows(rows.drop(4).dropLast(1),false) {selected=it}
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(Res.drawable.lucide_message_circle),null,Modifier.size(18.dp),tint=Share.colors.muted)
            ShareHint("Короткая реплика и одно простое взаимодействие с предметом обычно не требуют отдельного действия.")
        }
        TurnRows(rows.takeLast(1),false) {selected=it}
        ShareHint("Общие варианты хода. Состояния и особенности персонажа могут менять доступные действия.")
        val active=rows.find { it.id==selected }
        if(active!=null) {
            val browser=LocalUriHandler.current
            ShareDialog(onDismissRequest={selected=null},title={ShareHeading(active.title)},text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text(active.cost,color=active.tint(),fontWeight=FontWeight.SemiBold)
                    for (line in active.details) Text(line)
                    active.example?.takeIf(String::isNotBlank)?.let { sample->
                        ShareTile(Modifier.fillMaxWidth()) {
                            Text("Например",fontWeight=FontWeight.SemiBold)
                            Text(sample)
                        }
                    }
                    ShareTextButton({browser.openUri(reference.source)}) { Text("Правила D&D $version ↗") }
                }
            },confirmButton={ShareButton({selected=null}) { Text("Закрыть") }})
        }
    }
    if(version=="2014") {
        ShareHeading("Связанные правила")
        for ((slug,label) in listOf("combat-turn" to "Ход в бою","checks" to "Проверки","health" to "Здоровье",
            "spellcasting" to "Заклинания","conditions" to "Состояния")) {
            ShareValueRow(label,"›",filled=true,onClick={ nav.go("/rules/dnd5e/2014/"+slug) })
        }
    }
}
