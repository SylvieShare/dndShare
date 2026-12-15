package ru.dndshare.preview

internal data class RichSpan(val y:Int,val x:Int,val width:Int=1,val height:Int=1) {
    val merged get()=width!=1 || height!=1
    val right get()=x+width
    val bottom get()=y+height
    fun covers(row:Int,col:Int)=row in y until bottom && col in x until right
}

internal data class ListLevel(val tag:String,val depth:Int)

internal fun RichBlock.spanAt(y:Int,x:Int):RichSpan =
    spans.firstOrNull { it.covers(y,x) } ?: RichSpan(y,x)

internal fun RichBlock.anchors():List<RichSpan> {
    val grid=Array(rows.size) { BooleanArray(columns) }
    val start=mutableMapOf<Pair<Int,Int>,RichSpan>()
    for (span in spans) {
        require(table && span.height in 1..100 && span.width in 1..16 && span.merged)
        require(span.x in 0 until columns && span.y in rows.indices && span.right<=columns && span.bottom<=rows.size)
        require(!heading || span.y!=0 || span.height==1)
        for (i in span.y until span.bottom) for (j in span.x until span.right) {
            require(!grid[i][j] && (i==span.y && j==span.x || rows[i][j].isEmpty()))
            grid[i][j]=true
        }
        start[span.y to span.x]=span
    }
    return buildList {
        for (i in rows.indices) for (j in 0 until columns) {
            if (grid[i][j]) start[i to j]?.let { add(it) }
            else add(RichSpan(i,j))
        }
    }
}

/** Merge only rectangles with an identical shared edge. All inline
 * content survives in reading order, including dice and handbook links. */
internal fun RichBlock.mergeCell(y:Int,x:Int,down:Boolean):RichBlock? {
    if (!table || y !in rows.indices || x !in 0 until columns) return null
    val a=spanAt(y,x)
    if (down && (a.bottom>=rows.size || heading && a.y==0) || !down && a.right>=columns) return null
    val b=if (down) spanAt(a.bottom,a.x) else spanAt(a.y,a.right)
    val next=if (down) {
        if (b.x!=a.x || b.width!=a.width) return null
        a.copy(height=a.height+b.height)
    } else {
        if (b.y!=a.y || b.height!=a.height) return null
        a.copy(width=a.width+b.width)
    }
    val value=listOf(rows[a.y][a.x],rows[b.y][b.x]).filter { it.isNotEmpty() }.joinToString("<br>")
    val updated=withCell(a.y,a.x,value).withCell(b.y,b.x,"")
    return updated.copy(spans=(spans-a-b+next).sortedWith(compareBy({ it.y },{ it.x })))
}

internal fun RichBlock.splitCell(y:Int,x:Int)=copy(spans=spans-spanAt(y,x))

internal fun RichBlock.level(index:Int)=levels.getOrNull(index) ?: ListLevel(tag,0)

internal fun RichBlock.listLabel(index:Int):String {
    val current=level(index)
    require(current.tag=="ol")
    var n=1
    for (i in index-1 downTo 0) {
        val prev=level(i)
        if (prev.depth<current.depth) break
        if (prev.depth==current.depth) n++
    }
    return n.toString()+"."
}

internal fun RichBlock.numbered(ordered:Boolean):RichBlock {
    require(list)
    val type=if (ordered) "ol" else "ul"
    return copy(tag=type,levels=levels.map { if(it.depth==0) it.copy(tag=type) else it })
}

internal fun RichBlock.indented(index:Int,increase:Boolean):RichBlock? {
    if (!list || index !in rows.indices || index==0) return null
    val depth=level(index).depth
    val prior=level(index-1)
    val end=(index+1 until rows.size).firstOrNull { level(it).depth<=depth } ?: rows.size
    if (increase && (prior.depth<depth || (index until end).any { level(it).depth>=8 })) return null
    if (!increase && (depth==0 || end<rows.size && level(end).depth==depth)) return null
    val target=if (increase) depth+1 else depth-1
    val nextTag=if (increase && prior.depth==depth) level(index).tag else
        (index-1 downTo 0).firstOrNull { level(it).depth==target }?.let { level(it).tag } ?: tag
    val adjusted=rows.indices.map { i ->
        val old=level(i)
        when {
            i==index -> ListLevel(nextTag,target)
            i in index+1 until end -> old.copy(depth=old.depth+target-depth)
            else -> old
        }
    }
    return copy(levels=adjusted.takeIf { it.any { level -> level.depth>0 } }.orEmpty())
}

internal fun RichBlock.listBody():String=buildString {
    require(levels.isEmpty() || levels.size==rows.size)
    var index=0
    fun addRows(depth:Int,kind:String) {
        require(depth<=8 && kind in listOf("ol","ul"))
        while (index<rows.size && level(index).depth==depth) {
            require(level(index).tag==kind)
            append("<li>").append(rows[index++].single())
            if (index<rows.size && level(index).depth>depth) {
                val nested=level(index)
                require(nested.depth==depth+1)
                append("<").append(nested.tag).append(">")
                addRows(depth+1,nested.tag)
                append("</").append(nested.tag).append(">")
            }
            append("</li>")
        }
    }
    addRows(0,tag)
    require(index==rows.size)
}
