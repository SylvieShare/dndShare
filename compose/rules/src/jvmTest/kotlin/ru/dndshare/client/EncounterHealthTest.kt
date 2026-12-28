package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class EncounterHealthTest {
    private val stage = EncounterBoard(Json.parseToJsonElement("""
        {"active":true,"round":2,"turnIndex":0,"combatants":[
            {"type":"npc","uid":"wolf","position":"combat","initiative":18,"hpCurrent":8,"hpTemp":3,
             "hpDsFailure":2,"hpDsSuccess":1,"reserveTabId":"pack","override":{"name":"Волк","hp":12,"dex":15}},
            {"type":"npc","uid":"bat","position":"combat","initiative":9,"hpCurrent":2,"itemId":94},
            {"type":"player","uid":"hero","position":"reserve","charId":7}
        ]}
    """).jsonObject)
    private val wolf = stage.rows.first()
    private val bat = stage.rows[1]
    private val item = CatalogueItem(94,6,"Мышь",data=buildJsonObject { put("hp", 6) })

    @Test fun playerReturnKeepsTheActingCreatureAndPreparedInitiative() {
        val member = Json.parseToJsonElement("""{"charId":7,"charUuid":"ari","canOpenSheet":true}""").jsonObject
        val scene = stage.move(setOf("hero"),"combat") { 22 }
        assertEquals("wolf",scene.current)
        val down = scene.move(setOf("hero"),"dead") { error("reroll") }
        val returned = down.returnPlayer("hero",member)
        assertEquals("wolf",returned.current)
        assertEquals(1,returned.turn)
        assertEquals(2,returned.round)
        assertEquals(scene.rows.last().text("initiative"),returned.rows.last().text("initiative"))
        assertEquals(scene.rows.last().text("tieBreak"),returned.rows.last().text("tieBreak"))
        assertFailsWith<IllegalArgumentException>{ returned.returnPlayer("hero",member) }
        assertFailsWith<IllegalArgumentException>{ down.returnPlayer("hero",JsonObject(member- "canOpenSheet")) }
        assertFailsWith<IllegalArgumentException>{ down.returnPlayer("hero",JsonObject(member+("charId" to JsonPrimitive(8)))) }
        val reserve = stage.move(setOf("hero"),"dead") { error("reroll") }
        assertEquals("reserve",reserve.returnPlayer("hero",member).rows.last().text("position"))
        assertFailsWith<IllegalArgumentException>{ down.returnPlayer("wolf",member) }
    }

    @Test fun absorbThenHealFromCatalogueWithoutFreezingMaximum() {
        val wounded = stage.adjustHp("wolf", -5)
        assertEquals(HealthPools(6,12,0), wounded.rows.first().npcHealth())
        val healed = wounded.applyHealth("bat", bat.npcHealth(item)!!, HealthOperation.Heal, Int.MAX_VALUE, item)
        assertEquals(HealthPools(6,6,0), healed.rows[1].npcHealth(item))
        assertFalse("override" in healed.rows[1])
        assertNull(bat.npcHealth(item.copy(id=95)))
        assertNull(bat.npcHealth())
        assertFailsWith<IllegalArgumentException> { stage.adjustHp("bat", 8) }
        assertFailsWith<IllegalArgumentException> { stage.adjustHp("hero", -1) }
        assertFailsWith<IllegalArgumentException> { wounded.applyHealth("wolf", wolf.npcHealth()!!, HealthOperation.Heal, 5) }
    }

    @Test fun downDefeatAndRevivalKeepTurnAndOriginalGroup() {
        val down = stage.adjustHp("wolf", -11)
        assertEquals("bat", down.current)
        val dead = down.move(setOf("wolf"), "dead") { error("unexpected roll") }
        val row = dead.rows.first()
        assertTrue(row in dead.onStage)
        assertFailsWith<IllegalArgumentException> { dead.move(setOf("wolf"), "combat") { 2 } }
        for (invalid in listOf(0,13)) assertFailsWith<IllegalArgumentException> { dead.reviveNpc("wolf",row,invalid) }
        val restored = dead.reviveNpc("wolf",row,4)
        assertEquals("bat", restored.current)
        assertEquals(2,restored.round)
        val live = restored.rows.first()
        assertEquals("combat",live.text("position"))
        assertEquals("pack",live.text("reserveTabId"))
        assertEquals(18, live["initiative"].number())
        assertEquals(4, live["hpCurrent"].number())
        assertEquals(JsonPrimitive(0),live["hpDsFailure"])
        assertEquals(JsonPrimitive(0),live["hpDsSuccess"])
        assertFalse("defeatedOnScene" in live)
        assertEquals(restored.data,applySheetPatches(dead.data,restored.patches(dead.data)))
    }

    @Test fun catalogueFormulaUsesCombatFieldsAndIndependentRolls() {
        val template = item.copy(data = Json.parseToJsonElement(
            """{"hp":1,"combat":{"hp":13,"hp_formula":"(2d8 + 4)"}}""").jsonObject)
        assertEquals(13, template.initialNpcHp())
        assertEquals(13, bat.npcHealth(template)?.maximum)
        val average = item.copy(data = buildJsonObject { put("hp_formula","(3d6 - 1)") })
        assertEquals(9, average.initialNpcHp())
        assertNull(rollNpcHealth("2001d8"))
        val created = stage.add(template,"Страж",13,"enemy",8,true,kotlin.random.Random(42))
        val copies = created.rows.takeLast(8)
        assertTrue(copies.map { it.npcHealth()?.maximum }.distinct().size > 1)
        assertTrue(copies.all { it.npcHealth()!!.current in 6..20 && it.npcHealth()!!.current == it.npcHealth()!!.maximum })
        val result = rollDice("2d8+4") { 8 }
        val rolled = stage.rerollHealth("wolf",wolf,result).rows.first()
        assertEquals(HealthPools(20,20,0),rolled.npcHealth())
        assertEquals(15,rolled["override"].objectValue()["dex"].number())
        assertEquals(JsonPrimitive(0),rolled["hpDsFailure"])
    }

    @Test fun reserveAndManualValuesPreserveOtherFields() {
        val manual = stage.editHealth("wolf", wolf, HealthPools(11,14,4))
        assertEquals(15,manual.rows.first()["override"].objectValue()["dex"].number())
        val alive = manual.applyHealth("wolf",manual.rows.first().npcHealth()!!,HealthOperation.Temporary,3)
        assertEquals(HealthPools(11,14,7),alive.rows.first().npcHealth())
        val stored = alive.move(setOf("wolf"),"reserve") { 1 }.move(setOf("wolf"),"dead") { 2 }
        val revived = stored.reviveNpc("wolf",stored.rows.first(),5).rows.first()
        assertEquals("reserve",revived.text("position"))
        assertEquals(JsonNull,revived["initiative"])
        assertEquals(HealthPools(5,14,7),revived.npcHealth())
        assertFailsWith<IllegalArgumentException> { manual.editHealth("wolf",wolf, HealthPools(3,4,0)) }
        assertFailsWith<IllegalArgumentException> { stage.editHealth("wolf",wolf, HealthPools(8,4,0)) }
    }
}
