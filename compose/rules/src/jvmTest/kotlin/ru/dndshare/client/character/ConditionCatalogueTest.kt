package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class ConditionCatalogueTest {
    private val first = Book(11, "Первая")
    private val second = Book(12, "Вторая")
    private val effect = CatalogueItem(1, 15, "Покров", contentSources = listOf(first, second))
    private fun json(raw: String) = Json.parseToJsonElement(raw).jsonObject

    @Test fun restrictedCharacterAndTransientBookFilter() {
        val allowed = json("""{"mode":"selected","ids":[11]}""").allowedBookIds()
        val other = effect.copy(id = 2, contentSources = listOf(second))
        val hidden = effect.copy(id = 3, hidden = true, contentSources = listOf(Book(13,"Скрытая")))
        val items = listOf(effect, other, hidden)
        assertEquals(listOf(first), items.conditionBooks(allowed))
        assertEquals(listOf(second, first), items.conditionBooks(null))
        assertTrue(effect.availableCondition(allowed, setOf(11L)))
        assertFalse(other.availableCondition(allowed, emptySet()))
        assertFalse(other.availableCondition(null, setOf(11L)))
        assertFalse(hidden.availableCondition(null, emptySet()))
        assertFalse(effect.availableCondition(emptySet(), emptySet()))
        assertTrue(effect.copy(userId = 42).availableCondition(emptySet(), setOf(13L)))
        assertTrue(effect.copy(contentSources = emptyList()).availableCondition(emptySet(), emptySet()))
    }

    @Test fun sameDetailsInHandbookAndPicker() {
        assertEquals("Нейтральный · До ручного снятия", effect.statusSummary())
        val timed = json("""{"polarity":"negative","duration":{"kind":"rounds","value":12},"concentration":true}""")
        assertEquals("Отрицательный · 12 раундов · Концентрация", effect.copy(data = timed).statusSummary())
        val other = json("""{"polarity":"positive","duration":{"kind":"custom"}}""")
        assertEquals("Положительный · Не указана", effect.copy(data = other).statusSummary())
    }
}
