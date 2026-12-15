package ru.dndshare.client

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class InventoryAndInitiativeTest {
    private val first = CharacterSheet("DND5", 7,
        Json.parseToJsonElement("""{"values":{"DEX":{"value":{"base":16,"bonuses":[]}}}}""").jsonObject, 1)
    private fun CharacterSheet.apply(patch: SheetPatch) = copy(data = applySheetPatches(data, listOf(patch)))

    @Test fun initiativeMatchesVueWhenOldSheetsOmitDexOptIn() {
        assertEquals(0, DndDerivedValues(first, emptyMap()).tested().initiativeScore())
        val setting = sheetPath("values", "initiative")
        val enabled = first.apply(SheetPatch(path = setting, value = buildJsonObject { put("base", 2); put("use_dex", true) }))
        assertEquals(5, DndDerivedValues(enabled, emptyMap()).tested().initiativeScore())
        val old = first.apply(SheetPatch(path = setting, value = JsonPrimitive(-1)))
        assertEquals(-1, DndDerivedValues(old, emptyMap()).tested().initiativeScore())
    }

    @Test fun addMoveAcrossContainersAndPreserveQuantity() {
        val hero = first.apply(inventoryShelfPatch(first, null, "Груз"))
        val section = hero.values["items"].objectValue()["sections"].arrayValue().last().objectValue().text("id")
        val packed = hero.apply(inventoryInsertPatch(hero, "default", 1, null, "Факел", 3))
        val data = packed.values["items"].objectValue()
        val entry = inventorySpaceEntries(data, "default").single()
        val uid = entry.text("uid")
        assertFailsWith<IllegalArgumentException> { inventoryInsertPatch(packed, "default", 1, null, "Мел", 1) }
        val destination = moveInventoryCell(data, uid, "default", section, 2)
        assertTrue(inventorySpaceEntries(destination, "default").isEmpty())
        assertEquals(3, inventorySpaceEntries(destination, section).single()["count"].number())
        assertEquals(2, destination["sections"].arrayValue().last().objectValue()["slots"].objectValue()[uid].number())
        val sparse = inventoryCells(listOf(entry), buildJsonObject { put(uid, Int.MAX_VALUE) }, 4)
        assertEquals(uid, sparse.first()!!.text("uid"))
        assertTrue(sparse.size <= 8)
    }
}
