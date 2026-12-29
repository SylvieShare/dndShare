package ru.dndshare.preview

/** Safe edits are limited to complete, balanced top-level blocks with known layout attributes.
 * Inline markup is retained verbatim until its own editor is applied. */
internal data class RichBlock(
    val tag:String,val rows:List<List<String>>,val heading:Boolean=false,
    val spans:List<RichSpan> = emptyList(),val levels:List<ListLevel> = emptyList(),
) {
    val structured get()=spans.isNotEmpty() || levels.isNotEmpty()
    val table get()=tag=="table"
    val list get()=tag=="ol" || tag=="ul"
    val columns get()=rows.firstOrNull()?.size ?: 1
    val title get()=when(tag) {
        "table" -> "Таблица"
        "ul" -> "Маркированный список"
        "ol" -> "Нумерованный список"
        "blockquote" -> "Цитата"
        "p" -> "Абзац"
        else -> "Заголовок"
    }
    fun withCell(y:Int,x:Int,value:String):RichBlock {
        require(y in rows.indices && x in rows[y].indices)
        val owner=spanAt(y,x)
        require(owner.x==x && owner.y==y)
        return copy(rows=rows.mapIndexed { i,row ->
            if (i!=y) row else row.mapIndexed { j,old -> if (x==j) value else old }
        })
    }
    fun insertRow(index:Int):RichBlock {
        require((table || list) && index in 0..rows.size && rows.size<100)
        require(!structured || index==rows.size)
        return copy(rows=rows.toMutableList().apply { add(index,List(columns) { "" }) },
            levels=if (levels.isEmpty()) levels else levels+ListLevel(tag,0))
    }
    fun insertColumn(index:Int):RichBlock {
        require(table && index in 0..columns && columns<16 && (!structured || index==columns))
        return copy(rows=rows.map { it.toMutableList().apply { add(index,"") } })
    }
    fun dropRow(index:Int):RichBlock {
        require(!structured && rows.size>1 && index in rows.indices)
        return copy(rows=rows.filterIndexed { i,_ -> i!=index },heading=heading && index!=0)
    }
    fun dropColumn(index:Int):RichBlock {
        require(!structured && table && columns>1 && index in 0 until columns)
        return copy(rows=rows.map { row -> row.filterIndexed { i,_ -> i!=index } })
    }
    fun moveRow(index:Int,destination:Int):RichBlock {
        require(!structured && index in rows.indices && destination in rows.indices)
        require(!heading || (index!=0 && destination!=0))
        val next=rows.toMutableList()
        next.add(destination,next.removeAt(index))
        return copy(rows=next)
    }

    fun html(rowLimit:Int=100):String=buildString {
        require(rowLimit in 1..500 && tag in supportedBlockTags && rows.size in 1..rowLimit && columns in 1..16 && rows.all { it.size==columns })
        append("<$tag>")
        when {
            list -> append(listBody())
            table -> {
                if (heading) append("<thead>") else append("<tbody>")
                val cells=anchors().groupBy { it.y }
                for ((i,row) in rows.withIndex()) {
                    val th=i==0 && heading
                    val cell=if (th) "th" else "td"
                    append("<tr>")
                    for (area in cells[i].orEmpty()) {
                        append("<").append(cell)
                        if (area.width>1) append(" colspan=\"").append(area.width).append("\"")
                        if (area.height>1) append(" rowspan=\"").append(area.height).append("\"")
                        append(">").append(row[area.x]).append("</").append(cell).append(">")
                    }
                    append("</tr>")
                    if (th) append("</thead><tbody>")
                }
                append("</tbody>")
            }
            else -> append(rows.single().single())
        }
        append("</$tag>")
    }
}

internal data class CellSource(val y:Int,val x:Int,val range:IntRange)
internal data class BlockSlice(val range:IntRange,val block:RichBlock,val cells:List<CellSource> = emptyList())

/** Keep source ranges between editable blocks in reading order. An unrecognised
 * fragment is never turned into a replacement or a deletion target. */
internal data class RichSection(val range:IntRange,val editable:BlockSlice? = null)

internal fun richSections(source:String,blocks:List<BlockSlice> = richBlocks(source)):List<RichSection> = buildList {
    var cursor=0
    fun gap(end:Int) {
        if (cursor<end && source.substring(cursor,end).isNotBlank()) add(RichSection(cursor until end))
    }
    for (part in blocks) {
        gap(part.range.first)
        add(RichSection(part.range,part))
        cursor=part.range.last+1
    }
    gap(source.length)
}

internal const val MaxQuoteDepth=6

private val supportedBlockTags=setOf("table","ul","ol","p","blockquote","h1","h2","h3","h4","h5","h6")
private val structural=setOf("thead","tbody","tr","td","th","li")+supportedBlockTags
private val allowedInline=setOf("b","strong","i","em","s","strike","u","code","span","a")

private data class Mark(val name:String,val open:Int,val start:Int,val end:Int,val close:Int,val parent:Int?)

/** Walk the input once. Malformed markup and nested grids stay read-only. */
internal fun richBlocks(html:String,rowLimit:Int=100):List<BlockSlice> {
    require(rowLimit in 1..500)
    if (html.length>100000) return emptyList()
    val result=mutableListOf<BlockSlice>()
    val stack=mutableListOf<Triple<String,Int,Int>>()
    val cells=mutableListOf<Mark>()
    var valid=true
    var tokens=0
    var cursor=0
    for (match in markup.findAll(html)) {
        if (++tokens>6000 || stack.size>48) return emptyList()
        val between=html.substring(cursor,match.range.first)
        cursor=match.range.last+1
        val tag=match.value.drop(1).dropLast(1).trim()
        val name=tag.removePrefix("/").takeWhile { it.isLetterOrDigit() }.lowercase()
        if (between.contains('<') || between.contains('>')) return emptyList()
        if (stack.lastOrNull()?.first in setOf("table","thead","tbody","tr","ol","ul") && between.isNotBlank()) valid=false
        if (name=="br") {
            if (tag.removeSuffix("/").trimEnd().lowercase()!="br" ||
                stack.lastOrNull()?.first in setOf("table","thead","tbody","tr","ol","ul")) valid=false
            continue
        }
        if (name.isBlank()) return emptyList()
        if (!tag.startsWith('/')) {
            if (stack.isEmpty()) { valid=name in supportedBlockTags;cells.clear() }
            val parent=stack.lastOrNull()?.first
            if (name in structural) {
                if (!tag.equals(name,true) && (name !in setOf("td","th") || spans(tag)==null)) valid=false
                if (parent!=null) when (name) {
                    "thead","tbody" -> if (parent!="table") valid=false
                    "tr" -> if (parent !in setOf("table","thead","tbody")) valid=false
                    "th","td" -> if (parent!="tr") valid=false
                    "li" -> if (parent!="ol" && parent!="ul") valid=false
                    "p" -> if (parent !in setOf("td","th","li","blockquote")) valid=false
                    "blockquote" -> if (parent!="blockquote" || stack.size>=MaxQuoteDepth) valid=false
                    "ul","ol" -> if (parent!="li") valid=false
                    else -> valid=false
                }
            } else if (name !in allowedInline || parent in setOf("table","thead","tbody","tr","ol","ul")) valid=false
            if (tag.endsWith('/')) { valid=false;continue }
            stack.add(Triple(name,match.range.first,cursor))
            continue
        }
        val open=stack.removeLastOrNull() ?: return emptyList()
        if (open.first!=name || !tag.equals("/$name",true)) return emptyList()
        val mark=Mark(name,open.second,open.third,match.range.first,cursor,stack.lastOrNull()?.second)
        if (!valid) continue
        if (stack.isNotEmpty()) {
            if (name in setOf("td","th","tr","li","ol","ul","thead","tbody")) cells.add(mark)
            continue
        }
        val block=parseBlock(mark,cells,html,rowLimit) ?: continue
        result.add(block)
    }
    return if (stack.isEmpty()) result else emptyList()
}

private val spanAttribute=Regex("""\s+(colspan|rowspan)\s*=\s*(?:"((?:100|[1-9]\d?))"|'((?:100|[1-9]\d?))'|((?:100|[1-9]\d?)))""",RegexOption.IGNORE_CASE)

private fun spans(tag:String):Pair<Int,Int>? {
    var cursor=2
    val values=mutableMapOf<String,Int>()
    while (cursor<tag.length) {
        val match=spanAttribute.matchAt(tag,cursor) ?: return null
        val name=match.groupValues[1].lowercase()
        val number=match.groupValues.drop(2).first { it.isNotBlank() }.toInt()
        if (values.put(name,number)!=null) return null
        cursor=match.range.last+1
    }
    return (values["colspan"] ?: 1) to (values["rowspan"] ?: 1)
}

private fun parseBlock(root:Mark,cells:List<Mark>,html:String,rowLimit:Int):BlockSlice? {
    val ranges=mutableListOf<CellSource>()
    fun inner(mark:Mark,y:Int,x:Int,until:Int=mark.end):String {
        ranges+=CellSource(y,x,mark.start until until)
        return html.substring(mark.start,until)
    }
    fun slice(block:RichBlock)=BlockSlice(root.open until root.close,block,ranges)
    if (root.name=="ol" || root.name=="ul") {
        val children=cells.groupBy { it.parent }
        val rows=mutableListOf<List<String>>()
        val levels=mutableListOf<ListLevel>()
        fun walk(group:Mark,depth:Int):Boolean {
            if (depth>8) return false
            val entries=children[group.open].orEmpty()
            if (entries.isEmpty()) return false
            for (item in entries) {
                if (rows.size>=rowLimit || item.name!="li") return false
                val nested=children[item.open].orEmpty()
                if (nested.size>1) return false
                val sub=nested.firstOrNull()
                if (sub!=null && (sub.name !in listOf("ol","ul") || html.substring(sub.close,item.end).isNotBlank())) return false
                levels+=ListLevel(group.name,depth)
                rows+=listOf(inner(item,rows.size,0,sub?.open ?: item.end))
                if (sub!=null && !walk(sub,depth+1)) return false
            }
            return true
        }
        if (!walk(root,0)) return null
        return slice(RichBlock(root.name,rows,levels=levels.takeIf { it.any { level -> level.depth>0 } }.orEmpty()))
    }
    if (root.name!="table") return slice(RichBlock(root.name,listOf(listOf(inner(root,0,0)))))
    val lines=cells.filter { it.name=="tr" }
    if (lines.size !in 1..rowLimit) return null
    val sections=cells.filter { it.name=="thead" || it.name=="tbody" }
    val head=sections.firstOrNull { it.name=="thead" }
    if (sections.isNotEmpty()) {
        // Do not collapse independent row groups or rewrite a header as body cells.
        if (sections.map { it.name } !in listOf(listOf("thead"),listOf("tbody"),listOf("thead","tbody"))) return null
        if (lines.any { it.parent==root.open }) return null
        if (head!=null && (lines.first().parent!=head.open || lines.count { it.parent==head.open }!=1)) return null
    }
    val contents=cells.filter { it.name=="td" || it.name=="th" }.groupBy { it.parent }
    val rows=Array(lines.size) { arrayOfNulls<String>(16) }
    val merged=mutableListOf<RichSpan>()
    var heading=false
    var columns=0
    for ((y,line) in lines.withIndex()) {
        var x=0
        for (cell in contents[line.open].orEmpty()) {
            while (x<16 && rows[y][x]!=null) x++
            if (cell.name=="th" && y==0 && x==0) heading=true
            if ((cell.name=="th")!=(heading && y==0)) return null
            val attrs=html.substring(cell.open+1,cell.start-1).trim()
            val (w,h)=spans(attrs) ?: return null
            if (x+w>16 || y+h>lines.size || heading && y==0 && h!=1) return null
            for (i in y until y+h) for (j in x until x+w) {
                if (rows[i][j]!=null) return null
                rows[i][j]=""
            }
            rows[y][x]=inner(cell,y,x)
            if (w!=1 || h!=1) merged+=RichSpan(y,x,w,h)
            x+=w
            columns=maxOf(columns,x)
        }
    }
    if (head!=null && !heading) return null
    if (columns==0 || rows.any { row -> (0 until columns).any { row[it]==null } }) return null
    return slice(RichBlock("table",rows.map { row -> List(columns) { requireNotNull(row[it]) } },heading,merged))
}

/** The inline editor wraps its output in a paragraph. Remove only that
 * synthetic wrapper, never an existing paragraph or part of a sibling pair. */
internal fun richCellContent(original:String, edited:String):String {
    if (!edited.startsWith("<p>") || !edited.endsWith("</p>")) return edited
    if (markup.findAll(original).any { it.value.equals("<p>",true) }) return edited
    val only = richBlocks(edited).singleOrNull() ?: return edited
    return if (only.block.tag=="p" && only.range==(0 until edited.length))
        only.block.rows.single().single() else edited
}

internal fun changeBlock(source:String,old:BlockSlice?,updated:RichBlock?):String {
    if (old==null) return source+updated?.html().orEmpty()
    require(richBlocks(source).any { it==old }) { "Структура текста изменилась." }
    // A content edit never rewrites table sections, list nesting, span
    // attribute spelling or whitespace belonging to a different cell.
    if (updated!=null && old.block.copy(rows=updated.rows)==updated &&
        old.block.rows.size==updated.rows.size && old.block.columns==updated.columns) {
        val edits=old.cells.filter { cell-> old.block.rows[cell.y][cell.x]!=updated.rows[cell.y][cell.x] }
        if (edits.isEmpty()) return source
        return buildString {
            var next=0
            for (change in edits.sortedBy { it.range.first }) {
                append(source,next,change.range.first)
                append(updated.rows[change.y][change.x])
                next=change.range.last+1
            }
            append(source,next,source.length)
        }
    }
    return source.replaceRange(old.range,updated?.html().orEmpty())
}
