package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.character.number
import ru.dndshare.client.model.*

class StartingShopTest {
    private val bard = CatalogueItem(1, 9, "Бард", "Bard")
    private val candles = CatalogueItem(2, 2, "Свечи", data = buildJsonObject {
        put("available_in_starting_shop", true)
        put("purchase_quantity", 5)
        put("cost", buildJsonObject { put("suggest_id", 3); put("value", 3) })
    })
    private val start = CreationContext(
        CreationDraft(selected = mapOf("charClass" to 1L), buyEquipment = true),
        listOf(bard, candles), HandbookMetadata(),
        WireJson.parseToJsonElement("""{"wealth":{"bard":{"dice":5,"multiplier":10}}}""").jsonObject
    )

    @Test fun purchasesUsePackPriceAndRespectTheRemainingBudget() {
        val ctx = start.copy(draft = start.draft.copy(wealth = start.startingFunds()))
        assertEquals(125, ctx.draft.wealth?.get("gold").number())
        val changed = ctx.buy(candles, 2)
        assertEquals(10, changed.cart.single()["count"].number())
        assertEquals(600, cartCopper(ctx.copy(draft = changed)))
        assertFailsWith<IllegalArgumentException> { ctx.buy(candles, 42) }
        assertTrue(ctx.copy(draft = changed).buy(candles, 0).cart.isEmpty())
    }

    @Test fun cannotPurchasePrivateOrHiddenContent() {
        assertFalse(startingGoods(candles.copy(userId = 12)))
        assertFalse(startingGoods(candles.copy(hidden = true)))
    }
}
