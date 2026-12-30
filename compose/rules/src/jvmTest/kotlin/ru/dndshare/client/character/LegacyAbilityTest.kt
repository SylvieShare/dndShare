package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.CatalogueItem

class LegacyAbilityTest {
    private fun json(raw: String) = Json.parseToJsonElement(raw).jsonObject
    private fun sheet(values: String) = CharacterSheet("DND5",1,buildJsonObject { put("values",json(values)) },1)

    @Test fun oldModifiersMatchGoInTheEditorAndLevelPolicy() {
        val old = sheet("""{"stats":{"1":-1,"2":3,"3":"3","4":2,"5":1,"6":0},
            "CON":{"value":null,"other":true},"INT":{"skills":{}}}""")
        val calculated = DndDerivedValues(old,emptyMap()).tested()
        for ((id,expected) in mapOf("STR" to 8,"DEX" to 16,"CON" to 16,"INT" to 14,"WIS" to 12,"CHA" to 10)) {
            assertEquals(expected,calculated.score(id))
            assertEquals(expected,old.statScore(id))
            val draft = StatDraft.read(old,id,StatSection.Ability)!!
            assertEquals(expected.toString(),draft.score.base)
            assertTrue(draft.changes(old).isEmpty())
        }
        val wizard = CatalogueItem(42,9,"Волшебник",nameEn="Wizard")
        val policy = testPolicy(old,mapOf(42L to wizard))
        assertEquals(8,policy.gain(8,null))
        assertEquals(4,policy.gain(8,1))
        assertTrue(policy.classes.getValue("42").missing.isEmpty())
        val draft = StatDraft.read(old,"CON",StatSection.Ability)!!
        val patch = draft.edit(score=draft.score.add().adjust(0){edit("Дар","1")}).changes(old)
        val edited = old.copy(data=applySheetPatches(old.data,patch))
        assertEquals(17,edited.statScore("CON"))
        assertEquals(old.values["stats"],edited.values["stats"])
        assertEquals(JsonPrimitive(true),edited.values["CON"].objectValue()["other"])
        assertFailsWith<IllegalStateException> {
            draft.changes(sheet("""{"CON":{"value":null,"other":true},"stats":{"3":2}}"""))
        }
    }

    @Test fun explicitScoresWinAndUntouchedFieldsAreNotWritten() {
        val old = sheet("""{"stats":{"2":4,"3":4},"DEX":{"value":{"bonuses":[2],"extension":7},
            "skills":{"3":{"override_title":"  Трюк  ","up":1}}},"CON":{"value":13},"STR":{"value":null}}""")
        assertEquals(12,old.statScore("DEX"))
        assertEquals(13,old.statScore("CON"))
        assertEquals(6,testPolicy(old,emptyMap()).gain(8,null))
        for (id in listOf("DEX","CON","STR")) {
            val draft = StatDraft.read(old,id,StatSection.Ability)!!
            assertEquals(old.statScore(id).toLong(),draft.score.total)
            assertTrue(draft.changes(old).isEmpty())
        }
        val skill = StatDraft.read(old,"DEX",StatSection.Skill,"3")!!
        assertTrue(skill.changes(old).isEmpty())
        val changed = skill.edit(rank=2).changes(old).single()
        assertEquals(JsonPrimitive("  Трюк  "),changed.value.objectValue()["override_title"])
    }

    @Test fun increasesUseLegacyScoreAndRespectTheCap() {
        val old = sheet("""{"stats":{"1":5,"2":3}}""")
        val feat = CatalogueItem(55,7,"Дар",data=json("""{"asi":[{"ability":1,"bonus":1},{"ability":2,"bonus":1}]}"""))
        val patches = featStatBonusPatches(old,json("{}"),json("""{"uid":"gift"}"""),feat)
        val next = old.copy(data=applySheetPatches(old.data,patches))
        assertNull(next.values["STR"])
        assertEquals(17,next.statScore("DEX"))
        val values = old.values.toMutableMap()
        appendAdvancementBonus(values,"DEX",2,"Уровень")
        assertEquals(16,values["DEX"].objectValue()["value"].objectValue()["base"].number())
    }
}
