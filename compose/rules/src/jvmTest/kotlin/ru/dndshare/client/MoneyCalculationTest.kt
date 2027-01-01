package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import org.junit.Test
import ru.dndshare.client.character.*

class MoneyCalculationTest {
    @Test
    fun calculatorMatchesArithmeticRoundingAndKeepsLargeIntegerBalances() {
        val input = buildJsonObject { put("1", 4_000_000_000L) }
        assertEquals(4_000_000_014L, moneyCalculation(input, "1", "2+3*4", 1))
        assertEquals(3_999_999_980L, moneyCalculation(input, "1", "(2+3)*4", -1))
        assertEquals(MAX_WALLET_AMOUNT, arithmeticLongAmount(MAX_WALLET_AMOUNT.toString()))
        assertEquals(1L, arithmeticLongAmount("-1.5"))
    }

    @Test
    fun editingOneBalancePreservesAnImportedCurrencyAndOrder() {
        val data=Json.parseToJsonElement("""{"values":{"money":{"order":[1,2],"amounts":{"1":5,"2":9,"custom":7}}}}""").jsonObject
        val sheet=CharacterSheet("DND5",1,data,1)
        val edited=applySheetPatches(data,listOf(sheet.walletBalancePatch("1",21)))
        val money=edited["values"].objectValue()["money"].objectValue()
        assertEquals(listOf(1L,2L),money["order"].arrayValue().map { it.referenceId() })
        assertEquals(Json.parseToJsonElement("""{"1":21,"2":9,"custom":7}"""),money["amounts"])
        assertFailsWith<IllegalArgumentException> { sheet.walletBalancePatch("1",-1) }
    }

    @Test
    fun invalidExpressionsOverspendingAndUnsafeBalancesNeverChangeMoney() {
        val input = buildJsonObject { put("1", 2) }
        assertFails { moneyCalculation(input, "1", "3", -1) }
        assertFails { moneyCalculation(input, "1", "1/0", 1) }
        assertFails { moneyCalculation(input, "1", "alert(1)", 1) }
        assertFails {
            moneyCalculation(buildJsonObject { put("1", MAX_WALLET_AMOUNT) }, "1", "1", 1)
        }
        assertEquals(JsonPrimitive(2), input["1"])
    }
}
