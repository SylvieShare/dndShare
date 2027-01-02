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
        assertEquals("reaction",spell.timeKind)
        assertEquals("После заката",spell.condition)
        assertEquals("Заговор",spell.level)
        assertEquals("1 минута",spell.duration)
        assertEquals("От себя · Конус 15 фт.",spell.range)
        assertEquals("В · М",spell.components)
        assertEquals(listOf(SpellComponent.Verbal,SpellComponent.Material),spell.componentKinds)
        assertEquals("Серебряная нить",spell.material)
        assertEquals(listOf(51L,52L),spell.classes)
        assertEquals(2,spell.traits.size)
    }

    @Test fun explicitMaterialPricesPreserveRequirements() {
        val examples = listOf(
            Triple("бриллианты, стоящие в сумме 300 зм, расходуемые заклинанием",
                "бриллианты, расходуемые заклинанием", "300 зм"),
            Triple("жемчужина, стоящая как минимум 100 зм, и перо совы", "жемчужина и перо совы", "от 100 зм"),
            Triple("бриллиант, стоящий как минимум 1\u00a0000 зм", "бриллиант", "от 1 000 зм"),
            Triple("оружие стоимостью не менее 1 см.", "оружие", "от 1 см"),
            Triple("порошок рубина на 50 зм, расходуемый заклинанием",
                "порошок рубина, расходуемый заклинанием", "50 зм"),
            Triple("Гонорарный (1 зм)", "Гонорарный", "1 зм"),
            Triple("ладан стоимостью хотя бы 500 зм.", "ладан", "от 500 зм"),
            Triple("жемчуг worth at least 100 gp", "жемчуг", "от 100 зм"),
            Triple("порошок стоимостью 0,5 зм", "порошок", "0,5 зм"),
            Triple("объект стоимостью 100–200 зм", "объект", "100–200 зм"),
            Triple("объект стоимостью не меньше 75 золотых", "объект", "от 75 зм"),
        )
        for ((description,name,price) in examples)
            assertEquals(SpellMaterialRequirement(description,name,price),spellMaterialRequirement(description))
    }

    @Test fun conditionalMaterialsAndDimensionsKeepTheirFullContext() {
        val conditional=listOf(
            "25 зм или минералы равноценной стоимости, расходуемые заклинанием" to "25 зм",
            "шестерёнка, стоящая 100 зм за каждый уровень заклинания" to "100 зм",
            "каждый предмет должен стоить как минимум 5 зм" to "от 5 зм",
            "алмаз стоимостью 100 зм или рубин стоимостью 200 зм" to "100 зм · 200 зм",
        )
        for ((description,price) in conditional)
            assertEquals(SpellMaterialRequirement(description,description,price),spellMaterialRequirement(description))
        for (description in listOf("Светлячок","серебряная проволока длиной 20 см","пластина толщиной 2 мм",
            "100 золотых пластинок","0 зм","-100 зм","1 змея"))
            assertEquals(SpellMaterialRequirement(description,description,""),spellMaterialRequirement(description))
        for (source in listOf("""{}""","""{"components":{"m":false}}""","""{"components":{"m":""}}"""))
            assertNull(info(source).materialRequirement)
        assertEquals("Материальный компонент",info("""{"components":{"m":true}}""").materialRequirement?.name)
        assertEquals("bonus_action",info("""{"time":"Бонусное действие"}""").timeKind)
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
