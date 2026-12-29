package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.creation.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class WizardComparisonTest {
    @Test fun matchingTitlesShowOnlyDifferingFieldsIncludingMissingOnes() {
        val titles=listOf("Искра","Север","Искра")
        val facts=listOf(mapOf("Класс" to "Бард","Раса" to "Гном"),
            mapOf("Класс" to "Монах"),mapOf("Класс" to "Бард"))
        assertEquals(listOf(listOf("Раса · Гном"),emptyList(),listOf("Раса · —")),wizardDifferences(titles,facts))
    }

    @Test fun unresolvedTiesKeepAnOrdinalAndNeverShowInternalIds() {
        val base=CreationDraft(editionId=1,selected=mapOf("race" to 10L,"charClass" to 55L),scores=mapOf("DEX" to 16))
        val library=CreationContext(base,listOf(CatalogueItem(10,8,"Полуэльф")),HandbookMetadata(),buildJsonObject {})
        val first=library.wizardFacts(base)
        assertEquals("Полуэльф",first["Раса"])
        assertEquals("16",first["Ловкость"])
        assertTrue("Класс" !in first)
        assertEquals(listOf(listOf("Вариант 1"),listOf("Вариант 2")),
            wizardDifferences(listOf("Без имени","Без имени"),listOf(first,first)))
    }
}
