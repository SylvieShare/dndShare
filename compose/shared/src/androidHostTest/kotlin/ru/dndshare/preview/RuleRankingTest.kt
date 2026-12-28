package ru.dndshare.preview

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.rankedRules
import ru.dndshare.preview.catalogue.searchRules

class RuleRankingTest {
    @Test fun allPublishedQuestionsKeywordsAndSectionTitlesMatchTheFrozenReader() {
        val chapters = Json.parseToJsonElement(File("content/rules/rules-2014.json").readText()).jsonArray.map { it.jsonObject }
        val cases = Json.parseToJsonElement(File("../parity/rule-search.json").readText()).jsonObject
        assertTrue(cases.size > 100)
        for ((query,answer) in cases) {
            val expected = answer.jsonArray.map { "/rules/dnd5e/2014/" + it.jsonPrimitive.content }
            assertEquals(expected,rankedRules(chapters,query).map { it.address },query)
            if (query.isNotBlank()) assertEquals(expected.take(4),searchRules(chapters,query).map { it.link },query)
        }
    }
}
