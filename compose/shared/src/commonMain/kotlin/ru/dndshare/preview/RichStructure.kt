package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.CalculationContext
import ru.sylvieshare.ui.*

/** Render cells independently so references, rolls and formula context still work. */
@Composable
internal fun RichGroupView(block:RichBlock,context:CalculationContext) {
    if (block.table) RichTable(block,context)
    else for ((i,row) in block.rows.withIndex()) Row(Modifier.fillMaxWidth()
        .padding(start=(block.level(i).depth*14).dp,top=2.dp,bottom=2.dp),
        horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        val level=block.level(i)
        if (level.tag=="ul") {
            val tint=Share.colors.secondary
            Canvas(Modifier.width(10.dp).height(24.dp)) {
                if (level.depth%2==0) drawCircle(tint,radius=2.6.dp.toPx())
                else drawCircle(tint,radius=2.8.dp.toPx(),style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
        } else Text(block.listLabel(i),color=Share.colors.highlight,fontWeight=FontWeight.Bold)
        Column(Modifier.weight(1f)) { RichParagraph(row.single(),context) }
    }
}

private data class EditBlock(val before:BlockSlice?,val block:RichBlock)

@Composable
internal fun RichStructure(original:String,limit:Int,quoteDepth:Int=0,edit:(String)->Unit) {
    val source=remember(original) {
        if (original.isNotBlank() && !markup.containsMatchIn(original))
            "<p>"+escapedContent(decodeEntities(original)).replace("\n","<br>")+"</p>"
        else original
    }
    val parsed=remember(source) { richSections(source) }
    var editing by remember(source) { mutableStateOf<EditBlock?>(null) }
    var remove by remember(source) { mutableStateOf<BlockSlice?>(null) }
    ShareHint("Измените нужный блок или добавьте новый в конец текста.")
    for ((i,section) in parsed.withIndex()) {
        val part=section.editable
        if (part==null) {
            // No live links inside the editor. The preview tab renders them normally.
            val preview=remember(source,section.range) {
                annotatedDescription(source.substring(section.range),androidx.compose.ui.text.TextLinkStyles()) {}
                    .text.trim().take(280)
            }
            ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,gap=5.dp) {
                Text("${i+1}. Исходное оформление",fontWeight=FontWeight.Bold)
                ShareHint("Только чтение")
                if (preview.isNotEmpty()) Text(preview,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            continue
        }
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
        val options=buildList {
            if (quoteDepth==0) addAll(listOf("table" to "Таблица","ul" to "Список","ol" to "Нумерация","h2" to "Заголовок"))
            if (quoteDepth<MaxQuoteDepth) add("blockquote" to "Цитата")
            add("p" to "Абзац")
        }
        for ((key,name) in options) ShareSecondaryButton({
            val rows=if(key=="table") List(2) { listOf("","") } else listOf(listOf(""))
            editing=EditBlock(null,RichBlock(key,rows,key=="table"))
        }) { Text(name) }
    }
    editing?.let { job ->
        if (job.block.tag=="blockquote") {
            val inner=job.block.rows.single().single()
            val available=limit-source.length+(job.before?.range?.let { it.last-it.first+1 } ?: 0)-"<blockquote></blockquote>".length
            RichEditor(inner,"Цитата",available.coerceAtLeast(0),{ editing=null },quoteDepth=quoteDepth+1) { html ->
                val updated=job.block.withCell(0,0,richCellContent(inner,html))
                edit(changeBlock(source,job.before,updated))
                editing=null
            }
        } else EditGroupDialog(job,limit,source,{ editing=null }) { replacement ->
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
    var options by remember { mutableStateOf<Pair<Int,Int>?>(null) }
    var pending by remember { mutableStateOf<RichBlock?>(null) }
    var discard by remember { mutableStateOf(false) }
    var column by remember { mutableIntStateOf(0) }
    val changed=block!=job.block
    fun leave() { if (changed) discard=true else close() }
    val result=remember(source,block) { changeBlock(source,job.before,block) }
    val table=block.table
    FormDialog(onDismissRequest=::leave,title={ ShareHeading(block.title) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
            verticalArrangement=Arrangement.spacedBy(7.dp)) {
            if (table) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Строка заголовков",Modifier.weight(1f))
                    ShareSwitch(block.heading,{ block=block.copy(heading=it) },
                        enabled=block.spans.none { it.y==0 && it.height>1 })
                }
                ChooseRow("Столбец",(0 until block.columns).map { it.toString() to (it+1).toString() },
                    listOf(column.toString())) { column=it.toInt() }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    ShareTextButton({ block=block.insertColumn(column+1);column++ },
                        enabled=block.columns<16 && (!block.structured || column==block.columns-1)) {
                        Text("+ Справа")
                    }
                    ShareTextButton({ pending=block.dropColumn(column) },enabled=block.columns>1 && !block.structured) {
                        Text("Убрать столбец",color=Share.colors.danger)
                    }
                }
            } else if (block.tag.startsWith("h")) {
                ChooseRow("Уровень заголовка",(1..6).map { "h"+it to it.toString() },listOf(block.tag)) {
                    block=block.copy(tag=it)
                }
            } else if (block.list) {
                ShareValueRow("Нумерация",if(block.tag=="ol")"Включена" else "Выключена",onClick={
                    block=block.numbered(block.tag!="ol")
                })
            }
            if (block.structured) ShareHint(if (table) "Для удаления и перестановки сначала разделите ячейки."
                else "Для перестановки или удаления сначала уберите вложенность.")
            for ((i,row) in block.rows.withIndex()) {
                val area=block.spanAt(i,if (table) column else 0)
                if (area.y!=i) continue
                val x=area.x
                val value=row[x]
                val title=when {
                    table && area.merged -> (if (block.heading && i==0) "Заголовок" else "Строка "+(i+1))+
                        " · "+area.width+"×"+area.height
                    table -> if (i==0 && block.heading) "Заголовок" else "Строка ${i+1}"
                    block.list -> "Пункт ${i+1}"+if (block.level(i).depth>0) " · уровень "+(block.level(i).depth+1) else ""
                    else -> block.title
                }
                key(i,x,value) {
                    ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised,gap=5.dp,padding=PaddingValues(10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(title,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                            if (table || block.list) ShareIconButton({ options=i to x },Modifier.size(34.dp)) {
                                Icon(painterResource(Res.drawable.lucide_ellipsis),
                                    if (table) "Объединить или разделить" else "Изменить отступ",Modifier.size(18.dp))
                            }
                            ShareTextButton({ cell=i to x }) { Text(if (value.isBlank()) "Заполнить" else "Изменить") }
                        }
                        if (value.isNotEmpty()) CompositionLocalProvider(LocalSheetFormula provides null) {
                            RichParagraph(value,CalculationContext())
                        }
                        if (!block.structured && (block.list || table) && block.rows.size>1) {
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
    options?.let { (y,x) ->
        StructureOperations(block,y,x,{ options=null }) { changedBlock ->
            block=changedBlock
            options=null
        }
    }
    cell?.let { (y,x) ->
        val value=block.rows[y][x]
        RichEditor(value,if(table)"Ячейка ${y+1} × ${x+1}" else "Текст",limit,{cell=null},inline=true) {
            block=block.withCell(y,x,richCellContent(value,it))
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
