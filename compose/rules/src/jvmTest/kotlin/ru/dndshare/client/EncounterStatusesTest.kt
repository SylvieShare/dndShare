package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class EncounterStatusesTest {
    private val source = EncounterBoard(Json.parseToJsonElement("""
        {"active":true,"round":2,"turnIndex":0,"combatants":[
            {"type":"npc","uid":"wolf","position":"combat","hpCurrent":8,"override":{"hp":10},"initiative":15,"states":[4,{"id":7,"note":"source"}],
            "effectInstances":[{"uid":"one","effect_id":4,"params":{"level":2,"owner":"a"},"concentration":true,
                "source":{"kind":"spell","item_id":50},"duration":{"kind":"rounds","value":2}},
              {"uid":"two","effect_id":4,"params":{"level":1}}]},
            {"type":"player","uid":"hero","charId":7,"position":"combat","initiative":10}
        ]}
    """).jsonObject)
    private val wolf: JsonObject = source.rows.first()
    private val instances: List<JsonElement> = wolf["effectInstances"].arrayValue()
    private val original = instances.first().jsonObject
    private val item = CatalogueItem(4,15,"Покров",data=buildJsonObject { put("level",1);put("max_level",4) })

    @Test fun durationAndLevelBelongToASingleInstance() {
        val duration = EffectDurationDraft("custom","7"," До рассвета ")
        val next = original.adjustedEffect(item,3,duration)
        assertEquals(3,next.effectLevel(item))
        assertEquals("a",next["params"].objectValue().text("owner"))
        assertEquals(original["source"],next["source"])
        assertEquals(JsonPrimitive(true),next["concentration"])
        assertEquals("До рассвета",next["duration"].objectValue().text("text"))
        assertFalse("value" in next["duration"].objectValue())
        val changed = source.editNpcEffect("wolf",original,next)
        assertEquals(wolf["states"],changed.rows.first()["states"])
        assertEquals(instances.last(),changed.rows.first()["effectInstances"].arrayValue().last())
        assertFailsWith<IllegalArgumentException> { changed.editNpcEffect("wolf",original,null) }
        assertFailsWith<IllegalArgumentException> { original.adjustedEffect(item,5,null) }
        val removed = changed.editNpcEffect("wolf",next,null)
        assertEquals(listOf(instances.last()),removed.rows.first()["effectInstances"].arrayValue())
        assertEquals("wolf",removed.current)
        assertEquals(removed.data,applySheetPatches(source.data,removed.patches(source.data)))
    }

    @Test fun manualMarksDoNotDeleteEffectsAndTurnsDoNotConsumeDuration() {
        val next = source.setConditions("wolf",wolf["states"],listOf(7L,8L))
        assertEquals(listOf(7L,8L),next.rows.first().conditionIds())
        assertEquals(wolf["states"].arrayValue().last(),next.rows.first()["states"].arrayValue().first())
        assertEquals(wolf["effectInstances"],next.rows.first()["effectInstances"])
        val advanced = next.advance(false).advance(false)
        assertEquals(3,advanced.round)
        assertEquals(next.rows,advanced.rows)
        assertEquals(2,advanced.advance(true).round)
        assertFailsWith<IllegalArgumentException> { next.setConditions("hero",null,listOf(7L)) }
        assertFailsWith<IllegalArgumentException> { next.setConditions("wolf",wolf["states"],emptyList()) }
        assertEquals(setOf(4L,7L,8L),advanced.rosterItems(emptyList()))
    }

    @Test fun emptySurpriseCanAdvanceAfterTheLastSurprisedActorFalls() {
        val marked = source.change("wolf") { JsonObject(it + ("surprised" to JsonPrimitive(true))) }
        val battle = EncounterBoard(JsonObject(marked.data + ("round" to JsonPrimitive(0))))
        assertEquals("wolf", battle.current)
        val next = battle.adjustHp("wolf", -8)
        assertTrue(next.canFinishSurprise)
        assertEquals("hero", next.advance(false).current)
        assertEquals(1, next.advance(false).round)
        assertEquals(wolf["effectInstances"], next.rows.first()["effectInstances"])
        val noOne = next.move(setOf("hero"),"reserve") { error("unexpected initiative") }
        assertFalse(noOne.canFinishSurprise)
    }

    @Test fun durationValidationAndSheetIdentity() {
        for (kind in effectDurations.keys) assertNotNull(EffectDurationDraft(kind,"3","Условие").document())
        assertNull(EffectDurationDraft("hours","0","").document())
        assertNull(EffectDurationDraft("days","-1","").document())
        assertNull(EffectDurationDraft("custom","","   ").document())
        assertNull(EffectDurationDraft("custom","","a".repeat(201)).document())
        val sheet = CharacterSheet("DND5",1,buildJsonObject { put("values",buildJsonObject {
            put("states",JsonArray(instances))
        }) },1)
        val edited = original.adjustedEffect(item,null,EffectDurationDraft("minutes","5",""))
        val doc = applySheetPatches(sheet.data,sheet.editEffect(original,edited,mapOf(4L to item)))
        assertEquals(edited,doc["values"].objectValue()["states"].arrayValue().first())
        val removed = applySheetPatches(sheet.data,sheet.editEffect(original,null,mapOf(4L to item)))
        assertEquals(listOf(instances.last()),removed["values"].objectValue()["states"].arrayValue())
    }
}
