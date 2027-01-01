package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.character.MagicEquipmentKind
import ru.dndshare.client.character.number
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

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

    @Test fun restoredOverdraftIsNeverShownAsZero() {
        assertEquals("−1 зм 2 см 3 мм",shopCoins(-123))
        assertEquals("−1 мм",shopCoins(-1))
        assertEquals("0 зм",shopCoins(0))
        assertEquals("5 зм 3 мм",shopCoins(503))
    }

    @Test fun purchasesUsePackPriceAndRespectTheRemainingBudget() {
        val ctx = start.copy(draft = start.draft.copy(wealth = start.startingFunds()))
        assertEquals(125, ctx.draft.wealth?.get("gold").number())
        val changed = ctx.buy(candles, 2)
        assertEquals(10, changed.cart.single()["count"].number())
        assertEquals(600L, ctx.copy(draft = changed).shopBalance().spent)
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
        val allowed = ctx.backgroundAbilityOptions()
        assertEquals(setOf("STR", "CON", "CHA"), allowed)
        val split = BackgroundPattern.Split
        val one = split.toggle(emptyMap(), "STR", 2, allowed)
        assertEquals(one, split.toggle(one, "CHA", 2, allowed))
        assertEquals(one, split.toggle(one, "STR", 1, allowed))
        assertEquals(one, split.toggle(one, "DEX", 1, allowed))
        assertTrue(split.toggle(one,"STR",2,allowed).isEmpty())
        val full = split.toggle(one,"CHA",1,allowed)
        assertNotNull(ctx.backgroundBonusError())
        assertNull(ctx.copy(draft = draft.copy(backgroundAsi=full)).backgroundBonusError())
        assertNull(ctx.copy(draft = draft.copy(backgroundAsi=allowed.associateWith { 1 })).backgroundBonusError())
        assertTrue(creationErrors(ctx,3).any { "прибавки" in it })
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

    @Test fun measuredGoodsUseActualLengthAndKeepDistinctInstances() {
        val rope = CatalogueItem(4, 2, "Верёвка", data = buildJsonObject {
            put("available_in_starting_shop", true)
            put("measurement", "length")
            put("unit_cost_copper", 2)
        })
        val ctx = start.copy(allItems = start.allItems + rope, draft = start.draft.copy(wealth = start.startingFunds()))
        assertEquals(100, itemCopper(rope))
        val first = ctx.copy(draft = ctx.addPurchase(rope))
        val both = first.copy(draft = first.addPurchase(rope, buildJsonObject { put("length_ft", 20) }))
        assertEquals(140L, both.shopBalance().spent)
        assertEquals(2, both.draft.cart.size)
        val changed = both.copy(draft = both.adjustPurchase(0, 2))
        assertEquals(240L, changed.shopBalance().spent)
        val values = assembleCharacter(changed).getValue("values").jsonObject
        val wallet = values.getValue("money").jsonObject.getValue("amounts").jsonObject
        assertEquals(122, wallet["3"].number())
        assertEquals(6, wallet["2"].number())
        val inventory = values.getValue("items").jsonObject.getValue("sections").jsonArray.first().jsonObject
        assertEquals(listOf(50,20), inventory.getValue("items").jsonArray.map { it.jsonObject.getValue("params").jsonObject["length_ft"].number() })
    }

    @Test fun missingProductsMustBeRemovableAndCannotBecomeFree() {
        val draft = start.copy(draft = start.draft.copy(wealth = start.startingFunds())).addPurchase(candles)
        val ctx = start.copy(draft = draft, allItems = listOf(bard))
        assertNotNull(ctx.shopBalance().problem)
        assertFailsWith<IllegalArgumentException> { assembleCharacter(ctx) }
        assertTrue(ctx.adjustPurchase(0, 0).cart.isEmpty())
    }

    @Test fun choosingSecondSlotFirstPreservesOrderAndChangingBranchClearsOnlyItsPicks() {
        val pick = EquipmentPick("tool", "Инструмент", 2, listOf(candles))
        val first = EquipmentBranch("a","A",emptyList(),listOf(pick),0)
        val second = EquipmentBranch("b","B",emptyList(),emptyList(),0)
        val group = EquipmentGroup("gear","",listOf(first,second))
        val draft = CreationDraft().selectEquipment(group,first).pickEquipment(group.id,pick,1,candles.id)
        val row = draft.equipmentChoices.getValue(group.id).jsonObject
        assertEquals("[null,2]", row.getValue("picks").jsonObject.getValue("tool").toString())
        assertEquals(draft, draft.selectEquipment(group, first))
        assertFalse("picks" in draft.selectEquipment(group, second).equipmentChoices.getValue(group.id).jsonObject)
    }

    @Test fun changingBudgetKeepsRedClothingSeparateFromCash() {
        val coat = CatalogueItem(44, 21, "Куртка", data = WireJson.parseToJsonElement(
            """{"red_kind":"clothing","red_key":"coat","facts":{"price":500}}""").jsonObject)
        val items = mapOf("coat" to coat)
        val first = RedDraft(method = "complete")
        val offer = assertNotNull(redBudget(first, items).offer(coat))
        assertEquals("fashion", offer.pool)
        val after = redBudget(first.copy(cart = listOf(offer)), items)
        assertEquals(RedBudget(2550.0, 300.0), after)
        assertEquals("general", after.offer(coat)?.pool)
        val moved = redBudget(first.copy(cart = listOf(offer.copy(pool = "general"))), items)
        assertEquals(RedBudget(2050.0, 800.0), moved)
        assertNull(RedBudget(30.0, 70.0).offer(coat))
    }

    @Test fun purchasePreservesDifferentBasesAndRejectsAnUnlistedBase() {
        val blade = CatalogueItem(80, 1, "Меч")
        val bow = CatalogueItem(81, 1, "Лук")
        val magic = CatalogueItem(82, 19, "Оружие", data = WireJson.parseToJsonElement(
            """{"weapon":{"allowed_base_item_ids":[80,81]},"available_in_starting_shop":true,
                "cost":{"suggest_id":3,"value":10}}""").jsonObject)
        val context = start.copy(draft = start.draft.copy(wealth = start.startingFunds()),
            allItems = start.allItems + listOf(blade, bow, magic))
        fun configured(id: Long) = context.purchaseConfiguration(magic, mapOf(MagicEquipmentKind.Weapon to id), emptyMap())
        assertFailsWith<IllegalArgumentException> { configured(candles.id) }
        val one = context.copy(draft = context.addPurchase(magic, configured(blade.id)))
        val two = one.copy(draft = one.addPurchase(magic, configured(bow.id)))
        assertEquals(listOf(80,81), two.shopBalance().lines.map { it.params["weapon_base_item_id"].number() })
        assertEquals(2000L, two.shopBalance().spent)
    }
}
