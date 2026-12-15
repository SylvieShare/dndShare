package ru.dndshare.client.character

import kotlin.test.*
import ru.dndshare.client.model.WireJson

class TurnReferenceTest {
    @Test fun resolvesTurnCardsWithAndWithoutExamples() {
        val content="""{"entries":[{"id":"action","title":"Действие","icon":"swords","tone":"danger","summary":"Выбор","cost":"1","details":["Описание"]},
        {"id":"movement","title":"Движение","icon":"footprints","tone":"info","summary":"Скорость","cost":"0","details":["Подробности"],"example":"Пример"}],"source":"https://www.dndbeyond.com/"}"""
        val read=WireJson.decodeFromString<TurnReference>(content)
        assertEquals(2,read.entries.size)
        assertNull(read.entries.first().example)
        assertEquals("Пример",read.entries.last().example)
        assertEquals(read,WireJson.decodeFromString<TurnReference>(WireJson.encodeToString(read)))
    }
}
