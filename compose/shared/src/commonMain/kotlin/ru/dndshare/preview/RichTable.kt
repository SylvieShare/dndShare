package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.*
import ru.dndshare.client.character.CalculationContext
import ru.sylvieshare.ui.*

/** A single horizontally scrolling grid. Measure text at its final span
 * width and allocate enough vertical space for the whole cell. No duplicate
 * links, rolls or accessibility nodes in the positions it covers. */
@Composable
internal fun RichTable(block:RichBlock,context:CalculationContext) {
    val cells=remember(block) { block.anchors() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density=androidx.compose.ui.platform.LocalDensity.current
        val widths=remember(block,maxWidth,density) {
            val lengths=IntArray(block.columns) { 5 }
            val required=MutableList(block.columns) { 0.dp }
            for (cell in cells) {
                val value=block.rows[cell.y][cell.x]
                val n=plain(value).length/cell.width
                if (value.contains("data-rich-node")) {
                    val formula=descriptionRolls(value).filter { it.width<=InlineRollWidth }.maxOfOrNull { it.width }
                    if (formula!=null) {
                        val width=with(density) { (formula.sp.toDp()+20.dp)/cell.width }
                        for (col in cell.x until cell.right) required[col]=maxOf(required[col],width)
                    }
                }
                for (col in cell.x until cell.right) lengths[col]=maxOf(n,lengths[col])
            }
            lengths.mapIndexed { i,length ->
                maxOf(required[i],(length.coerceIn(5,35)*9+22).dp.coerceAtMost(maxWidth.coerceAtLeast(92.dp)))
            }
        }
        Layout(
            modifier=Modifier.clip(MaterialTheme.shapes.medium).horizontalScroll(rememberScrollState()),
            content={
                for (area in cells) {
                    val tint=if (block.heading && area.y==0) Share.colors.raised else Share.colors.surface
                    Box(Modifier.background(tint).border(.5.dp,Share.colors.border))
                }
                for (area in cells) {
                    val text=block.rows[area.y][area.x]
                    Column(Modifier.padding(9.dp)) {
                        if (block.heading && area.y==0) {
                            CompositionLocalProvider(LocalReadingStyle provides MaterialTheme.typography.labelLarge) {
                                RichParagraph("<strong>$text</strong>",context)
                            }
                        } else RichParagraph(text,context)
                    }
                }
            },
        ) { boxes,limits ->
            val left=IntArray(block.columns+1)
            widths.forEachIndexed { column,width -> left[column+1]=left[column]+width.roundToPx() }
            val row=IntArray(block.rows.size) { 36.dp.roundToPx() }
            val texts=cells.mapIndexed { i,area ->
                val width=left[area.right]-left[area.x]
                boxes[i+cells.size].measure(Constraints.fixedWidth(width))
            }
            for (i in cells.indices.sortedBy { cells[it].height }) {
                val area=cells[i]
                val required=texts[i].height-(area.y until area.bottom).sumOf { row[it] }
                if (required>0) row[area.bottom-1]+=required
            }
            val top=IntArray(row.size+1)
            row.forEachIndexed { i,height -> top[i+1]=top[i]+height }
            val frames=cells.mapIndexed { i,area ->
                val w=left[area.right]-left[area.x]
                val h=top[area.bottom]-top[area.y]
                boxes[i].measure(Constraints.fitPrioritizingWidth(w,w,h,h))
            }
            layout(limits.constrainWidth(left.last()),limits.constrainHeight(top.last())) {
                for ((i,area) in cells.withIndex()) frames[i].placeRelative(left[area.x],top[area.y])
                for ((i,area) in cells.withIndex()) texts[i].placeRelative(left[area.x],top[area.y])
            }
        }
    }
}

@Composable
internal fun StructureOperations(
    block:RichBlock,y:Int,x:Int,close:()->Unit,change:(RichBlock)->Unit,
) {
    val span=block.spanAt(y,x)
    ShareDialog(onDismissRequest=close,title={ ShareHeading(if (block.table) "Ячейка" else "Уровень списка") },
        text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            @Composable fun option(label:String,next:RichBlock?) {
                ShareSecondaryButton({ if (next!=null) change(next) },enabled=next!=null) { Text(label) }
            }
            if (block.table) {
                ShareHint("При объединении сохраняются обе части текста. При разделении содержимое остаётся в первой ячейке.")
                option("Объединить справа",block.mergeCell(y,x,false))
                option("Объединить снизу",block.mergeCell(y,x,true))
                option("Разделить",if (span.merged) block.splitCell(y,x) else null)
            } else {
                ShareHint("Дочерние пункты перемещаются вместе с выбранным. Уменьшить отступ можно у последнего пункта группы.")
                option("Увеличить отступ",block.indented(y,true))
                option("Уменьшить отступ",block.indented(y,false))
            }
        } },confirmButton={ ShareTextButton(close) { Text("Закрыть") } })
}
