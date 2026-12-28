package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal data class SearchOption(val title: String,val group: String,val link: String,val detail: String="",val icon: String?=null,
    val groupKey: String="rule")

private fun String.normalized() = lowercase().replace('ё','е').trim().replace(Regex("\\s+")," ")

internal data class RuleMatch(val article: JsonObject, val section: JsonObject? = null) {
    val address: String get() = "/rules/dnd5e/2014/"+article.text("slug")+
        section?.text("id")?.takeIf { it.isNotBlank() }?.let { "#"+it }.orEmpty()
}

/** Same weights and tie order as the web handbook. A matching section wins over a general chapter. */
internal fun rankedRules(articles: List<JsonObject>,input: String): List<RuleMatch> {
    val term=input.normalized()
    if (term.isBlank()) return articles.map { RuleMatch(it) }
    val words=term.split(" ")
    return articles.mapNotNull { article ->
        fun terms(name: String) = article[name].arrayValue().joinToString(" ") { it.jsonPrimitive.content }.normalized()
        val title=(article.text("title")+" "+article.text("shortTitle")).normalized()
        val questions=terms("questions")
        val haystack=listOf(title,article.text("summary"),terms("keywords"),questions).joinToString(" ").normalized()
        val generic=if (words.all { it in haystack }) (if (term in questions) 100 else 0)+
            (if (term in title) 50 else 0)+(if (term in haystack) 20 else 0)+words.count { it in title } else -1
        val target=article["sections"].arrayValue().filterIsInstance<JsonObject>().mapNotNull { part ->
            val text=part.text("title").normalized()
            if (words.any { it !in text }) null else part to ((when {
                term==text -> 220
                term in text -> 180
                else -> 140
            }) + words.size)
        }.maxByOrNull { it.second }
        if (target==null && generic<0) return@mapNotNull null
        val part=target?.takeIf { it.second>generic }?.first
        Triple(maxOf(generic,target?.second ?: -1),article["order"].number(),RuleMatch(article,part))
    }.sortedWith(compareByDescending<Triple<Int,Int,RuleMatch>> { it.first }.thenBy { it.second })
        .map { it.third }
}

internal fun searchRules(articles: List<JsonObject>,input: String): List<SearchOption> {
    if (input.isBlank()) return emptyList()
    return rankedRules(articles,input).take(4).map { match ->
        val (article,part) = match
        SearchOption(part?.text("title") ?: article.text("title"),"Правила",match.address,
            if (part==null) "D&D 5e · 2014" else article.text("shortTitle")+" · 2014")
    }
}

internal fun List<SearchOption>.groupedResults() =
    distinctBy { it.link }.groupBy { it.groupKey }.values.flatten()

/** Keep the same destination when a slower category inserts rows before the selection. */
internal fun List<SearchOption>.moveSelection(link: String?, delta: Int): String? {
    if (isEmpty()) return null
    val current = indexOfFirst { it.link == link }
    return this[(current + delta).coerceIn(0,lastIndex)].link
}
