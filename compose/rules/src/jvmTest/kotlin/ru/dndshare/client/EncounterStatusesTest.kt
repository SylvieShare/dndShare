package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class EncounterStatusesTest {
    private fun obj(raw: String) = Json.parseToJsonElement(raw).jsonObject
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

    @Test fun ongoingDamageUsesCreatureDefensesAndAdvancesOnlyItsOwnPhase() {
        val effect = item.copy(data=Json.parseToJsonElement("""
            {"ongoing_damage":{"damage_type":3,"dice_count":3,"dice":"d6","save_ability":2,"save_dc":14,"decrease_on_save":1}}
        """).jsonObject)
        val model = CatalogueItem(30,6,"Волк",data=Json.parseToJsonElement("""
            {"stats":{"dex":14},"saving_throws":{"dex":6},"damage_resistances":[3]}
        """).jsonObject)
        val items = mapOf(4L to effect,30L to model)
        val initial = source.change("wolf") { JsonObject(it + mapOf("itemId" to JsonPrimitive(30),"hpTemp" to JsonPrimitive(2))) }
        fun target(board: EncounterBoard) = board.rows.first().let {
            NpcEffectTarget(it,it.getValue("effectInstances").jsonArray.first().jsonObject,items)
        }
        val start = target(initial)
        assertEquals(4,start.profile("DEX").adjustment)
        val hit = start.resolve(initial,start.mechanic.bind("damage"),11)
        assertEquals(5,hit.rows.first()["hpCurrent"].number())
        assertEquals(0,hit.rows.first()["hpTemp"].number())
        assertEquals("initial_save",target(hit).mechanic.phase)
        assertEquals(instances.last(),hit.rows.first()["effectInstances"].arrayValue().last())
        assertEquals(wolf["states"],hit.rows.first()["states"])
        assertFailsWith<IllegalArgumentException> { start.resolve(hit,start.mechanic.bind("damage"),11) }
        fun save(board: EncounterBoard,total: Int) = target(board).run { resolve(board,mechanic.bind("save"),total) }
        val ended = save(hit,14)
        assertEquals(listOf(instances.last()),ended.rows.first()["effectInstances"].arrayValue())
        val continued = save(hit,13)
        assertEquals("turn_damage",target(continued).mechanic.phase)
        val next = target(continued).run { resolve(continued,mechanic.bind("damage"),3) }
        assertEquals(2,target(save(next,14)).mechanic.count)
        assertEquals(3,target(save(next,13)).mechanic.count)
        assertEquals(source.rows.last(),next.rows.last())
    }

    @Test fun repeatNeedsConfirmedConditionAndPreservesTheOtherInstance() {
        val items = mapOf(4L to item.copy(data=Json.parseToJsonElement("""
            {"repeat_save":{"ability":2,"condition":"В конце хода"}}
        """).jsonObject))
        val first = NpcEffectTarget(wolf,original,items)
        assertFailsWith<IllegalArgumentException> { first.setDifficulty(source,101) }
        val next = first.setDifficulty(source,15)
        val row = next.rows.first()
        val target = NpcEffectTarget(row,row["effectInstances"].arrayValue().first().jsonObject,items)
        assertFailsWith<IllegalArgumentException> { target.mechanic.bind("repeat") }
        val binding = target.mechanic.bind("repeat",true)
        assertEquals(next,target.resolve(next,binding,14))
        assertEquals(listOf(instances.last()),target.resolve(next,binding,15).rows.first()["effectInstances"].arrayValue())
        assertFailsWith<IllegalArgumentException> { NpcEffectTarget(row,original,items) }
    }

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

    @Test fun importedEffectIsEditableWithoutChangingAnotherCopy() {
        val first = obj("""{"effect_id":4,"unknown":"legacy","params":{"level":2}}""")
        val second = obj("""{"effect_id":4,"unknown":"keep"}""")
        val sheet = CharacterSheet("DND5",1,buildJsonObject {
            put("values",buildJsonObject { put("states",JsonArray(listOf(first,second))) })
        },1)
        val edited = first.adjustedEffect(item,null,EffectDurationDraft("minutes","3",""))
        val applied = applySheetPatches(sheet.data,sheet.editEffect(first,edited,mapOf(4L to item),legacyIndex=0))
        val row = applied["values"].objectValue()["states"].arrayValue().first().jsonObject
        assertTrue(row.text("uid").isNotBlank())
        assertEquals(edited,JsonObject(row-"uid"))
        assertEquals(second,applied["values"].objectValue()["states"].arrayValue().last())

        assertFailsWith<IllegalArgumentException> { sheet.editEffect(first,null,emptyMap(),legacyIndex=1) }
        val follow = CatalogueItem(5,15,"Отзвук")
        val source = item.copy(data=obj("""{"on_end_effect":5}"""))
        val removed = applySheetPatches(sheet.data,sheet.editEffect(first,null,mapOf(4L to source,5L to follow),legacyIndex=0))
        val states = removed["values"].objectValue()["states"].arrayValue()
        assertEquals(second,states.first())
        assertEquals(5L,states.last().objectValue()["effect_id"].referenceId())
        assertEquals(4L,states.last().objectValue()["source"].objectValue()["item_id"].referenceId())
    }

    @Test fun newConcentrationReplacesAnImportedInstance() {
        val sheet = CharacterSheet("DND5",1,obj("""{"values":{"states":[{"effect_id":4,"concentration":true}]}}"""),1)
        val next = CatalogueItem(5,15,"Свет",data=obj("""{"concentration":true}"""))
        val changes = selectedStatusPatches(sheet,listOf(4L,5L),mapOf(4L to item,5L to next))
        val row = applySheetPatches(sheet.data,changes)["values"].objectValue()["states"].arrayValue().single().jsonObject
        assertEquals(5L,row["effect_id"].referenceId())
        assertTrue(row.text("uid").isNotBlank())
        assertEquals(JsonPrimitive(true),row["concentration"])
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
