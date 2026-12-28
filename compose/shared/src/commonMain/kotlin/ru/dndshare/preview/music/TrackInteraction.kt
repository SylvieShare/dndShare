package ru.dndshare.preview.music

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*
import kotlin.math.*

internal fun trackRange(rows: List<Track>,anchor: Long?,target: Long): Set<Long> {
    val end = rows.indexOfFirst { it.id==target }
    if (end<0) return emptySet()
    val start = rows.indexOfFirst { it.id==anchor }.takeIf { it>=0 } ?: end
    return rows.subList(min(start,end),max(start,end)+1).mapTo(linkedSetOf()) { it.id }
}

@Composable
internal fun MiniPlayer(player: Playback,open: () -> Unit) {
    player.transmission?.let { ShareTextButton(open) { Text(it) } }
    if (player.state.trackId==null || player.phase==AudioPhase.Idle) return
    Row(Modifier.fillMaxWidth().background(Share.colors.surface).padding(horizontal=10.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).clickable(onClickLabel="Перейти к музыке",onClick=open)) {
            Text(player.currentName ?: "Музыка",maxLines=1,overflow=TextOverflow.Ellipsis)
            ShareHint((if (player.broadcasting) "Игрокам · " else "")+clock(player.state.positionSec)+" / "+clock(player.duration))
        }
        ShareTextButton(player::toggle,enabled=player.phase!=AudioPhase.Loading) {
            Text(if (player.phase==AudioPhase.Playing) "Пауза" else "Играть")
        }
        ShareIconButton({ player.skip(1) },enabled=player.phase!=AudioPhase.Loading) {
            Icon(painterResource(Res.drawable.lucide_chevron_right),"Следующий трек")
        }
        ShareIconButton(player::stop) { Icon(painterResource(Res.drawable.lucide_x),"Остановить") }
    }
}

internal class AlbumDrag(val state: LazyListState) {
    var from by mutableIntStateOf(-1)
        private set
    var to by mutableIntStateOf(-1)
        private set
    var pointer by mutableFloatStateOf(0f)
        private set
    val moving get() = from>=0
    fun start(index: Int) {
        val row = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index==index } ?: return
        from=index
        to=index
        pointer=row.offset+row.size/2f
    }
    fun shift(dy: Float) {
        if (!moving) return
        val visible = state.layoutInfo
        pointer=(pointer+dy).coerceIn(visible.viewportStartOffset.toFloat(),visible.viewportEndOffset.toFloat())
        to=visible.visibleItemsInfo.minByOrNull { abs(it.offset+it.size/2f-pointer) }?.index ?: from
    }
    fun cancel() { from=-1;to=-1 }
    fun finish(commit: (Int,Int)->Unit) {
        val a=from
        val b=to
        cancel()
        if (a>=0 && b>=0 && a!=b) commit(a,b)
    }
}

/** Input lives on the scroll container. During auto-scroll the original row can leave composition. */
@Composable
internal fun Modifier.albumDrag(drag: AlbumDrag,enabled: Boolean,commit: (Int,Int)->Unit): Modifier {
    if (!enabled) return this
    val submit by rememberUpdatedState(commit)
    val density = LocalDensity.current
    LaunchedEffect(drag,drag.moving,density) {
        if (!drag.moving) return@LaunchedEffect
        val margin = with(density) { 42.dp.toPx() }
        while (drag.moving) {
            val info=drag.state.layoutInfo
            val top=info.viewportStartOffset+margin
            val bottom=info.viewportEndOffset-margin
            val amount=when {
                drag.pointer<top -> drag.pointer-top
                drag.pointer>bottom -> drag.pointer-bottom
                else -> 0f
            }
            if (amount!=0f) {
                drag.state.scrollBy(amount*.32f)
                drag.shift(0f)
            }
            delay(24)
        }
    }
    DisposableEffect(drag) { onDispose(drag::cancel) }
    return pointerInput(drag) {
        detectDragGesturesAfterLongPress(onDragStart={ position ->
            val info = drag.state.layoutInfo
            val y=position.y-info.beforeContentPadding
            val origin=info.visibleItemsInfo.firstOrNull { y>=it.offset && y<it.offset+it.size }
            if (origin!=null) drag.start(origin.index)
        },onDragEnd={ drag.finish(submit) },onDragCancel=drag::cancel) { change,amount ->
            change.consume()
            drag.shift(amount.y)
        }
    }
}
