package ru.dndshare.preview

import ru.dndshare.data.encodeQueryValue

internal val linkedSheetTabs = setOf("stats","weapons","spells","abilities","inventory","personality","journal","basic-actions")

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
        for (key in listOf("sourceVersionId","book")) {
            linkArgument(route,key)?.toLongOrNull()?.takeIf { it>0 }?.let { add("$key=$it") }
        }
    }
    return (target+if(fields.isEmpty()) "" else "?"+fields.joinToString("&")).takeIf { it.length<=1024 }
}
