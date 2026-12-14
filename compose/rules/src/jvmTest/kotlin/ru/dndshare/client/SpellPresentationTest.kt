package ru.dndshare.client

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*

class SpellPresentationTest {
    private fun info(source:String)=spellPresentation(Json.parseToJsonElement(source).jsonObject)
    @Test fun resolvesSpellFieldsWithoutLosingTimingOrMaterial() {
        val spell=info("""{
            "lvl":0,"description":"Видимый текст","desc":"Другой текст","ritual":true,"concentration":true,
            "time":{"kind":"reaction","condition":"После заката"},
            "range":{"kind":"self","shape":"cone","size":15},
            "duration":"Концентрация, Ритуал, 1 минута",
            "components":{"v":true,"s":false,"m":"Серебряная нить"},
            "classes":[{"id":51},52,51]
        }""")
        assertEquals("Видимый текст",spell.description)
        assertEquals("Реакция",spell.time)
        assertEquals("После заката",spell.condition)
        assertEquals("Заговор",spell.level)
        assertEquals("1 минута",spell.duration)
        assertEquals("От себя · Конус 15 фт.",spell.range)
        assertEquals("В · М",spell.components)
        assertEquals("Серебряная нить",spell.material)
        assertEquals(listOf(51L,52L),spell.classes)
        assertEquals(2,spell.traits.size)
    }

    @Test fun rangeUnitsFollowWebGrammar() {
        for ((n,label) in listOf(1 to "миля",2 to "мили",11 to "миль",14 to "миль",22 to "мили",101 to "миля")) {
            val spell=info("""{"range":{"kind":"ranged","unit":"miles","distance":$n}}""")
            assertEquals("$n $label",spell.range)
        }
        assertEquals("На себя",info("""{"range":{"kind":"self"}}""").range)
        assertEquals("Нет",info("""{"range":{"kind":"custom","text":"Нет"}}""").range)
        assertEquals("5 мин.",info("""{"time":{"kind":"minutes","value":5}}""").time)
        assertTrue(info("{}").parameters.isEmpty())
    }
}
