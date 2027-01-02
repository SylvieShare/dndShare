package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

internal class BagHintState {
    var active by mutableStateOf<BagHint?>(null)
}

internal class BagHint(val title:String,val entry:JsonObject,val item:CatalogueItem?,val type:ItemType?) {
    var bounds by mutableStateOf(IntRect.Zero)
}

internal val LocalBagHints=staticCompositionLocalOf<BagHintState?> { null }

internal fun bagHintPosition(cell:IntRect,area:IntSize,size:IntSize,gap:Int):IntOffset {
    val x=(cell.center.x-size.width/2).coerceIn(0,(area.width-size.width).coerceAtLeast(0))
    val y=if (cell.top>=size.height+gap) cell.top-size.height-gap else cell.bottom+gap
    return IntOffset(x,y.coerceIn(0,(area.height-size.height).coerceAtLeast(0)))
}

// Escape restores focus to the trigger. Do not treat that restoration as
// a new request to read the tooltip. Only the cell that owned the menu waits.
@Composable
internal fun allowBagHint(menu:Boolean, hovered:State<Boolean>, focused:State<Boolean>):Boolean {
    var dismissed by remember { mutableStateOf(false) }
    if (menu) SideEffect { dismissed=true }
    else if (dismissed) LaunchedEffect(Unit) {
        delay(250)
        var outside = !hovered.value
        snapshotFlow { hovered.value to focused.value }.first { (hover,focus) ->
            if (!hover) outside=true
            !hover && !focus || outside && hover
        }
        dismissed=false
    }
    return !menu && !dismissed && (hovered.value || focused.value)
}

// The cell owns the delay and anchor. The current window owns the drawing,
// so reflow never disposes a separate rendering surface under a pending frame.
@Composable
internal fun BoxScope.InventoryHint(title:String,entry:JsonObject,item:CatalogueItem?,type:ItemType?) {
    val host=LocalBagHints.current ?: return
    val hint=remember(title,entry,item,type) { BagHint(title,entry,item,type) }
    Box(Modifier.matchParentSize().onGloballyPositioned { hint.bounds=it.boundsInRoot().roundToIntRect() })
    LaunchedEffect(host,hint) {
        delay(480)
        host.active=hint
        try { awaitCancellation() } finally { if(host.active===hint) host.active=null }
    }
}

@Composable
internal fun BoxScope.InventoryHintLayer() {
    val hint=LocalBagHints.current?.active ?: return
    var origin by remember { mutableStateOf<IntOffset?>(null) }
    Layout(content={ HintCard(hint.title,hint.entry,hint.item,hint.type) },
        modifier=Modifier.matchParentSize().onGloballyPositioned { origin=it.positionInRoot().round() }
    ) { children,constraints ->
        val size=IntSize(constraints.maxWidth,constraints.maxHeight)
        val card=children.single().measure(constraints.copy(minWidth=0,minHeight=0))
        val gap=8.dp.roundToPx()
        layout(size.width,size.height) {
            val offset=origin ?: return@layout
            val cell=hint.bounds
            if (cell.width>0 && cell.height>0)
                card.place(bagHintPosition(cell.translate(-offset),size,IntSize(card.width,card.height),gap))
        }
    }
}

@Composable
private fun HintCard(title:String,entry:JsonObject,item:CatalogueItem?,type:ItemType?) {
    val details=inventoryDescription(entry,item)
    val economy=inventoryItemEconomy(item,entry,type)
    val price=inventoryPrice(economy.cost,item?.data?.text("price").orEmpty())
    val summary=listOfNotNull(price.takeIf { it.isNotBlank() },economy.weight?.let { it.toString().removeSuffix(".0")+" фн." }).joinToString(" · ")
    ShareTile(Modifier.widthIn(max=290.dp),color=Share.colors.raised,padding=PaddingValues(12.dp),gap=6.dp) {
        ShareTitle(title)
        if (details.isNotBlank()) Text(plain(details),maxLines=5,overflow=TextOverflow.Ellipsis)
        if (summary.isNotBlank()) ShareHint(summary)
    }
}
