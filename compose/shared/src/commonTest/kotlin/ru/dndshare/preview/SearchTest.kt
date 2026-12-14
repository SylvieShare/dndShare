package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.searchRules

class SearchTest {
    private val book=Json.parseToJsonElement("""[
        {"title":"Ёж и магия","slug":"magic","order":4,"sections":[{"title":"Концентрация","id":"focus"}]},
        {"title":"В игре","slug":"basics","order":1,"keywords":["концентрация"],"questions":["Как ходить?"]}
    ]""").jsonArray.map { it.jsonObject }

    @Test fun headingsOutrankKeywordsAndKeepAnchors() {
        val found=searchRules(book,"  КОНЦЕНТРАЦИЯ  ")
        assertEquals("/rules/dnd5e/2014/magic#focus",found.first().link)
        assertEquals(found.first().link,appPath(found.first().link))
        assertEquals("Ёж и магия",searchRules(book,"магия еж").single().title)
        assertEquals("В игре",searchRules(book,"как ходить").single().title)
        assertTrue(searchRules(book,"").isEmpty())
    }
}
