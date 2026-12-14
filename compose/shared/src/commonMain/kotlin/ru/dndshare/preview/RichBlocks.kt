package ru.dndshare.preview

/** Safe edits are limited to complete, balanced top-level blocks without layout attributes.
 * Inline markup is retained verbatim until its own editor is applied. */
internal data class RichBlock(
    val tag:String, val rows:List<List<String>>, val heading:Boolean=false,
) {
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
        return copy(rows=rows.mapIndexed { i,row ->
            if (i!=y) row else row.mapIndexed { j,old -> if (x==j) value else old }
        })
    }
    fun insertRow(index:Int):RichBlock {
        require((table || list) && index in 0..rows.size && rows.size<100)
        return copy(rows=rows.toMutableList().apply { add(index,List(columns) { "" }) })
    }
    fun insertColumn(index:Int):RichBlock {
        require(table && index in 0..columns && columns<16)
        return copy(rows=rows.map { it.toMutableList().apply { add(index,"") } })
    }
    fun dropRow(index:Int):RichBlock {
        require(rows.size>1 && index in rows.indices)
        return copy(rows=rows.filterIndexed { i,_ -> i!=index },heading=heading && index!=0)
    }
    fun dropColumn(index:Int):RichBlock {
        require(table && columns>1 && index in 0 until columns)
        return copy(rows=rows.map { row -> row.filterIndexed { i,_ -> i!=index } })
    }
    fun moveRow(index:Int,destination:Int):RichBlock {
        require(index in rows.indices && destination in rows.indices)
        require(!heading || (index!=0 && destination!=0))
        val next=rows.toMutableList()
        next.add(destination,next.removeAt(index))
        return copy(rows=next)
    }

    fun html():String=buildString {
        require(tag in supportedBlockTags && rows.size in 1..100 && columns in 1..16 && rows.all { it.size==columns })
        append("<$tag>")
        when {
            list -> for (row in rows) append("<li>").append(row.single()).append("</li>")
            table -> {
                if (heading) append("<thead>") else append("<tbody>")
                for ((i,row) in rows.withIndex()) {
                    val th=i==0 && heading
                    val cell=if (th) "th" else "td"
                    append("<tr>")
                    for (value in row) append("<$cell>").append(value).append("</$cell>")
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

internal data class BlockSlice(val range:IntRange,val block:RichBlock)

private val supportedBlockTags=setOf("table","ul","ol","p","blockquote","h1","h2","h3","h4","h5","h6")
private val structural=setOf("thead","tbody","tr","td","th","li")+supportedBlockTags
private val allowedInline=setOf("b","strong","i","em","s","strike","u","code","span","a")

private data class Mark(val name:String,val open:Int,val start:Int,val end:Int,val close:Int)

/** Walk the input once. Malformed markup and nested grids stay read-only. */
internal fun richBlocks(html:String):List<BlockSlice> {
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
        if (name=="br") continue
        if (name.isBlank()) return emptyList()
        if (!tag.startsWith('/')) {
            if (stack.isEmpty()) { valid=name in supportedBlockTags;cells.clear() }
            val parent=stack.lastOrNull()?.first
            if (name in structural) {
                if (!tag.equals(name,true)) valid=false
                if (parent!=null) when (name) {
                    "thead","tbody" -> if (parent!="table") valid=false
                    "tr" -> if (parent !in setOf("table","thead","tbody")) valid=false
                    "th","td" -> if (parent!="tr") valid=false
                    "li" -> if (parent!="ol" && parent!="ul") valid=false
                    else -> valid=false
                }
            } else if (name !in allowedInline || parent in setOf("table","thead","tbody","tr","ol","ul")) valid=false
            if (tag.endsWith('/')) { valid=false;continue }
            stack.add(Triple(name,match.range.first,cursor))
            continue
        }
        val open=stack.removeLastOrNull() ?: return emptyList()
        if (open.first!=name || !tag.equals("/$name",true)) return emptyList()
        val mark=Mark(name,open.second,open.third,match.range.first,cursor)
        if (!valid) continue
        if (stack.isNotEmpty()) {
            if (name in setOf("td","th","tr","li")) cells.add(mark)
            continue
        }
        val block=parseBlock(mark,cells,html) ?: continue
        result.add(BlockSlice(mark.open until mark.close,block))
    }
    return if (stack.isEmpty()) result else emptyList()
}

private fun parseBlock(root:Mark,cells:List<Mark>,html:String):RichBlock? {
    fun inner(mark:Mark)=html.substring(mark.start,mark.end)
    if (root.name=="ol" || root.name=="ul") {
        if (cells.size !in 1..100 || cells.any { it.name!="li" }) return null
        return RichBlock(root.name,cells.map { listOf(inner(it)) })
    }
    if (root.name!="table") return RichBlock(root.name,listOf(listOf(inner(root))))
    val rows=mutableListOf<List<String>>()
    var row=mutableListOf<String>()
    var heading=false
    for (cell in cells) {
        if (cell.name=="tr") {
            if (row.isEmpty() || row.size>16 || (rows.isNotEmpty() && row.size!=rows.first().size)) return null
            rows.add(row)
            row=mutableListOf()
        } else {
            if (cell.name=="th" && rows.isEmpty() && row.isEmpty()) heading=true
            if ((cell.name=="th")!=(heading && rows.isEmpty())) return null
            row.add(inner(cell))
        }
    }
    if (rows.size !in 1..100 || row.isNotEmpty()) return null
    return RichBlock(root.name,rows,heading)
}

internal fun changeBlock(source:String,old:BlockSlice?,updated:RichBlock?):String {
    val content=updated?.html().orEmpty()
    if (old==null) return source+content
    require(richBlocks(source).any { it==old }) { "Структура текста изменилась." }
    return source.replaceRange(old.range,content)
}
