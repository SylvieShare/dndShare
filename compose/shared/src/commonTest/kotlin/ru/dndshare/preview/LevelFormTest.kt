package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.characters.LevelForm

class LevelFormTest {
    private val sheet=CharacterSheet("DND5",7,WireJson.parseToJsonElement(
        """{"values":{"lvl":{"level":4,"exp":6200},"classes":[{"id":51,"level":4}]}}"""
    ).jsonObject,12,true,1,"DND5e",1,"2014")

    @Test fun onlyAnswersReturnToTheMatchingSheet() {
        val form=LevelForm(sheet)
        assertNull(form.snapshot("hero"))
        form.open(6500)
        form.change("classId",JsonPrimitive(52))
        form.change("subclassId",JsonPrimitive(61))
        form.change("hpMethod",JsonPrimitive("roll"))
        form.change("hpRoll",JsonPrimitive(6))
        form.change("choices",WireJson.parseToJsonElement("""{"71":{"gift":[90]}}"""))
        form.plain=true
        val packet=assertNotNull(form.snapshot("hero"))
        val restored=LevelForm(sheet)
        restored.restore("hero",packet)
        assertEquals(form.input,restored.input)
        assertEquals(JsonPrimitive(6500),restored.input?.get("exp"))
        assertTrue(restored.plain)
        restored.close()
        assertNull(restored.snapshot("hero"))
        restored.open()
        assertFalse(restored.plain)
        assertNull(restored.input?.get("hpRoll"))
        assertNull(restored.input?.get("choices"))
        for (different in listOf(sheet.copy(userId=8),sheet.copy(sourceVersionId=2),sheet.copy(version=13))) {
            val other=LevelForm(different)
            other.restore("hero",packet)
            assertNull(other.input)
        }
        val other=LevelForm(sheet)
        other.restore("other",packet)
        assertNull(other.input)
        other.restore("hero","{")
        assertNull(other.input)
    }
}
