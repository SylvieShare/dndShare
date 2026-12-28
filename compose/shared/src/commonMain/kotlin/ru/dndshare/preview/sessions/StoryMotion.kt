package ru.dndshare.preview.sessions

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.dndshare.preview.LocalReducedMotion
import ru.sylvieshare.ui.*

internal data class StoryLevel(val chapter:Long?,val scene:Long?) {
    val depth get()=if (scene!=null) 2 else if (chapter!=null) 1 else 0
    val node get()=scene ?: chapter
}

private class LastGraph {
    var level:StoryLevel?=null
    var buffer=0
}

/**
 * Keep only the drawn frame while the next graph loads. Its editor, focus handlers and network
 * effects are disposed immediately. The buffers live only as long as this master workspace.
 */
@Composable
internal fun StoryTransition(level:StoryLevel,ready:Boolean,failed:Boolean,state:StoryCanvasState,
                             content:@Composable ColumnScope.()->Unit) {
    val last=remember(state) { LastGraph() }
    val first=rememberGraphicsLayer()
    val second=rememberGraphicsLayer()
    val old=remember(state,level) { last.level }
    val index=remember(state,level) { 1-last.buffer }
    val current=if (index==0) first else second
    val previous=if (index==0) second else first
    val forward=old!=null && level.depth>old.depth
    val origin=remember(level,state) { state.anchor(level.node) }
    val reduced=LocalReducedMotion.current
    val duration=Share.interaction.navigation
    val changed=old!=null && old!=level
    val motion=remember(state,level) { Animatable(if (changed) 0f else 1f) }
    var waiting by remember(state,level) { mutableStateOf(false) }
    LaunchedEffect(motion,ready,failed,reduced) {
        waiting=false
        if (!changed || failed || reduced) motion.snapTo(1f)
        else if (ready) {
            motion.animateTo(1f,tween(duration,easing=FastOutSlowInEasing))
        } else {
            delay(180)
            waiting=true
        }
    }
    val background=Share.colors.background
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Column(Modifier.fillMaxSize().drawWithContent {
            if (failed) last.level=null
            if (failed || (!ready && last.level==null)) {
                drawContent()
                return@drawWithContent
            }
            val progress=if (!ready) 0f else if (reduced) 1f else motion.value
            if (ready) {
                current.record {
                    drawRect(background)
                    this@drawWithContent.drawContent()
                }
                last.level=level
                last.buffer=index
            }
            if (progress<1f) {
                previous.alpha=1f
                val sizeFactor=if (forward) 1f+.18f*progress else 1f-.09f*progress
                previous.scaleX=sizeFactor
                previous.scaleY=sizeFactor
                val anchor=if (forward) origin else Offset(.5f,.5f)
                previous.pivotOffset=Offset(size.width*anchor.x,size.height*anchor.y)
                drawLayer(previous)
            }
            if (ready) {
                current.alpha=progress
                val factor=if (forward) .94f+.06f*progress else 1f+.12f*(1f-progress)
                current.scaleX=factor
                current.scaleY=factor
                val anchor=if (forward) Offset(.5f,.5f) else state.anchor(old?.node)
                current.pivotOffset=Offset(size.width*anchor.x,size.height*anchor.y)
                drawLayer(current)
            }
        },content=content)
        if (waiting && !ready && !failed) ShareSpinner(Modifier.align(androidx.compose.ui.Alignment.Center).size(28.dp))
    }
}
