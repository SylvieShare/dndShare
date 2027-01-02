package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class WeaponInventoryTest {
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
    private val blade = CatalogueItem(1,1,"Меч")
    private val magic = CatalogueItem(19,19,"Знак клинка",
        data=obj("""{"weapon":{"allowed_base_item_ids":[1]}}"""))
    private val records = listOf(blade,magic).associateBy(CatalogueItem::id)
    private fun stocked(entry: JsonObject): CharacterSheet {
        val bag = obj("""{"id":"bag","name":"Сумка","slots":{"blade:one":3}}""")
        val data = buildJsonObject {
            putJsonObject("values") {
                put("weapon",JsonArray(listOf(obj("""{"uid":"other","item_id":1,"params":{"custom":8}}"""))))
                putJsonObject("items") {
                    put("equipped",JsonArray(emptyList()))
                    put("sections",JsonArray(listOf(JsonObject(bag+("items" to JsonArray(listOf(entry)))))))
                }
            }
        }
        return CharacterSheet("DND5",1,data,7)
    }
    private fun CharacterSheet.apply(patches:List<SheetPatch>)=copy(data=applySheetPatches(data,patches))
    private fun CharacterSheet.items()=values["items"].objectValue()
    private fun CharacterSheet.stack()=inventoryEntry(items(),"blade:one")
    private fun CharacterSheet.weapons()=values["weapon"].arrayValue().map { it.jsonObject }

    @Test fun selectedCopiesRetainTheirFieldsAndTheRemainderKeepsTheOriginalCell() {
        val row=obj("""{"uid":"blade:one","item_id":1,"count":5,"params":{"magic_bonus":2},
            "override":{"name":"Клинок"},"unknown":"keep"}""")
        val hero=stocked(row)
        val moved=hero.apply(hero.equipAttack("blade:one",records,2,expected=row))
        assertEquals(JsonObject(row+("count" to JsonPrimitive(3))),moved.stack())
        assertEquals(hero.items()["sections"].arrayValue().single().objectValue()["slots"],
            moved.items()["sections"].arrayValue().single().objectValue()["slots"])
        assertEquals(hero.weapons().first(),moved.weapons().first())
        val split=moved.weapons().drop(1)
        assertEquals(2,split.size)
        assertEquals(2,split.distinctBy { it.text("uid") }.size)
        assertTrue(split.none { it.text("uid")=="blade:one" })
        assertTrue(split.all { it-"uid" == row-"uid"-"count" })

        val full=moved.apply(moved.equipAttack("blade:one",records,3))
        assertNull(full.stack())
        assertEquals("blade:one",full.weapons()[3].text("uid"))
        assertEquals(6,full.weapons().distinctBy { it.text("uid") }.size)
        assertTrue(full.items()["sections"].arrayValue().single().objectValue()["slots"].objectValue().isEmpty())
    }

    @Test fun selectingABaseChangesOnlyTheCopiesThatMove() {
        val row=obj("""{"uid":"blade:one","item_id":19,"count":2,"params":{"magic":{"attuned":true,
            "remaining":1,"resource_counts":{"spark":2}},"armor_base_item_id":90,"opaque":true},
            "override":{"name":"Вещь"}}""")
        val hero=stocked(row)
        assertFails { hero.equipAttack("blade:one",records) }
        assertFailsWith<IllegalArgumentException> { hero.equipAttack("blade:one",records,baseId=19) }
        val next=hero.apply(hero.equipAttack("blade:one",records,baseId=1,expected=row))
        assertEquals(JsonObject(row+("count" to JsonPrimitive(1))),next.stack())
        val weapon=next.weapons().last()
        assertEquals(1L,weapon["item_id"].referenceId())
        assertEquals(19L,weapon["magic_item_id"].referenceId())
        assertEquals(row["params"],weapon["params"])
        assertEquals(row["override"],weapon["override"])
        val final=next.apply(next.equipAttack("blade:one",records,baseId=1))
        assertNull(final.stack())
        assertEquals("blade:one",final.weapons().last().text("uid"))
    }

    @Test fun missingPhysicalLinkCanUseTheAlreadyDeclaredBase() {
        val source=magic.copy(data=obj("""{"weapon":{"base_item_id":1}}"""))
        val row=obj("""{"uid":"blade:one","item_id":null,"magic_item_id":19,"count":1,"params":{"custom":2}}""")
        val hero=stocked(row)
        val moved=hero.apply(hero.equipAttack("blade:one",records+(19L to source)))
        val equipped=moved.weapons().last()
        assertEquals("blade:one",equipped.text("uid"))
        assertEquals(1L,equipped["item_id"].referenceId())
        assertEquals(19L,equipped["magic_item_id"].referenceId())
        assertEquals(row["params"],equipped["params"])
        assertNull(moved.stack())
    }

    @Test fun staleSelectionAndOversizedTransferDoNotChangeTheDocument() {
        val row=obj("""{"uid":"blade:one","item_id":1,"count":1000000,"params":{"long_value":"${"x".repeat(80)}"}}""")
        val hero=stocked(row)
        assertFailsWith<IllegalArgumentException> { hero.equipAttack("blade:one",records,0) }
        assertFailsWith<IllegalArgumentException> { hero.equipAttack("blade:one",records,1000000) }
        val stale=JsonObject(row+("count" to JsonPrimitive(3)))
        assertFailsWith<IllegalArgumentException> { hero.equipAttack("blade:one",records,2,expected=stale) }
        assertEquals(row,hero.stack())
        assertEquals(listOf("other"),hero.weapons().map { it.text("uid") })
    }
}
