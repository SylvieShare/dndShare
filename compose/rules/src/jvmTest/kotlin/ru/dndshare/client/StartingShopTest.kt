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

    @Test fun shop2024RetainsBackgroundBudgetAndRestrictsBonuses() {
        val background = CatalogueItem(3, 11, "Артист", data = WireJson.parseToJsonElement(
            """{"starting_gold":50,"ability_options":[1,3,6],"feature":"Гастроли"}""").jsonObject)
        val draft = start.draft.copy(version = "2024", selected = start.draft.selected + ("background" to 3L),
            choices = mapOf("backgroundGold" to listOf("yes")), wealth = start.startingFunds(),
            persona = mapOf("notes" to "Исходная заметка"))
        val ctx = start.copy(draft = draft, allItems = start.allItems + background)
        assertEquals(setOf("STR", "CON", "CHA"), ctx.backgroundAbilityOptions())
        val withItems = ctx.copy(draft = ctx.buy(candles, 2))
        val values = assembleCharacter(withItems).getValue("values").jsonObject
        assertEquals(169, values.getValue("money").jsonObject.getValue("amounts").jsonObject["3"].number())
        assertContains(values.text("notes"), "Исходная заметка")
        assertContains(values.text("notes"), "Гастроли")
        val invalid = ctx.copy(draft = draft.copy(backgroundAsi = mapOf("WIS" to 2, "CON" to 1)))
        assertTrue(creationErrors(invalid, 4).any { it.contains("только характеристикам предыстории") })
    }

    @Test fun cannotPurchasePrivateOrHiddenContent() {
        assertFalse(startingGoods(candles.copy(userId = 12)))
        assertFalse(startingGoods(candles.copy(hidden = true)))
    }
}
