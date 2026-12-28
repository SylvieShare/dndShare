package ru.dndshare.preview

import ru.dndshare.data.encodeQueryValue
import ru.dndshare.data.catalogueFilters

internal val redSheetIds=listOf("base","skills","combat","cyberware","netrunning","inventory","roles","personality","journal")
internal val vampireSheetIds=listOf("base","stats","abilities","advantages","personality","journal")
internal val linkedSheetTabs=setOf("stats","health","states","weapons","spells","abilities","inventory","personality","journal","history","basic-actions","combat") +
    redSheetIds + vampireSheetIds

/** Split before decoding so escaped '&' and '#' remain part of the search text. */
internal fun linkArgument(route:String, name:String):String? {
    val raw=route.substringAfter('?',"").substringBefore('#').split('&')
        .singleOrNull { it.startsWith("$name=") }?.substringAfter('=') ?: return null
    val input=raw.replace('+',' ').encodeToByteArray()
    var i=0
    var count=0
    while (i<input.size) {
        val b=input[i++]
        if (b==37.toByte()) {
            if (i+1>=input.size) return null
            val hi=input[i++].toInt().toChar().digitToIntOrNull(16) ?: return null
            val lo=input[i++].toInt().toChar().digitToIntOrNull(16) ?: return null
            input[count++]=(hi*16+lo).toByte()
        } else input[count++]=b
    }
    return runCatching { input.decodeToString(0,count,throwOnInvalidSequence=true) }.getOrNull()
        ?.takeIf { it.isNotBlank() && it.none(Char::isISOControl) }
}

internal fun cataloguePath(route:String, target:String):String? {
    val fields=buildList {
        linkArgument(route,"q")?.trim()?.takeIf { it.length<=256 }?.let { add("q="+encodeQueryValue(it)) }
        if (target.startsWith("/handbook/objects/")) {
            linkArgument(route,"item")?.toLongOrNull()?.takeIf { it>0 }?.let { add("item=$it") }
            linkArgument(route,"group")?.takeIf { it.matches(Regex("[a-zA-Z0-9_.]{1,120}")) }?.let { add("group="+it) }
            val filters=catalogueFilters(linkArgument(route,"filters"))
            if (filters.isNotEmpty()) add("filters="+encodeQueryValue(filters.toString()))
        }
        val books=linkArgument(route,"contentSourceIds")?.split(',')?.mapNotNull { it.toLongOrNull()?.takeIf { n->n>0 } }.orEmpty()
        if (books.isNotEmpty()) add("contentSourceIds="+books.distinct().sorted().joinToString(","))
        for (key in listOf("sourceVersionId","book")) {
            linkArgument(route,key)?.toLongOrNull()?.takeIf { it>0 }?.let { add("$key=$it") }
        }
    }
    return (target+if(fields.isEmpty()) "" else "?"+fields.joinToString("&")).takeIf { it.length<=1024 }
}

internal fun itemAddress(id:Long,version:Long?)="/handbook/item/$id"+(version?.let { "?sourceVersionId=$it" } ?: "")

/** Vue selects a collection before resolving an item. Keep the edition from the direct link. */
internal fun legacyRoute(route: String, type: Long?): String {
    if (!route.startsWith("/handbook/item/") || type==null || type<=0) return route
    val item=route.substringBefore('?').substringAfterLast('/').toLongOrNull() ?: return route
    val edition=linkArgument(route,"sourceVersionId")?.toLongOrNull()?.takeIf { it>0 }
    return "/handbook/objects/$type?item=$item"+(edition?.let { "&sourceVersionId=$it" } ?: "")
}
