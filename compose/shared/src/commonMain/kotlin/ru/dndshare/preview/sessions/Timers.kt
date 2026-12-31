package ru.dndshare.preview.sessions

import ru.dndshare.preview.*

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import kotlin.time.TimeSource

internal class TimerSnapshot(val doc:JsonObject, val origin:kotlin.time.TimeMark=TimeSource.Monotonic.markNow()) {
    val rows=doc["timers"].arrayValue().filterIsInstance<JsonObject>()
    val broadcast=rows.filter { it["broadcast"]==JsonPrimitive(true) }
    val server=doc.text("serverTime").toLongOrNull()
}

// Like the previous client, align the server time with the midpoint
// of the round trip, then use a monotonic clock for the visible countdown.
internal suspend fun readTimers(read:suspend ()->JsonObject):TimerSnapshot {
    val sent=TimeSource.Monotonic.markNow()
    val doc=read()
    return TimerSnapshot(doc,sent+sent.elapsedNow()/2)
}

internal class TimerDeck(val view:SessionView,val repo:Sessions,val request:Request<TimerSnapshot>,val action:Action) {
    val id=view.session.uuid
    var headerHeight by mutableIntStateOf(0)
    var listing by mutableStateOf(false)
    var input by mutableStateOf(TimerInput())
    var deleting by mutableStateOf<String?>(null)
    fun change(block:suspend Sessions.()->Unit) = action.run {
        repo.block()
        request.retry()
    }
}

@Composable
internal fun rememberTimers(view:SessionView):TimerDeck {
    val repo=LocalSpace.current.sessions
    val action=rememberAction()
    val id=view.session.uuid
    val request=rememberForegroundRequest(repo,id,paused=action.busy) { readTimers { repo.timers(id) } }
    return remember(request) { TimerDeck(view,repo,request,action) }
}

@Composable
internal fun Timers(deck:TimerDeck) {
    DisposableEffect(deck) {
        deck.listing=true
        onDispose { deck.listing=false;deck.input=deck.input.copy(broadcast=false) }
    }
    val request=deck.request
    TimerComposer(deck)
    Loaded(request) { snapshot ->
        val elapsed=timerElapsed(snapshot)
        for (row in snapshot.rows) key(row.text("id")) {
            ShareTile(Modifier.fillMaxWidth()) {
                TimerContent(deck,row,timerLeft(row,snapshot.server,elapsed))
            }
        }
    }
}

internal data class TimerInput(
    val name:String="", val minutes:String="5", val seconds:String="0", val broadcast:Boolean=false,
) {
    val duration:Int? get() {
        val m=minutes.ifEmpty { "0" }.toIntOrNull()?.takeIf { it in 0..1440 } ?: return null
        val s=seconds.ifEmpty { "0" }.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        return (m*60+s).takeIf { it in 5..86400 }
    }
    fun preset(value:Int)=copy(minutes=value.toString(),seconds="0")
    fun submitted()=copy(name="",broadcast=false)
}

@Composable
internal fun TimerTrigger(deck:TimerDeck,modifier:Modifier,listing:()->Unit) {
    var open by remember(deck) { mutableStateOf(false) }
    val snapshot=deck.request.value
    val count=snapshot?.rows?.size ?: 0
    val foreground=LocalForeground.current
    val expired by produceState(false,snapshot,foreground) {
        value=false
        if(snapshot!=null && foreground){
            val remaining=snapshot.rows.mapNotNull { row ->
                val left=timerLeft(row,snapshot.server,snapshot.origin.elapsedNow().inWholeMilliseconds)
                left.takeIf { it==0L || row["paused"]!=JsonPrimitive(true) }
            }.minOrNull()
            if(remaining!=null) {
                delay(remaining)
                value=true
            }
        }
    }
    Box {
        ShareIconButton({ open=true },modifier) {
            BadgedBox(badge={
                if(count>0) Badge(containerColor=if(expired) Share.colors.danger else Share.colors.accent,
                    contentColor=Share.colors.onAccent) { Text(count.toString()) }
            }) {
                Icon(painterResource(Res.drawable.lucide_clock_3),"Таймеры",Modifier.size(21.dp),
                    tint=when {
                        expired -> Share.colors.danger
                        open || count>0 || deck.listing -> Share.colors.highlight
                        else -> Share.colors.secondary
                    })
            }
        }
        if(open) ShareActionMenu({
            open=false
            deck.input=deck.input.copy(broadcast=false)
        },width=350.dp,maxHeight=560.dp) {
            Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                TimerComposer(deck)
                if(!deck.listing) ShareTextButton({
                    open=false
                    deck.input=deck.input.copy(broadcast=false)
                    listing()
                },Modifier.fillMaxWidth(),enabled=!deck.action.busy) {
                    Text(if(count>0)"Все таймеры · $count" else "Все таймеры")
                }
            }
        }
    }
}

@Composable
private fun TimerComposer(deck:TimerDeck) {
    val input=deck.input
    val action=deck.action
    val count=deck.request.value?.rows?.size
    val canEdit=!action.busy && !LocalOffline.current
    val duration=input.duration
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
        Icon(painterResource(Res.drawable.lucide_clock_3),null,Modifier.size(20.dp),tint=Share.colors.highlight)
        Text("Новый отсчёт",Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
        if(duration!=null) Text(timerCaption(duration*1000L),color=Share.colors.highlight,fontWeight=FontWeight.Bold)
    }
    ShareField(input.name,{deck.input=deck.input.copy(name=it.take(160))},Modifier.fillMaxWidth(),enabled=canEdit,
        singleLine=true,label={Text("Описание")},placeholder={Text("До прибытия стражи")})
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        val keyboard=KeyboardOptions(keyboardType=KeyboardType.Number)
        ShareField(input.minutes,{deck.input=deck.input.copy(minutes=it.filter { c->c in '0'..'9' }.take(6))},
            Modifier.weight(1f),enabled=canEdit,keyboardOptions=keyboard,singleLine=true,label={Text("Минуты")})
        Text(":",fontWeight=FontWeight.Bold)
        ShareField(input.seconds,{deck.input=deck.input.copy(seconds=it.filter { c->c in '0'..'9' }.take(4))},
            Modifier.weight(1f),enabled=canEdit,keyboardOptions=keyboard,singleLine=true,label={Text("Секунды")})
    }
    if(duration==null) ShareHint("От 5 секунд до 24 часов. В поле секунд укажите число от 0 до 59.")
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        for(minutes in listOf(1,5,10,30)) {
            ShareTile(Modifier.weight(1f),onClick={deck.input=input.preset(minutes)},enabled=canEdit,
                selected=duration==minutes*60,framed=true,padding=PaddingValues(horizontal=2.dp,vertical=10.dp)) {
                Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                    Text("$minutes мин",fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Icon(painterResource(Res.drawable.lucide_eye),null,Modifier.size(17.dp),
            tint=if(input.broadcast)Share.colors.highlight else Share.colors.muted)
        Column(Modifier.weight(1f)){
            Text("Показывать игрокам",fontWeight=FontWeight.SemiBold)
            ShareHint("Только этот таймер")
        }
        ShareSwitch(input.broadcast,{deck.input=deck.input.copy(broadcast=it)},enabled=canEdit)
    }
    if(count!=null && count>=12) ShareHint("Уберите один из 12 таймеров, чтобы запустить новый.")
    if(!deck.listing) deck.request.failure?.let { ShareTextButton(deck.request::retry) { Text("Обновить таймеры") } }
    ShareButton({ deck.change {
        createTimer(deck.id,input.name.trim(),requireNotNull(duration),input.broadcast)
        deck.input=input.submitted()
    } },Modifier.fillMaxWidth(),enabled=canEdit && input.name.isNotBlank() && duration!=null &&
        count!=null && count<12,busy=action.busy) { Text("Запустить таймер") }
    Feedback(action)
}
