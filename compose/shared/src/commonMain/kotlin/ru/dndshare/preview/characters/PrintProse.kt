package ru.dndshare.preview.characters

import ru.dndshare.preview.*

internal data class PrintProse(val prefix:String,val source:String)

internal class PrintRows {
    val entries=mutableListOf<Pair<String,String>>()
    val formatted=mutableMapOf<Int,PrintProse>()

    fun add(row:Pair<String,String>) {
        if(row.second.isNotBlank()) entries+=row
    }

    fun prose(label:String,source:String,prefix:String="",fallback:String="") {
        val text=plain(source)
        if(text.isNotBlank())formatted[entries.size]=PrintProse(prefix,source)
        add(label to listOf(prefix,text).filter { it.isNotBlank() }.joinToString("\n").ifBlank { fallback })
    }

    fun section(name:String,compact:Boolean)=if(entries.isEmpty())null
        else PrintSection(name,entries,compact,formatted=formatted)
}

// Never pass through RichAtom.raw, stored styles, links or an unparsed fragment.
// The editor can preserve unknown markup for future edits. A print job only needs its text.
private fun printInline(raw:String):String {
    val document=richDocument(raw)
    if(document.preserved.isNotEmpty())return escapedContent(plain(raw))
    return buildString {
        for(part in document.parts) {
            for(mark in part.marks)append("<${mark.tag}>")
            append(escapedContent(part.text).replace("\n","<br>"))
            for(mark in part.marks.toList().asReversed())append("</${mark.tag}>")
        }
    }
}

internal fun printProse(prose:PrintProse):String=buildString {
    if(prose.prefix.isNotBlank())append("<p>").append(escapedContent(prose.prefix)).append("</p>")
    val source=prose.source
    var offset=0
    fun gap(end:Int) {
        val text=source.substring(offset,end)
        if(text.isNotBlank())append("<p>").append(printInline(text)).append("</p>")
    }
    for(slice in richBlocks(source,rowLimit=500)) {
        gap(slice.range.first)
        val rows=slice.block.rows.map { row->row.map(::printInline) }
        append(slice.block.copy(rows=rows).html(rowLimit=500))
        offset=slice.range.last+1
    }
    gap(source.length)
}
