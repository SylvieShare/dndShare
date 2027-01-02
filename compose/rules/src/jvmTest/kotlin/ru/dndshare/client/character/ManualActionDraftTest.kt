package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*

class ManualActionDraftTest {
    private fun obj(raw: String) = Json.parseToJsonElement(raw).jsonObject
    private fun sheet(vararg actions: JsonObject) = CharacterSheet("DND5",1,buildJsonObject {
        putJsonObject("values") { put("actions",JsonArray(actions.toList())) }
    },4)
    private fun CharacterSheet.save(previous: FeatureAction?,draft: ManualActionDraft) =
        copy(data=applySheetPatches(data,listOf(manualActionPatch(previous,draft.changes(previous)))))
    private fun CharacterSheet.action() = featureActions(this,emptyMap()).single()

    @Test fun timingUsesTheSameLabelsAsSpellsAndCanBeLeftUnset() {
        val hero=sheet()
        val draft=ManualActionDraft(title="  Ритуал  ").selecting("timed")
        assertEquals(ActionTimeDraft("minutes","1"),draft.time)
        for ((kind,unit) in listOf("rounds" to "раунд.","minutes" to "мин.","hours" to "ч.","days" to "дн.")) {
            val row=hero.save(null,draft.copy(time=ActionTimeDraft(kind,"5"))).action()
            assertEquals("Ритуал",row.title)
            assertEquals("5 $unit",actionTimeLabel(row.definition["time"]))
            assertEquals(row.definition["time"],obj("""{"kind":"$kind","value":5}"""))
        }
        val custom=hero.save(null,draft.copy(time=ActionTimeDraft("custom",custom="До рассвета"))).action()
        assertEquals("До рассвета",actionTimeLabel(custom.definition["time"]))
        val cleared=hero.save(null,draft.copy(time=ActionTimeDraft())).action()
        assertNull(cleared.definition["time"])
        assertEquals("",actionTimeLabel(cleared.definition["time"]))
    }

    @Test fun editingTimeAndRequirementsRetainsDescriptionAndOpaqueData() {
        val hero=sheet(obj("""{"uid":"old","title":"Ритуал","action_type":"timed","description":"<b>Огонь</b>",
            "time":{"kind":"minutes","value":"3","unknown":true,"condition":"После заката"},
            "requirements":["Свободная рука",{"future":"keep"},"Компоненты"],"future":{"flag":5}}"""))
        val previous=hero.action()
        val draft=ManualActionDraft.read(previous).copy(requirements="\n У огня  \n\n Нужен мел ",
            time=ActionTimeDraft("hours","2"))
        val next=hero.save(previous,draft)
        val saved=next.action()
        assertEquals(previous.key,saved.key)
        assertEquals("<b>Огонь</b>",saved.description)
        assertEquals(obj("""{"kind":"hours","value":2,"unknown":true,"condition":"После заката"}"""),saved.definition["time"])
        assertEquals(Json.parseToJsonElement("""["У огня",{"future":"keep"},"Нужен мел"]"""),saved.definition["requirements"])
        assertEquals(previous.definition["future"],saved.definition["future"])
        assertEquals("2 ч. · После заката",actionTimeLabel(saved.definition["time"]))
        val switched=next.save(saved,ManualActionDraft.read(saved).selecting("reaction")).action()
        assertNull(switched.definition["time"])
        assertEquals(saved.definition["requirements"],switched.definition["requirements"])
        assertEquals(saved.description,switched.description)
        assertFailsWith<IllegalArgumentException> { next.save(previous,draft) }
        val unset=next.save(saved,ManualActionDraft.read(saved).copy(time=ActionTimeDraft())).action()
        assertNull(unset.definition["time"])
        assertEquals("timed",unset.type)
    }

    @Test fun changingDescriptionDoesNotNormalizeAnImportedTimeOrUnknownConditions() {
        val raw=obj("""{"uid":"a","title":"  Действие  ","action_type":"timed","time":"До заката",
            "requirements":{"future":true},"description":"До"}""")
        val hero=sheet(raw)
        val original=hero.action()
        val draft=ManualActionDraft.read(original)
        assertEquals("До заката",draft.time.custom)
        assertTrue(draft.changes(original).isEmpty())
        val edited=hero.save(original,draft.copy(description="<b>После</b>")).action()
        assertEquals(JsonObject(raw+("description" to JsonPrimitive("<b>После</b>"))),edited.definition)
        assertNotNull(draft.copy(requirements="Новое").issue(original))
    }

    @Test fun invalidDurationAndBlankRequirementsAreHandledBeforeSaving() {
        val draft=ManualActionDraft(title="Ритуал").selecting("timed")
        for (invalid in listOf("", "0", "-2", "1.5", "9223372036854775808")) {
            assertNotNull(draft.copy(time=ActionTimeDraft("minutes",invalid)).issue(null))
        }
        assertNotNull(draft.copy(time=ActionTimeDraft("custom",custom="  ")).issue(null))
        val next=sheet().save(null,draft.copy(requirements="\n Две руки \r\n\nКомпоненты   \n")).action()
        assertEquals(listOf(JsonPrimitive("Две руки"),JsonPrimitive("Компоненты")),next.definition["requirements"].arrayValue())
    }
}
