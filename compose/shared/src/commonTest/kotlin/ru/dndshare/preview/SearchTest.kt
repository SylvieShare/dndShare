package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.*

class SearchTest {
    private val book=Json.parseToJsonElement("""[
        {"title":"Ёж и магия","slug":"magic","order":4,"sections":[{"title":"Концентрация","id":"focus"}]},
        {"title":"В игре","slug":"basics","order":1,"keywords":["концентрация"],"questions":["Как ходить?"]}
    ]""").jsonArray.map { it.jsonObject }

    @Test fun sameLabelsStaySeparateAndSelectionFollowsTheLink() {
        val word=SearchOption("Лёд","Магия","/word",groupKey="word:1")
        val item=SearchOption("Щит","Магия","/item",groupKey="item:1")
        val other=item.copy(title="Свет",link="/light")
        val selected=listOf(word).moveSelection(null,1)
        val rows=listOf(item,word,other,word).groupedResults()
        assertEquals(listOf(item,other,word),rows)
        assertEquals(word.link,rows.moveSelection(selected,1))
        assertEquals(other.link,rows.moveSelection(selected,-1))
        assertEquals(item.link,rows.moveSelection(null,-1))
        assertEquals(item.link,rows.moveSelection(item.link,-1))
        assertNull(emptyList<SearchOption>().moveSelection(selected,1))
    }

    @Test fun fullIndexAndQuickSearchUseTheSameRankingWithoutMatchingJsonKeys() {
        val chapters = (1..7).map { n ->
            buildJsonObject {
                put("slug","chapter-$n")
                put("title","Глава $n")
                put("summary","Магия")
                put("order",8-n)
                putJsonArray("sections") { addJsonObject { put("title","Фокус");put("id","focus") } }
            }
        }
        assertEquals(chapters,rankedRules(chapters," ").map { it.article })
        assertTrue(rankedRules(chapters,"title").isEmpty())
        val matches=rankedRules(chapters,"  магия    ГЛАВА ")
        assertEquals(chapters.reversed(),matches.map { it.article })
        assertEquals(matches.take(4).map { it.address },searchRules(chapters,"глава магия").map { it.link })
        assertEquals("/rules/dnd5e/2014/chapter-7#focus",rankedRules(chapters,"фокус").first().address)
    }

    @Test fun headingsOutrankKeywordsAndKeepAnchors() {
        val found=searchRules(book,"  КОНЦЕНТРАЦИЯ  ")
        assertEquals("/rules/dnd5e/2014/magic#focus",found.first().link)
        assertEquals(found.first().link,appPath(found.first().link))
        assertEquals("Ёж и магия",searchRules(book,"магия еж").single().title)
        assertEquals("В игре",searchRules(book,"как ходить").single().title)
        assertTrue(searchRules(book,"").isEmpty())
    }
}
