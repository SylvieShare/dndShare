package ru.dndshare.preview

import kotlin.test.*
import kotlin.random.Random
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.preview.characters.PersonalField

class PersonalFieldTest {
    private val notes=PersonalField("notes")
    private val red=PersonalField("notes","lifepath")
    private fun values(text:String)=Json.parseToJsonElement(text).jsonObject

    @Test fun nestedNotesUseSeparateDraftAndPreserveUnknownFields() {
        assertEquals("notes",notes.draftKey)
        assertNotEquals(notes.draftKey,red.draftKey)
        val before=values("""{"values":{"notes":"other","lifepath":{"notes":"old","general":{"age":2},"extra":[1]}}}""")
        val data=before.getValue("values").jsonObject
        val patch=red.patch(data,"old","new")
        assertEquals(sheetPath("values","lifepath","notes"),patch.path)
        assertEquals(values(before.toString().replace("old","new")),applySheetPatches(before,listOf(patch)))
        assertFailsWith<IllegalArgumentException> { red.patch(data,"stale","new") }
    }

    @Test fun missingParentIsCreatedButOpaqueValuesCannotBeReplaced() {
        for (raw in listOf("{}","""{"lifepath":null}""")){
            val data=values(raw)
            val edited=applySheetPatches(buildJsonObject { put("values",data) },listOf(red.patch(data,"","text")))
            assertEquals(JsonPrimitive("text"),red.value(edited.getValue("values").jsonObject))
        }
        for(raw in listOf("""{"lifepath":[]}""","""{"lifepath":"unknown"}""","""{"lifepath":{"notes":false}}""",
            """{"lifepath":{"notes":{"other":"keep"}}}""")){
            assertFalse(red.editable(values(raw)))
            assertFailsWith<IllegalArgumentException> { red.patch(values(raw),"","new") }
        }
    }

    @Test fun formulaDoesNotNeedCharacterStatsOrD20Modes(){
        val request=SheetRollRequest("Находка",kind="formula",formula="2d6+1d4-2",manualMode="advantage")
        val rolled=rollSheetFormula(request,Random(19))
        assertEquals("normal",rolled.mode)
        assertNull(rolled.selected)
        assertEquals(3,rolled.rolls.size)
        assertEquals(rolled.rolls.sum()-2,rolled.total)
        assertEquals(request.formula,rolled.expression)
    }
}
