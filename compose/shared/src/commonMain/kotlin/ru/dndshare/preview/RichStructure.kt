package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.CalculationContext
import ru.sylvieshare.ui.*

/** Render cells independently so references, rolls and formula context still work. */
@Composable
internal fun RichGroupView(block:RichBlock,context:CalculationContext) {
    if (block.table) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val widths=remember(block,maxWidth) {
                List(block.columns) { col ->
                    val n=block.rows.maxOf { plain(it[col]).length }
                    (n.coerceIn(5,35)*8+28).dp.coerceAtMost(maxWidth.coerceAtLeast(92.dp))
                }
            }
            Column(Modifier.clip(MaterialTheme.shapes.medium).horizontalScroll(rememberScrollState())) {
                for ((i,row) in block.rows.withIndex()) {
                    val heading=block.heading && i==0
                    Row(Modifier.height(IntrinsicSize.Min).background(if(heading) Share.colors.raised else Share.colors.surface)) {
                        for ((x,body) in row.withIndex()) Box(Modifier.width(widths[x]).fillMaxHeight().border(.5.dp,Share.colors.border)
                            .padding(9.dp)) {
                            if (heading) CompositionLocalProvider(LocalReadingStyle provides MaterialTheme.typography.labelLarge) {
                                RichParagraph("<strong>$body</strong>",context)
                            } else RichParagraph(body,context)
                        }
                    }
                }
            }
        }
    } else for ((i,row) in block.rows.withIndex()) Row(Modifier.fillMaxWidth().padding(vertical=2.dp),
        horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        Text(if (block.tag=="ol") "${i+1}." else "•",color=Share.colors.highlight,fontWeight=FontWeight.Bold)
        Column(Modifier.weight(1f)) { RichParagraph(row.single(),context) }
    }
}

private data class EditBlock(val before:BlockSlice?,val block:RichBlock)

@Composable
internal fun RichStructure(original:String,limit:Int,edit:(String)->Unit) {
    val source=remember(original) {
        if (original.isNotBlank() && !markup.containsMatchIn(original))
            "<p>"+escapedContent(decodeEntities(original)).replace("\n","<br>")+"</p>"
        else original
    }
    val parsed=remember(source) { richBlocks(source) }
    var editing by remember(source) { mutableStateOf<EditBlock?>(null) }
    var remove by remember(source) { mutableStateOf<BlockSlice?>(null) }
    ShareHint("Измените нужный блок или добавьте новый в конец текста.")
    if (source.isNotBlank() && parsed.isEmpty()) ShareHint("Исходная разметка защищена от замены.")
    for ((i,part) in parsed.withIndex()) {
        val block=part.block
        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,gap=5.dp) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("${i+1}. ${block.title}",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                ShareTextButton({ editing=EditBlock(part,block) }) { Text("Изменить") }
                ShareTextButton({ remove=part }) { Text("Убрать",color=Share.colors.danger) }
            }
            if (block.table) ShareHint("Строк · ${block.rows.size}    Столбцов · ${block.columns}")
            Text(block.rows.take(3).joinToString("\n") { row->row.joinToString(" · ") { plain(it) } }.take(280),maxLines=3)
        }
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        for ((key,name) in listOf("table" to "Таблица","ul" to "Список","ol" to "Нумерация",
            "h2" to "Заголовок","blockquote" to "Цитата","p" to "Абзац")) ShareSecondaryButton({
            val rows=if(key=="table") List(2) { listOf("","") } else listOf(listOf(""))
            editing=EditBlock(null,RichBlock(key,rows,key=="table"))
        }) { Text(name) }
    }
    editing?.let { job ->
        EditGroupDialog(job,limit,source,{ editing=null }) { replacement ->
            edit(replacement)
            editing=null
        }
    }
    remove?.let { slice ->
        ShareDialog(onDismissRequest={ remove=null },title={ ShareHeading("Убрать блок?") },
            text={ Text(slice.block.title+" и всё содержимое будут удалены из текста.") },
            confirmButton={ ShareButton({ edit(changeBlock(source,slice,null));remove=null },destructive=true) { Text("Убрать") } },
            dismissButton={ ShareTextButton({ remove=null }) { Text("Отмена") } })
    }
}

@Composable
private fun EditGroupDialog(job:EditBlock,limit:Int,source:String,close:()->Unit,apply:(String)->Unit) {
    var block by remember(job) { mutableStateOf(job.block) }
    var cell by remember { mutableStateOf<Pair<Int,Int>?>(null) }
    var pending by remember { mutableStateOf<RichBlock?>(null) }
    var discard by remember { mutableStateOf(false) }
    var column by remember { mutableIntStateOf(0) }
    val changed=block!=job.block
    fun leave() { if (changed) discard=true else close() }
    val result=remember(source,block) { changeBlock(source,job.before,block) }
    val table=block.table
    ShareDialog(onDismissRequest=::leave,title={ ShareHeading(block.title) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(7.dp)) {
            if (table) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Строка заголовков",Modifier.weight(1f))
                    ShareSwitch(block.heading,{ block=block.copy(heading=it) })
                }
                ChooseRow("Столбец",(0 until block.columns).map { it.toString() to (it+1).toString() },
                    listOf(column.toString())) { column=it.toInt() }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    ShareTextButton({ block=block.insertColumn(column+1);column++ },enabled=block.columns<16) {
                        Text("+ Справа")
                    }
                    ShareTextButton({ pending=block.dropColumn(column) },enabled=block.columns>1) {
                        Text("Убрать столбец",color=Share.colors.danger)
                    }
                }
            } else if (block.tag.startsWith("h")) {
                ChooseRow("Уровень заголовка",(1..6).map { "h"+it to it.toString() },listOf(block.tag)) {
                    block=block.copy(tag=it)
                }
            } else if (block.list) {
                ShareValueRow("Нумерация",if(block.tag=="ol")"Включена" else "Выключена",onClick={
                    block=block.copy(tag=if(block.tag=="ol")"ul" else "ol")
                })
            }
            for ((i,row) in block.rows.withIndex()) {
                val x=if (table) column else 0
                val value=row[x]
                val title=when {
                    table -> if (i==0 && block.heading) "Заголовок" else "Строка ${i+1}"
                    block.list -> "Пункт ${i+1}"
                    else -> block.title
                }
                key(i,x,value) {
                    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,gap=5.dp,padding=PaddingValues(10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(title,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                            ShareTextButton({ cell=i to x }) { Text(if (value.isBlank()) "Заполнить" else "Изменить") }
                        }
                        if (value.isNotEmpty()) RichParagraph(value,CalculationContext())
                        if ((block.list || table) && block.rows.size>1) {
                            val start=if (block.heading) 1 else 0
                            Row {
                                ShareTextButton({ block=block.moveRow(i,i-1) },enabled=i>start) { Text("Выше") }
                                ShareTextButton({ block=block.moveRow(i,i+1) },enabled=i>=start && i<block.rows.lastIndex) { Text("Ниже") }
                                ShareTextButton({ pending=block.dropRow(i) }) { Text("Убрать",color=Share.colors.danger) }
                            }
                        }
                    }
                }
            }
            if (block.list || table) ShareSecondaryButton({ block=block.insertRow(block.rows.size) },
                enabled=block.rows.size<100) { Text(if (table) "Добавить строку" else "Добавить пункт") }
            if (result.length>limit) Text("Превышен лимит $limit символов.",color=Share.colors.danger)
        }
    },confirmButton={ ShareButton({ apply(result) },enabled=changed && result.length<=limit) { Text("Готово") } },
        dismissButton={ ShareTextButton(::leave) { Text("Назад") } })
    cell?.let { (y,x) ->
        val value=block.rows[y][x]
        RichEditor(value,if(table)"Ячейка ${y+1} × ${x+1}" else "Текст",limit,{cell=null},inline=true) {
            val inner=if (it.startsWith("<p>") && it.endsWith("</p>")) it.substring(3,it.length-4) else it
            block=block.withCell(y,x,inner)
            cell=null
        }
    }
    pending?.let { next ->
        ShareDialog(onDismissRequest={ pending=null },title={ ShareHeading("Убрать вместе с содержимым?") },
            confirmButton={ ShareButton({
                column=column.coerceAtMost(next.columns-1)
                block=next
                pending=null
            },destructive=true) { Text("Убрать") } },
            dismissButton={ ShareTextButton({ pending=null }) { Text("Отмена") } })
    }
    if (discard) ShareDialog(onDismissRequest={ discard=false },title={ ShareHeading("Отменить изменения блока?") },
        confirmButton={ ShareButton(close,destructive=true) { Text("Отменить") } },
        dismissButton={ ShareTextButton({ discard=false }) { Text("Продолжить") } })
}
