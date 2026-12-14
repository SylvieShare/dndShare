package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.red.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.characters.*

class PrintableTest {
    @Test fun neverInterpretUserMarkup() {
        val html = printDocument("<img src='http://outside'>", listOf(
            PrintSection("А & Б", listOf("Имена" to "</td></tr><script>alert('a')</script>"))))
        assertFalse("<img" in html)
        assertFalse("<script" in html)
        assertContains(html, "А &amp; Б")
        assertContains(html, "default-src 'none'")
        assertContains(html, "&lt;script&gt;")
    }

    @Test fun redSkillsUseModifiersAndEachSpecialization() {
        val core=RedCore(Json.parseToJsonElement("""{
            "stats":[{"key":"INT","name":"Интеллект"}],
            "skills":[{"key":"science","name":"Наука","statKey":"INT"},{"key":"perception","name":"Внимание","statKey":"INT"}],
            "templates":[{"key":"solo","name":"Соло","life":[["past","Прошлое"]]}]
        }""").jsonObject)
        val actor=RedPlay(Json.parseToJsonElement("""{
            "stats":{"INT":6,"BODY":6,"WILL":6},"health":{"current":19},
            "roles":[{"key":"solo","rank":4}],
            "skills":[{"key":"science","specialization":"Биология","rank":3},
                      {"key":"science","specialization":"<script>","rank":4}],
            "lifepath":{"roleSpecific":{"past":"У моря"}},
            "netrunning":{"loadedPrograms":[{"key":"Trace","active":true,"rez":4}]}
        }""").jsonObject, core,emptyMap())
        val parts=redPrintSections(actor)
        val fields=parts.flatMap { it.values }.toMap()
        assertEquals("3 (9)",fields["Наука · Биология"])
        assertEquals("4 (10)",fields["Наука · <script>"])
        assertEquals("0 (6)",fields["Внимание"])
        assertEquals("19 / 40",fields["Хиты"])
        assertEquals("REZ 4 · активна",fields["Trace"])
        assertEquals("У моря",fields["Прошлое"])
        val html=printDocument("RED",parts)
        assertFalse("<script>" in html)
        assertContains(html,"&lt;script&gt;")
    }

    @Test fun v20InjuriesKeepTheirSlots() {
        val sheet=CharacterSheet("VTM20",4,Json.parseToJsonElement("""{"values":{
            "health":["bashing","","aggravated"],"money":{"amounts":{"1":30}}
        }}""").jsonObject,2)
        val fields=printSections(DndDerivedValues(sheet,emptyMap(),HandbookMetadata())).flatMap { it.values }.toMap()
        assertEquals("Ушиб",fields["Царапина"])
        assertEquals("—",fields["Травма −1"])
        assertEquals("Тяжёлое ранение",fields["Ранение −1"])
        assertEquals("30",fields["Доллары"])
    }

    @Test fun frontContainsSlotUsageAndEscapesUserSuppliedText() {
        val sheet=CharacterSheet("DND5",1,Json.parseToJsonElement("""{"values":{
            "lvl":{"level":5},"classes":[{"name":"<test>"}],
            "hp":{"current":17,"ds_success":2,"ds_failure":1,"hitDice":[{"die":"d8","total":5,"used":2}]},
            "spells":{"slot_pools":{"long_rest":[{"level":1,"total":4,"used":1}]},
                      "grants":[{"id":91,"name":"Свет"}]}
        }}""").jsonObject,2)
        val derived=DndDerivedValues(sheet,emptyMap(),HandbookMetadata())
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
