package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class ManualSheetRowsTest {
    private fun sheet(fields:String)=CharacterSheet("DND5",1,Json.parseToJsonElement("""{"values":{$fields}}""").jsonObject,5)
    private fun CharacterSheet.apply(edits:List<SheetPatch>)=copy(data=applySheetPatches(data,edits))
    private val source=sheet("""
        "resources":[null,{"title":"А","value":2,"total":3,"short_rest":true,"extra":42},
            {"future":[42]},"legacy",{"title":"Б","value":1,"total":4},{"value":{"formula":"future"}}],
        "resource_visibility":["legacy"],
        "defenses":[[],{"kind":"resistance","damage_type":2,"custom":true},{"kind":"future","damage_type":5},null],
        "proficiencies":{"Доспехи":[null,"Кожа",{"future":1},["unknown"],{"title":"Латы","source":2}],
            "Свои":[{"unknown":true}]}
    """)

    @Test fun changingAndMovingRowsLeavesOpaqueValuesUntouched() {
        val draft=ResourceDraft.read(source)
        assertEquals(4,draft.preserved)
        assertEquals(listOf("А","Б"),draft.rows.map { it.text("title") })
        assertTrue(draft.changes(source).isEmpty())
        assertFalse(draft.canEditVisibility)
        val edits=draft.update(0,"title",JsonPrimitive("Метка")).move(0,1).changes(source)
        val next=source.apply(edits)
        val raw=next.values["resources"].arrayValue()
        for(i in listOf(0,2,3,5))assertEquals(source.values["resources"].arrayValue()[i],raw[i])
        assertEquals(42,raw[4].objectValue()["extra"].number())
        assertEquals("Метка",raw[4].objectValue().text("title"))
        assertEquals(source.values["resource_visibility"],next.values["resource_visibility"])
        val deleted=next.apply(ResourceDraft.read(next).remove(0).changes(next))
        assertEquals(raw.filterIndexed { i,_->i!=1 },deleted.values["resources"].arrayValue())
        assertFailsWith<IllegalArgumentException>{ draft.remove(0).changes(next) }
        val step=sheetHistoryStep(source.data,edits)
        assertEquals(source.data,next.apply(historyEdit(step,next.data,false).patches).data)
    }

    @Test fun liveCountersAndRestUseDocumentIndicesAndRejectStaleRows() {
        val pools=resourceControls(source,emptyMap())
        assertEquals(listOf("manual:resources:1","manual:resources:4"),pools.map { it.key })
        val used=source.apply(listOf(resourceValuePatch(source,pools.last(),0)))
        val rows=used.values["resources"].arrayValue()
        assertEquals(0,rows[4].objectValue()["value"].number(-1))
        assertEquals(JsonNull,rows.first())
        assertFailsWith<IllegalArgumentException> { resourceValuePatch(used,pools.last(),2) }
        val rested=used.apply(prepareRest(DndDerivedValues(used,emptyMap()).tested(),"short").changes)
        assertEquals(3,rested.values["resources"].arrayValue()[1].objectValue()["value"].number())
        assertEquals(rows.drop(2),rested.values["resources"].arrayValue().drop(2))
    }

    @Test fun protectionsAndTrainingKeepUnrecognizedEntriesAndMetadata() {
        val armor=DefenseDraft.read(source)
        assertEquals(3,armor.preserved)
        assertEquals(1,sheetDefenses(source,emptyMap()).size)
        val after=source.apply(armor.update(0,kind="immunity").changes(source))
        val defenses=after.values["defenses"].arrayValue()
        assertEquals("immunity",defenses[1].objectValue().text("kind"))
        assertEquals(JsonPrimitive(true),defenses[1].objectValue()["custom"])
        assertEquals(source.values["defenses"].arrayValue().drop(2),defenses.drop(2))
        val draft=TrainingDraft.read(source)
        assertEquals(listOf("Кожа","Латы"),draft.tags("Доспехи"))
        assertEquals(3,draft.preserved("Доспехи"))
        assertFailsWith<IllegalArgumentException> { draft.drop("Свои") }
        val next=source.apply(draft.remove("Доспехи",0).changes(source))
        assertEquals(listOf("Латы"),DndDerivedValues(next,emptyMap()).proficiencyGroups()["Доспехи"])
        assertEquals(source.values["proficiencies"].objectValue()["Доспехи"].arrayValue().filterIndexed { i,_->i!=1 },
            next.values["proficiencies"].objectValue()["Доспехи"].arrayValue())
    }

    @Test fun advancementPreservesRepeatedOpaqueRowsAndRejectsReplacingUnknownGroups() {
        val hero=sheet(""""proficiencies":{"Доспехи":[null,null,{"title":"Латы","book":7}],"Языки":{"custom":1}}""")
        val values=hero.values.toMutableMap()
        values.grantProficiencies("Доспехи",listOf("латы","Щиты","Щиты"),false)
        val rows=values["proficiencies"].objectValue()["Доспехи"].arrayValue()
        assertEquals(hero.values["proficiencies"].objectValue()["Доспехи"].arrayValue(),rows.take(3))
        assertEquals(JsonPrimitive("Щиты"),rows.last())
        assertEquals(4,rows.size)
        values.grantProficiencies("Языки",listOf("Общий"),true)
        assertFailsWith<IllegalArgumentException>{ values.grantProficiencies("Языки",listOf("Общий"),false) }
        assertEquals(hero.values["proficiencies"].objectValue()["Языки"],values["proficiencies"].objectValue()["Языки"])
    }

    @Test fun unknownContainerDoesNotDisableIndependentSettings() {
        val old=sheet(""""resources":{"legacy":5},"resource_visibility":{"locked":{"other":1}}""")
        val draft=ResourceDraft.read(old)
        assertFalse(draft.canEditRows)
        assertFailsWith<IllegalArgumentException> { draft.add() }
        val pool=ResourceControl("class","Класс",1,2,buildJsonObject {},emptyList(),1)
        assertFailsWith<IllegalArgumentException> { draft.show(pool.copy(key="locked"),true) }
        val edit=draft.show(pool,false).changes(old)
        assertEquals(sheetPath("values","resource_visibility"),edit.single().path)
        assertEquals(old.values["resources"],old.apply(edit).values["resources"])
    }
}
