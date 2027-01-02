package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class EncounterOrderTest {
    private val board = EncounterBoard(Json.parseToJsonElement("""
        {"active":true,"round":2,"turnIndex":1,"reserveTabs":[{"id":"wolves","name":"Стая"}],"combatants":[
            {"type":"player","uid":"p","position":"combat","initiative":19,"charId":7},
            {"type":"npc","uid":"a","position":"combat","hpCurrent":8,"initiative":15,"tieBreak":2},
            {"type":"npc","uid":"r","position":"reserve","hpCurrent":2,"reserveTabId":"wolves"},
            {"type":"npc","uid":"b","position":"combat","hpCurrent":5,"initiative":15,"tieBreak":5},
            {"type":"npc","uid":"d","position":"dead","defeatedOnScene":true,"hpCurrent":0,"initiative":10}
        ]}
    """).jsonObject)
    private fun EncounterBoard.stage() = onStage.map { it.text("uid") }
    @Test fun equalInitiativeSurvivesSavingWithoutHandingOffTurn() {
        val swapped = board.reorder("b","a",false,EncounterLane.Scene)
        assertEquals(listOf("p","b","a","d"),swapped.stage())
        assertEquals("a",swapped.current)
        assertEquals(2,swapped.turn)
        assertEquals(2,swapped.round)
        assertEquals(board.rows.map { it.text("uid") },swapped.rows.map { it.text("uid") })
        val restored = EncounterBoard(applySheetPatches(board.data,swapped.patches(board.data)))
        assertEquals(swapped,restored)
        assertEquals("p",restored.advance(false).current)
        assertEquals(3,restored.advance(false).round)
        assertEquals(board,board.reorder("a","p",false,EncounterLane.Scene))
        assertEquals(board,board.reorder("d","b",false,EncounterLane.Scene))
        assertEquals(board,board.reorder("b","missing",false,EncounterLane.Scene))
    }
    @Test fun preparationAndHomeSortPreserveOtherLanes() {
        val ready=board.toggle { error("no roll") }
        val moved=ready.reorder("b","p",false,EncounterLane.Scene)
        assertEquals(listOf("b","p","a","d"),moved.stage())
        assertEquals(ready.rows[2],moved.rows[2])
        val noTies=board.change("a") { JsonObject(it-"tieBreak") }.change("b") { JsonObject(it-"tieBreak") }
        val next=noTies.reorder("b","a",false,EncounterLane.Reserve)
        assertEquals(listOf("b","a"),next.laneRows(EncounterLane.Reserve).map { it.text("uid") })
        assertEquals(noTies.stage(),next.stage())
        assertEquals(noTies.current,next.current)
        assertEquals("combat",next.rows[1].text("position"))
    }

    @Test fun changingInitiativeKeepsTheActorAndDistinguishesZeroFromAnEmptyValue() {
        val moved = board.change("p") { JsonObject(it + ("initiative" to JsonPrimitive(-4))) }
        assertEquals(listOf("a","b","p"), moved.order.map { it.text("uid") })
        assertEquals("a", moved.current)
        assertEquals(0, moved.turn)
        assertEquals(2, moved.round)

        val zero = moved.change("a") { JsonObject(it + ("initiative" to JsonPrimitive(0))) }
        assertEquals("a", zero.current)
        assertEquals(0, zero.rows.first { it.text("uid") == "a" }["initiative"].number())
        val cleared = zero.change("a") { JsonObject(it + ("initiative" to JsonNull)) }
        assertEquals("a", cleared.current)
        assertEquals(JsonNull, cleared.rows.first { it.text("uid") == "a" }["initiative"])
        assertEquals(2, cleared.turn)
    }
    @Test fun movingAcrossLanesDoesNotDuplicateOrResurrect() {
        val home=board.changeLane("a",EncounterLane.Reserve,EncounterLane.Reserve,"wolves") { error("no roll") }
        assertEquals(board.stage(),home.stage())
        val removed=home.changeLane("a",EncounterLane.Scene,EncounterLane.Reserve,"wolves") { error("no roll") }
        assertEquals("b",removed.current)
        assertEquals("wolves",removed.rows[1].text("reserveTabId"))
        assertEquals(JsonNull,removed.rows[1]["initiative"])
        val returned=removed.changeLane("a",EncounterLane.Reserve,EncounterLane.Scene,"wolves") { 17 }
        assertEquals("b",returned.current)
        assertEquals(5,returned.rows.size)
        assertEquals(17,returned.rows[1]["initiative"].number())
        assertEquals(8,returned.rows[1]["hpCurrent"].number())
        assertEquals(board,board.changeLane("d",EncounterLane.Scene,EncounterLane.Reserve,"wolves") { 7 })
        assertEquals(board,board.changeLane("p",EncounterLane.Scene,EncounterLane.Reserve,"wolves") { 7 })
        assertEquals(board,board.changeLane("a",EncounterLane.Scene,EncounterLane.Reserve,"missing") { 7 })
    }
}
