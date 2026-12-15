package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import ru.dndshare.client.session.*
import ru.sylvieshare.ui.Share
import kotlin.math.*

internal data class BlockSizePreview(val id:Long,val width:Int)

/** Kept outside the scaled card. Movement is in viewport pixels and is
 * converted to the document exactly once. Pointer cancellation never saves. */
@Composable
internal fun BlockWidthHandle(
    id:Long,label:String,edge:Offset,heightPx:Float,zoom:Float,base:Int,shown:Int,dragging:Boolean,
    epoch:Int,preview:(Int?)->Unit,save:(Int)->Unit,
) {
    val update by rememberUpdatedState(preview)
    val commit by rememberUpdatedState(save)
    val tint=Share.colors.highlight
    val height=with(androidx.compose.ui.platform.LocalDensity.current) { heightPx.toDp() }
    val hitHeight=(height-36.dp).coerceIn(minOf(height,38.dp),height)
    Box(Modifier.offset { IntOffset((edge.x-11.dp.toPx()).roundToInt(),(edge.y-hitHeight.toPx()/2).roundToInt()) }
        .size(22.dp,hitHeight)
        .semantics {
            contentDescription="Ширина блока «"+label+"»"
            stateDescription=shown.toString()
            progressBarRangeInfo=ProgressBarRangeInfo(shown.toFloat(),
                blockWidthRange.first.toFloat()..blockWidthRange.last.toFloat(),blockWidthRange.count()-2)
            setProgress { value ->
                val width=value.takeIf { it.isFinite() }?.roundToInt()?.coerceIn(blockWidthRange)
                if (width==null || width==base || dragging) false else { commit(width);true }
            }
        }
        .pointerHoverIcon(PointerIcon.Hand)
        .pointerInput(id,base,epoch,zoom) {
            awaitEachGesture {
                val down=awaitFirstDown()
                down.consume()
                var dx=0f
                var moved=false
                var target=base
                try {
                    update(base)
                    while (true) {
                        val event=awaitPointerEvent()
                        val change=event.changes.singleOrNull { it.id==down.id } ?: break
                        if (change.isConsumed || event.changes.any { it.id!=down.id && it.pressed }) break
                        dx+=change.positionChange().x
                        change.consume()
                        if (!moved && abs(dx)>2.dp.toPx()) moved=true
                        if (moved) {
                            target=draggedBlockWidth(base,dx/density,zoom)
                            update(target)
                        }
                        if (!change.pressed) {
                            if (moved && target!=base && event.type==PointerEventType.Release) commit(target)
                            break
                        }
                    }
                } finally { update(null) }
            }
        },contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val dy=minOf(17.dp.toPx(),size.height*.4f)
            drawLine(tint.copy(alpha=if (dragging) 1f else .62f),
                center-Offset(0f,dy),center+Offset(0f,dy),3.dp.toPx(),StrokeCap.Round)
        }
    }
}
