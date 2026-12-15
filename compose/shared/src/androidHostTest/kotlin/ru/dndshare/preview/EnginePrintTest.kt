package ru.dndshare.preview


import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.characters.*

class EnginePrintTest {
    @Test fun frontContainsSlotUsageAndEscapesUserSuppliedText() {
        val sheet=CharacterSheet("DND5",1,Json.parseToJsonElement("""{"values":{
            "lvl":{"level":5},"classes":[{"name":"<test>"}],
            "hp":{"current":17,"ds_success":2,"ds_failure":1,"hitDice":[{"die":"d8","total":5,"used":2}]},
            "spells":{"slot_pools":{"long_rest":[{"level":1,"total":4,"used":1}]},
                      "grants":[{"id":91,"name":"Свет"}]}
        }}""").jsonObject,2)
        val derived=DndDerivedValues(sheet,emptyMap(),HandbookMetadata()).tested()
        val first=dndFront(derived)
        assertEquals(6,first.stats.size)
        assertEquals(18,first.skills.size)
        assertEquals(2,first.successes)
        assertEquals("3 / 5 d8",first.dice)
        val html=printDocument("Тест",printSections(derived),first)
        assertFalse("<test>" in html)
        assertContains(html,"&lt;test&gt;")
        assertContains(html,"Дарованные заклинания")
        assertContains(html,"3 / 4")
    }
}
