package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class EncounterReservesTest {
    private val source = EncounterBoard(Json.parseToJsonElement("""
        {"active":true,"round":4,"turnIndex":1,"map":"bay","combatants":[
            {"type":"player","uid":"p","position":"combat","initiative":19,"charId":7},
            {"type":"npc","uid":"a","position":"combat","hpCurrent":8,"initiative":15,"override":{"hp":10}},
            {"type":"npc","uid":"b","position":"reserve","hpCurrent":5,"override":{"hp":6}},
            {"type":"npc","uid":"c","position":"dead","defeatedOnScene":true,"hpCurrent":0,"initiative":10}
        ]}
    """).jsonObject)
    private val pack = EncounterReserves(source).create(" Стая ", "wolves")
    private val grouped = EncounterReserves(pack).assign(setOf("a","b","c"),"wolves")

    @Test fun tabsAreOptionalAndPermanentReserveCannotBeEdited() {
        val homes = EncounterReserves(source)
        assertEquals(listOf(ReserveTab(DefaultReserve,"Запас")),homes.tabs)
        assertTrue(source.patches(source.data).isEmpty())
        assertEquals(3,homes.members(DefaultReserve).size)
        assertEquals(DefaultReserve,homes.resolve("lost"))
        assertFailsWith<IllegalArgumentException> { homes.create("new",DefaultReserve) }
        assertFailsWith<IllegalArgumentException> { homes.remove(DefaultReserve) }
        assertFailsWith<IllegalArgumentException> { homes.rename(DefaultReserve,"new") }
        assertFailsWith<IllegalArgumentException> { homes.assign(setOf("p"),DefaultReserve) }
        assertFailsWith<IllegalArgumentException> { homes.create("  ") }
        assertFailsWith<IllegalArgumentException> { homes.create("X".repeat(256)) }
        assertEquals(pack.data,applySheetPatches(source.data,pack.patches(source.data)))
        assertEquals(1,pack.patches(source.data).size)
        assertEquals("Стая",EncounterReserves(pack).tabs.last().name)
    }

    @Test fun deleteReturnsEveryMemberWithoutMovingRevivingOrChangingTurns() {
        val renamed = EncounterReserves(grouped).rename("wolves","Север")
        assertEquals("Север",EncounterReserves(renamed).tabs.last().name)
        val next = EncounterReserves(renamed).remove("wolves")
        assertEquals(source.rows,next.rows)
        assertEquals("a",next.current)
        assertEquals(source.round,next.round)
        assertEquals("bay",next.data.text("map"))
        val patches = next.patches(renamed.data)
        assertEquals(2,patches.size)
        assertEquals(next.data,applySheetPatches(renamed.data,patches))
        assertEquals(DefaultReserve,EncounterReserves(next).resolve("wolves"))
    }

    @Test fun groupMovesSkipDeadRowsAndRetainHomeAndActiveActor() {
        val targets = EncounterTargets(grouped,setOf("p","a","b","c","missing"))
        assertEquals(setOf("a","b","c"),targets.npcs)
        assertEquals(setOf("b"),targets.moving("combat"))
        assertEquals(setOf("a","p"),targets.moving("reserve"))
        assertEquals(setOf("a","p","b"),targets.moving("dead"))
        val next = grouped.move(targets.moving("combat"),"combat") { 22 }
        assertEquals("a",next.current)
        assertEquals(3, EncounterReserves(next).members("wolves").size)
        val pulled = next.move(setOf("b"),"reserve") { error("unexpected initiative") }
        assertEquals(5,pulled.rows[2]["hpCurrent"].number())
        assertEquals("wolves",pulled.rows[2].text("reserveTabId"))
        assertEquals("dead",pulled.rows[3].text("position"))
    }

    @Test fun copyAndRemoveDoNotConfusePlayersHomesOrTurns() {
        val marked = grouped.configureNpc("a","Берег","minion","#a38bfc","C")
        assertEquals("C",marked.rows[1].text("markerLetter"))
        val swapped = marked.configureNpc("b","","ally","","C")
        assertEquals("C",swapped.rows[2].text("markerLetter"))
        assertEquals("A",swapped.rows[1].text("markerLetter"))
        val copies = swapped.copyNpc("a",2)
        assertEquals(5,copies.rows.drop(1).map { it.text("markerLetter") }.distinct().size)
        for (row in copies.rows.takeLast(2)) {
            assertEquals("wolves",row.text("reserveTabId"))
            assertEquals("Берег",row.text("note"))
            assertEquals("reserve",row.text("position"))
            assertEquals(JsonNull,row["initiative"])
            assertEquals(8,row["hpCurrent"].number())
            assertEquals(JsonArray(emptyList()),row["impactHistory"])
        }
        assertFailsWith<IllegalArgumentException> { copies.removeNpcs(setOf("p","a")) }
        val removed = copies.removeNpcs(setOf("a","b"))
        assertEquals("p",removed.current)
        assertEquals(4,removed.rows.size)
        assertEquals(4,removed.round)
        assertEquals("bay",removed.data.text("map"))
    }

    @Test fun importsAndCopiesOnlyAssignNewCreatures() {
        val block = Json.parseToJsonElement("""
            {"type":"combat","data":{"creatures":[{"kind":"simple","name":"Волк","hp":6,"count":3}]}}
        """).jsonObject
        val added = pack.addToReserve("wolves") { it.importBlock(block,emptyMap()) }
        assertEquals(source.rows,added.rows.take(4).map { JsonObject(it - "markerLetter") })
        assertEquals(3,EncounterReserves(added).members("wolves").size)
        val fresh = added.addToReserve("wolves") { it.add(null,"Вожак",12,"enemy",1) }
        assertEquals(4,EncounterReserves(fresh).members("wolves").size)
        assertEquals(8,fresh.rows.map { it.text("uid") }.distinct().size)
        assertEquals("a",fresh.current)
    }
}
