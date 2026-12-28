package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class BackgroundGrantsTest {
    private fun json(raw: String) = WireJson.parseToJsonElement(raw).jsonObject
    private val origin = CatalogueItem(1, 11, "Мастер", data = json("""
        {"tool_items":[{"item_id":2}],"tool_prof":[77],
         "equipment_items":[{"item_id":2},{"item_id":2,"count":3,"params":{"quality":1}}],
         "starting_coins":[{"currency_id":2,"amount":3},{"currency_id":2,"amount":4},
            {"currency_id":2,"amount":-2},{"currency_id":9,"amount":25}],
         "item_choices":[{"key":"tool","grants_tool_proficiency":true,"replace_tool_prof_id":77,
            "grants_tool_item":true,"replace_tool_item_id":2,"option_item_ids":[3]},
            {"key":"gear","grants_equipment_item":true,"replace_equipment_item_id":2,"option_item_ids":[4]}]}
    """))
    private val draft = CreationDraft(version = "2024", selected = mapOf("background" to 1L),
        choices = mapOf("background:tool" to listOf("3"), "background:gear" to listOf("4")))
    private val ctx = CreationContext(draft, listOf(origin,
        CatalogueItem(2, 2, "Набор", contentSources = listOf(Book(7,"Книга"))),
        CatalogueItem(3, 2, "Инструмент"), CatalogueItem(4, 2, "Рюкзак")),
        HandbookMetadata(), json("{}"))

    @Test fun toolGrantsNeverDuplicateGearAndOnlyTheFirstMatchingRowIsReplaced() {
        val grants = ctx.backgroundGrants
        assertEquals(3L, grants.tools.single()["item_id"].referenceId())
        assertEquals("Инструмент", grants.proficiencies.single().second)
        assertEquals(listOf(4L,2L), grants.equipment.map { it["item_id"].referenceId() })
        assertEquals(3, grants.equipment.last()["count"].number())
        assertEquals(json("""{"quality":1}"""), grants.equipment.last()["params"])
        assertEquals(mapOf("2" to 7), grants.coins)
    }

    @Test fun missingBookBlocksTheKitButNotGoldOrProficiency() {
        val locked = draft.copy(contentSources = json("""{"mode":"selected","ids":[5]}"""))
        val blocked = ctx.copy(draft = locked)
        assertTrue(creationErrors(blocked,3).any { it.contains("снаряжения") })
        val gold = ctx.copy(draft = locked.copy(choices = draft.choices + ("backgroundGold" to listOf("yes"))))
        assertFalse(gold.backgroundGrants.missingEquipment)
        assertEquals(mapOf("3" to 50),gold.backgroundGrants.coins)
        assertTrue(gold.backgroundGrants.equipment.isEmpty())
        assertEquals("background:tool", gold.backgroundGrants.choices.single().key)
        assertEquals("Инструмент", gold.backgroundGrants.proficiencies.single().second)
    }

    @Test fun purchasesReplacePossessionsOnlyInTheEarlierEdition() {
        val earlier = ctx.copy(draft = draft.copy(version = "2014", buyEquipment = true)).backgroundGrants
        assertTrue(earlier.coins.isEmpty() && earlier.equipment.isEmpty())
        assertEquals(1, earlier.proficiencies.size)
        assertEquals(ctx.backgroundGrants, ctx.copy(draft = draft.copy(buyEquipment = true)).backgroundGrants)
    }

    @Test fun staleSelectionCannotGrantUnlistedItemOrItsProficiency() {
        val invalid = ctx.copy(draft = draft.copy(choices = mapOf(
            "background:tool" to listOf("4"), "background:gear" to listOf("3"))))
        val grants = invalid.backgroundGrants
        assertTrue(grants.tools.isEmpty() && grants.proficiencies.isEmpty())
        assertEquals(2L, grants.equipment.single()["item_id"].referenceId())
        assertTrue(grants.choices.all { it.issue(invalid) != null })
    }
}
