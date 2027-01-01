package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class GameplayControlsTest {
    private val item = CatalogueItem(73,24,"Лампа",data=Json.parseToJsonElement("""
        {"use_resources":[{"key":"glow","initial_charges":{"mode":"roll","formula":"2d4-2"}},
        {"key":"light","initial_charges":{"mode":"fixed","value":2}}]}
    """).jsonObject)
    @Test fun stocksAndFormulaGuardrails() {
        assertEquals(0..6,chargeRange("2d4−2"))
        assertEquals(2..7,chargeRange("8-1к6"))
        for (invalid in listOf("1d4-2","d100+1","2d10*3","1d6{a}","")) assertFails { chargeRange(invalid) }
        assertFails { newItemParams(item,emptyMap()) }
        val fresh = newItemParams(item,mapOf("glow" to "0"))
        val state = fresh.getValue("magic").jsonObject
        assertEquals(0,initialChargeValue(state,"glow"))
        assertEquals(2,initialChargeValue(state,"light"))
        assertEquals(2,state.getValue("resource_counts").jsonObject["light"].number())
        assertFailsWith<IllegalArgumentException> {
            initializeMagicCharges(item,fresh,newItemParams(item,mapOf("glow" to "5")))
        }
        val forged = JsonObject(mapOf("magic" to JsonObject(state + ("resource_maxima" to
            JsonObject(mapOf("glow" to JsonPrimitive(5)))))))
        assertEquals(0,initialChargeValue(initializeMagicCharges(item,fresh,forged).getValue("magic").jsonObject,"glow"))
    }
    @Test fun formulaRollsRejectInvalidAndUnboundedInput() {
        for (invalid in listOf("", "2001d20", "1d1", "1d100000", "2d6;alert(1)", "20000"))
            assertFails { rollDice(invalid) { sides -> sides } }
        val rolled=rollDice("2d6+3") { sides -> sides }
        assertEquals(2,rolled.dice.size)
        assertEquals(15,rolled.total)
    }

    @Test fun walletDoesNotLoseLargeAmounts() {
        val totals = buildJsonObject { put("3",3000000000L) }
        assertEquals(3000000045L,moneyCalculation(totals,"3","3 × (30 ÷ 2)",1))
        assertFailsWith<IllegalArgumentException> { moneyCalculation(totals,"3","3000000001",-1) }
        assertFailsWith<IllegalArgumentException> { moneyCalculation(totals,"3","1/0",1) }
    }
}
