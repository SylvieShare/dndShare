package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RedArchitectureTest {
    private fun json(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val source=json("""{"values":{"netrunning":{"connected":true,"actionsRemaining":2,"untouched":true,
        "nodes":[{"uid":"gate","type":"password","dv":11},{"uid":"room","parentUid":"gate","type":"file","dv":8},
        {"uid":"ice","parentUid":"room","type":"blackIce","key":"ice-card","speed":3,"rez":4}],
        "nodeUid":"gate"}}}""")
    private fun run(doc:JsonObject=source)=RedArchitecture(RedPlay(doc["values"].objectValue(),RedCore(json("{}")),emptyMap()).deck)
    private fun change(fields:JsonObject) = JsonObject(source+("values" to buildJsonObject {
        put("netrunning",JsonObject(source["values"].objectValue()["netrunning"].objectValue()+fields))
    }))

    @Test fun travelUsesEdgesAndReturnsToTheParentAfterRemovingALeaf() {
        val board=run()
        assertFailsWith<IllegalArgumentException> { board.move("room") }
        assertFailsWith<IllegalArgumentException> { board.move("ice") }
        assertFailsWith<IllegalArgumentException> { board.remove("gate") }
        assertFailsWith<IllegalArgumentException> { board.move("missing") }
        val starting=change(json("""{"nodeUid":"room"}"""))
        val open=run(starting)
        assertNull(open.moveError("gate"))
        val moved=applySheetPatches(starting,open.move("ice"))
        assertEquals("ice",run(moved).selected?.text("uid"))
        val removal=run(moved).remove("ice")
        val end=applySheetPatches(moved,removal)
        assertEquals("room",run(end).selected?.text("uid"))
        assertEquals(2,run(end).nodes.size)
        val history=sheetHistoryStep(moved,removal)
        assertEquals(moved,applySheetPatches(end,historyEdit(history,end,false).patches))
        assertFailsWith<IllegalArgumentException> { run(change(json("""{"nodeUid":"room","immobilizedTurns":1}"""))).move("gate") }
    }

    @Test fun newRoomKeepsUnknownValuesAndPresetAndDoesNotMutateSource() {
        val preset=CatalogueItem(5,2,"Дух",data=json("""{"red_key":"ice","red_kind":"blackIce","facts":{"atk":7,"rez":9,"speed":4}}"""))
        val draft=DiscoveredRoom(parent="room").choose(preset)
        val patch=run().add(draft,mapOf("ice" to preset))
        val created=applySheetPatches(source,patch)
        val node=run(created).nodes.last()
        assertEquals("room",node.text("parentUid"))
        assertEquals(7,node["attack"].number())
        assertEquals(9,node["rez"].number())
        assertEquals("ice",node.text("key"))
        assertEquals(3,run().nodes.size)
        assertEquals(JsonPrimitive(true),created["values"].objectValue()["netrunning"].objectValue()["untouched"])
        assertFailsWith<IllegalArgumentException> { run().add(draft.copy(parent="absent"),mapOf("ice" to preset)) }
        assertFailsWith<IllegalArgumentException> { run().add(draft.copy(type=NetRoom.File),mapOf("ice" to preset)) }
    }

    @Test fun requestContainsTheTargetButOnlyTheServerResolvesIt() {
        val board=run()
        val check=board.actions("gate").single()
        assertEquals("backdoor",check.text("mode"))
        assertEquals("gate",check.text("targetNodeUid"))
        assertEquals(11,check["dv"].number())
        assertNull(board.nodes.first()["unlocked"])
        val actions=board.actions("ice")
        assertEquals(listOf("speed","zap","slide",""),actions.map { it.text("mode") })
        assertEquals("net-threat",actions.last().text("kind"))
        val empty=run(change(json("""{"actionsRemaining":0}""")))
        assertTrue(empty.actions("gate").isEmpty())
        assertEquals(2,empty.actions("ice").size)
        assertTrue(run(change(json("""{"connected":false}"""))).actions("ice").isEmpty())
        assertTrue(run(change(json("""{"slideUsed":true}"""))).actions("ice").none { it.text("mode")=="slide" })
    }

    @Test fun projectConsumesExactlyTheAvailableActionsAndSurvivesANewTurn() {
        assertFailsWith<IllegalArgumentException> { run().invest() }
        var doc=change(json("""{"nodeUid":"ice"}"""))
        doc=applySheetPatches(doc,run(doc).project("Отвлечь духа",3,11))
        doc=applySheetPatches(doc,run(doc).invest())
        assertEquals(2,run(doc).progress)
        assertFalse(run(doc).ready)
        val next=json("""{"values":{"netrunning":${doc["values"].objectValue()["netrunning"].objectValue().set("actionsRemaining" to JsonPrimitive(3))}}}""")
        val final=applySheetPatches(next,run(next).invest())
        assertEquals(2,final["values"].objectValue()["netrunning"].objectValue()["actionsRemaining"].number())
        assertEquals(3,run(final).progress)
        assertEquals(11,run(final).projectRoll()["dv"].number())
        assertFalse(run(final).canInvest)
        val edited=applySheetPatches(final,run(final).project("Новое задание",4,10))
        assertEquals(0,run(edited).progress)
    }
}
