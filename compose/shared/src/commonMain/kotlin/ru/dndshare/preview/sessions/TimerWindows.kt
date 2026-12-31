package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*
import kotlin.math.roundToInt

@Composable
internal fun timerElapsed(snapshot:TimerSnapshot):Long {
    val foreground=LocalForeground.current
    var elapsed by remember(snapshot) { mutableLongStateOf(snapshot.origin.elapsedNow().inWholeMilliseconds) }
    LaunchedEffect(snapshot,foreground) {
        if (foreground) while (snapshot.rows.any { it["paused"]!=JsonPrimitive(true) && timerLeft(it,snapshot.server,elapsed)>0 }) {
            elapsed=snapshot.origin.elapsedNow().inWholeMilliseconds
            delay(250)
        }
    }
    return elapsed
}

internal fun BoardPoint.inFrame(width:Float,height:Float,w:Float,h:Float,header:Float=0f):BoardPoint {
    val top=header+10f
    return BoardPoint(x.coerceIn(10f,(width-w-10f).coerceAtLeast(10f)),
        y.coerceIn(top,(height-h-10f).coerceAtLeast(top)))
}

@Composable
internal fun TimerWindows(deck:TimerDeck) {
    val storage=LocalSpace.current.timerPositions
    val snapshot=deck.request.value ?: return
    val ids=snapshot.rows.mapTo(linkedSetOf()) { it.text("id") }
    val positions=rememberRequest(deck,ids) { if (ids.isEmpty()) emptyMap() else storage.read(deck.view,ids) }
    val moved=remember(deck) { mutableStateMapOf<String,BoardPoint>() }
    val minimized=remember(deck) { mutableStateMapOf<String,Boolean>() }
    var top by remember(deck) { mutableStateOf("") }
    val save=rememberAction()
    var dismissed by remember(deck.request.failure) { mutableStateOf(false) }
    val currentIds by rememberUpdatedState(ids)
    LaunchedEffect(ids) {
        moved.keys.toList().filterNot { it in ids }.forEach { moved.remove(it) }
        minimized.keys.toList().filterNot { it in ids }.forEach { minimized.remove(it) }
        if (deck.deleting !in ids) deck.deleting=null
    }
    deck.deleting?.let { timer ->
        ShareDialog(onDismissRequest={ deck.deleting=null },title={ ShareHeading("Удалить таймер?") },
            text={ Text("Отсчёт остановится и исчезнет с экрана игроков.") },
            confirmButton={ ShareButton({ deck.change {
                deleteTimer(deck.id,timer)
                deck.deleting=null
            } },busy=deck.action.busy,destructive=true) { Text("Удалить") } },
            dismissButton={ ShareTextButton({ deck.deleting=null }) { Text("Отмена") } })
    }
    if (deck.listing || ids.isEmpty()) return
    val elapsed=timerElapsed(snapshot)
    val density=LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width=maxWidth.value
        val height=maxHeight.value
        val header=deck.headerHeight/density
        if(header<=0f || height-header<68f)return@BoxWithConstraints
        val compact=width<600f
        val cardWidth=(width-20f).coerceIn(1f,306f)
        snapshot.rows.forEachIndexed { index,row ->
            val id=row.text("id")
            key(id) {
                val small=minimized[id] ?: compact
                val w=if (small) minOf(226f,cardWidth) else cardWidth
                var h by remember(small) { mutableFloatStateOf(if (small) 58f else 188f) }
                val start=BoardPoint(width-w-14f,header+10f+index*(if(compact) 64f else 198f))
                val point=(moved[id] ?: positions.value?.get(id) ?: start).inFrame(width,height,w,h,header)
                val latest by rememberUpdatedState(point)
                val drag=Modifier.pointerInput(id,width,height,w,h,density,header) {
                    var current=latest
                    detectDragGestures(onDragStart={ top=id;current=latest },
                        onDragEnd={
                            val final=current
                            save.run { storage.move(deck.view,currentIds,id,final) }
                        },
                        onDragCancel={ moved[id]=current }
                    ) { change,delta ->
                        change.consume()
                        current=BoardPoint(current.x+delta.x/density,current.y+delta.y/density).inFrame(width,height,w,h,header)
                        moved[id]=current
                    }
                }
                ShareTile(Modifier.offset { IntOffset((point.x*density).roundToInt(),(point.y*density).roundToInt()) }
                    .width(w.dp).heightIn(max=(height-header-20f).coerceAtLeast(1f).dp)
                    .onSizeChanged { h=it.height/density }.zIndex(if(top==id) 20f else index.toFloat()),
                    framed=true,padding=PaddingValues(horizontal=10.dp,vertical=5.dp),gap=0.dp) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        TimerContent(deck,row,timerLeft(row,snapshot.server,elapsed),small,drag) {
                            top=id
                            minimized[id]=!small
                        }
                    }
                }
            }
        }
        if (deck.action.error!=null || save.error!=null || (deck.request.failure!=null && !dismissed)) {
            ShareTile(Modifier.align(Alignment.BottomCenter).zIndex(25f),framed=true) {
                Feedback(deck.action)
                Feedback(save)
                deck.request.failure?.let { ShareTextButton(deck.request::retry) { Text("Обновить таймеры") } }
                ShareTextButton({ deck.action.error=null;save.error=null;dismissed=true }) { Text("Закрыть") }
            }
        }
    }
}

@Composable
internal fun TimerContent(deck:TimerDeck,row:JsonObject,left:Long,small:Boolean=false,
                          drag:Modifier=Modifier,toggle:(()->Unit)?=null) {
    val id=row.text("id")
    val paused=row["paused"]==JsonPrimitive(true)
    val public=row["broadcast"]==JsonPrimitive(true)
    val active=!deck.action.busy && !LocalOffline.current
    val color=when { left<=0 -> Share.colors.danger;paused -> Share.colors.muted;else -> Share.colors.highlight }
    Row(Modifier.fillMaxWidth().then(drag),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(row.text("description"),maxLines=if(small) 1 else 2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
            if (small) {
                val caption=when { left<=0 -> "Время вышло";paused -> timerCaption(left)+" · Пауза";else -> timerCaption(left) }
                Text(caption,color=color,fontWeight=FontWeight.Bold,maxLines=1)
            }
        }
        if (public) Icon(painterResource(Res.drawable.lucide_eye),"На экране игроков",Modifier.size(18.dp),tint=Share.colors.highlight)
        if (toggle!=null) ShareIconButton(toggle) {
            Icon(painterResource(Res.drawable.lucide_chevron_right),if(small) "Развернуть" else "Свернуть",
                Modifier.size(18.dp).rotate(if(small)90f else -90f))
        }
    }
    if (small) return
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(timerCaption(left),color=color,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        if (left>0) ShareTextButton({ deck.change { pauseTimer(deck.id,id,!paused) } },enabled=active) {
            Text(if (paused) "Продолжить" else "Пауза")
        } else Text("Время вышло",color=color)
        ShareIconButton({ deck.deleting=id },enabled=active) {
            Icon(painterResource(Res.drawable.lucide_trash),"Удалить таймер",Modifier.size(17.dp),tint=Share.colors.muted)
        }
    }
    val total=row.text("durationMs").toLongOrNull()?.coerceAtLeast(1L) ?: 1L
    Box(Modifier.fillMaxWidth().height(3.dp).background(Share.colors.raised)) {
        Box(Modifier.fillMaxWidth((1f-left.toFloat()/total).coerceIn(0f,1f)).fillMaxHeight().background(color))
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        for (minutes in listOf(-5,-1,1,5)) {
            ShareTextButton({ deck.change { adjustTimer(deck.id,id,minutes*60) } },
                enabled=active && (minutes>0 || left>0),modifier=Modifier.weight(1f)) {
                Text((if(minutes>0) "+" else "−")+kotlin.math.abs(minutes)+" мин",fontSize=12.sp,maxLines=1)
            }
        }
    }
}
