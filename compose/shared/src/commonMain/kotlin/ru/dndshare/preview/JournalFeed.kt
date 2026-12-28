package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import ru.sylvieshare.ui.Share

/** The sheet scrolls its notes and journal together. The meeting already owns a framed surface. */
@Composable
internal fun JournalFeed(
    visible: List<Int>, ids: List<Long>, prefix: (@Composable () -> Unit)?,
    controls: @Composable ColumnScope.() -> Unit, entry: @Composable (Int) -> Unit,
) {
    val state = rememberLazyListState()
    val sheet = prefix != null
    val keys=remember(visible,ids) { visible.map { ids[it] } }
    KeepFeedPosition(state,keys,Unit,headers=if (sheet) 2 else 1)
    val inset = if (sheet) 14.dp else 0.dp
    val gap = if (sheet) Share.sizes.small else 12.dp
    val surface = Share.colors.surface
    val outline = Share.colors.outline
    // Draw one continuous frame. Read offsets in the draw pass, never during composition.
    val frame = if (!sheet) Modifier else Modifier.drawBehind {
        val info = state.layoutInfo
        val rows = info.visibleItemsInfo
        val first = rows.firstOrNull { it.index > 0 } ?: return@drawBehind
        val last = rows.last()
        val margin = 16.dp.toPx()
        val radius = 12.dp.toPx()
        val top = if (first.index == 1) margin + first.offset else -radius
        val bottom = if (last.index == info.totalItemsCount - 1) margin + last.offset + last.size else size.height + radius
        val start = Offset(margin,top)
        val area = Size(size.width - 2*margin,bottom-top)
        if (area.width <= 0 || area.height <= 0) return@drawBehind
        drawRoundRect(surface,start,area,CornerRadius(radius))
        drawRoundRect(outline,start,area,CornerRadius(radius),style=Stroke(1.dp.toPx()))
    }
    LazyColumn(
        state=state, modifier=Modifier.fillMaxSize().imePadding().then(frame),
        contentPadding=PaddingValues(if (sheet) 16.dp else 0.dp),
    ) {
        if (prefix != null) item(key="intro",contentType="intro") {
            Column(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) { prefix() }
        }
        item(key="controls",contentType="controls") {
            Column(Modifier.fillMaxWidth().padding(start=inset,end=inset,top=inset,
                bottom=if (visible.isEmpty()) inset else gap),verticalArrangement=Arrangement.spacedBy(gap),content=controls)
        }
        items(visible.size,key={ ids[visible[it]] },contentType={ "entry" }) { position ->
            Box(Modifier.fillMaxWidth().padding(start=inset,end=inset,
                bottom=if (position==visible.lastIndex) inset else gap)) { entry(visible[position]) }
        }
    }
}
