package ru.dndshare.client.maps

/** Match the stored spelling of the first occurrence. A supplementary
 * Unicode character counts as one symbol, including in the Android form. */
fun normalizeMapTags(values:List<String>):List<String> {
    val result=values.map { value ->
        buildString {
            var gap=false
            for (c in value) {
                if (c.isWhitespace() || c=='\uFEFF') gap=isNotEmpty()
                else { if (gap) append(' ');gap=false;append(c) }
            }
        }
    }.filter(String::isNotEmpty).distinctBy { it.lowercase() }
    require(result.size<=32) { "У карты может быть до 32 тегов." }
    require(result.all { tag ->
        var count=0
        for (i in tag.indices) if (!tag[i].isLowSurrogate() || i==0 || !tag[i-1].isHighSurrogate()) count++
        count<=64
    }) { "В теге может быть до 64 символов." }
    return result
}

fun availableMapTags(all:List<String>)=all.filter(String::isNotBlank).distinctBy { it.lowercase() }
    .sortedBy { it.lowercase().replace("ё","е\u0308") }

fun matchesMapTags(name:String,tags:List<String>,query:String,selected:List<String>):Boolean {
    val itemTags=tags.mapTo(mutableSetOf()) { it.lowercase() }
    val needle=query.trim().lowercase()
    return selected.all { it.lowercase() in itemTags } &&
        (needle.isEmpty() || name.lowercase().contains(needle) || itemTags.any { needle in it })
}
