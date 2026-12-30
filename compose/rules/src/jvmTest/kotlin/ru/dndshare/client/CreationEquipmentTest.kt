package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class CreationEquipmentTest {
    private fun json(raw: String) = WireJson.parseToJsonElement(raw).jsonObject
    private fun kit(raw: String, vararg rows: CatalogueItem): CreationContext {
        val hero = CatalogueItem(99, 9, "Воин", data = buildJsonObject { put("starting_kit", json(raw)) })
        return CreationContext(CreationDraft(version = "2024", selected = mapOf("charClass" to hero.id)),
            rows.toList() + hero, HandbookMetadata(), json("{}"))
    }

    @Test fun alternativePickActivatesOnlyItsBranchAndKeepsIndependentSlots() {
        val ctx=kit("""{"groups":[{"id":"gear","options":[{"id":"money","gold":30},
            {"id":"pair","picks":[{"id":"blade","count":2,"options":["Меч","Кинжал"]}]}]},
            {"id":"other","options":[{"id":"only","picks":[{"id":"knife","options":["Кинжал"]}]}]}]}""",
            CatalogueItem(1,1,"Меч"), CatalogueItem(2,1,"Кинжал"))
        val (group,other)=assertNotNull(equipmentPlan(ctx)).groups
        val (money,pair)=group.branches
        val only=other.branches.single()
        val initial=ctx.draft.pickEquipment(other.id,only.picks.single(),0,2).selectEquipment(group,money)
        assertSame(initial,initial.selectEquipment(other,only))
        val candidate=initial.selectEquipment(group,pair)
        assertEquals(30,selectedEquipment(ctx.copy(draft=initial)).second)
        val last=candidate.pickEquipment(group.id,pair.picks.single(),1,2)
        assertTrue(equipmentErrors(ctx.copy(draft=last)).isNotEmpty())
        val both=last.selectEquipment(group,pair).pickEquipment(group.id,pair.picks.single(),0,1)
        assertTrue(equipmentErrors(ctx.copy(draft=both)).isEmpty())
        val (items,gold)=selectedEquipment(ctx.copy(draft=both))
        assertEquals(0,gold)
        assertEquals(listOf(1L,2L,2L),items.map { it["item_id"].referenceId() })
        assertEquals(initial,both.selectEquipment(group,money))
    }

    @Test fun publicPoolResolvesBothFixedItemsAndPicksWithSameStablePriority() {
        val shield = CatalogueItem(8, 12, "Щит", svg = "<svg/>")
        val ctx = kit("""{"fixed":[{"name":"Деревянный щит"}],
            "fixedPicks":[{"id":"a","options":["Щит","Деревянный щит"]}]}""",
            shield.copy(id = 1, hidden = true), shield.copy(id = 2, userId = 50),
            shield.copy(id = 3, typeId = 9), shield.copy(id = 4, svg = null),
            shield.copy(id = 12), shield)
        val plan = assertNotNull(equipmentPlan(ctx))
        assertEquals(8L, plan.fixed.single()["item_id"].referenceId())
        assertEquals(listOf(shield), plan.fixedPicks.single().options)
        val shop = shield.copy(id = 20, typeId = 2, data = json("""{"available_in_starting_shop":true}"""))
        assertEquals(20L, selectedEquipment(ctx.copy(allItems = ctx.allItems + shop)).first.single()["item_id"].referenceId())
    }

    @Test fun unavailableItemsBlockOnlyChosenBranchAndRecheckOnBookChange() {
        val item = CatalogueItem(1, 1, "Лук", contentSources = listOf(Book(5,"Книга")))
        val ctx = kit("""{"groups":[{"id":"g","options":[{"id":"items","items":[{"item_id":1}]},
            {"id":"coins","gold":100}]}]}""", item)
        fun select(id: String) = ctx.copy(draft = ctx.draft.copy(
            equipmentChoices = json("""{"g":{"optionId":"$id"}}"""),
            contentSources = json("""{"mode":"selected","ids":[3]}""")))
        val blocked = select("items")
        assertTrue(equipmentErrors(blocked).isNotEmpty())
        assertTrue(selectedEquipment(blocked).first.isEmpty())
        assertTrue(equipmentErrors(blocked.copy(draft = blocked.draft.copy(contentSources = json("{}")))).isEmpty())
        assertTrue(equipmentErrors(select("coins")).isEmpty())
        assertEquals(100, selectedEquipment(select("coins")).second)
        assertTrue(equipmentErrors(kit("""{"fixed":[{"item_id":1,"name":"Лук"}]}""",item.copy(userId=7))).isNotEmpty())
    }

    @Test fun invalidSavedBranchAndUnlistedPickCannotGrantItemsOrGold() {
        val ctx = kit("""{"groups":[{"id":"g","options":[{"id":"kit","gold":5,
            "picks":[{"id":"a","count":1,"options":["Лук"]}]}]}]}""", CatalogueItem(1,1,"Лук"), CatalogueItem(2,1,"Меч"))
        fun restored(raw: String) = ctx.copy(draft = ctx.draft.copy(equipmentChoices = json(raw)))
        val stale = restored("""{"g":{"optionId":"old"}}""")
        assertTrue(equipmentErrors(stale).isNotEmpty())
        assertEquals(0, selectedEquipment(stale).second)
        val forged = restored("""{"g":{"picks":{"a":[2]}}}""")
        assertTrue(equipmentErrors(forged).isNotEmpty())
        assertTrue(selectedEquipment(forged).first.isEmpty())
        for (saved in listOf("1", "\"Лук\"")) {
            val valid = restored("""{"g":{"picks":{"a":[$saved]}}}""")
            assertTrue(equipmentErrors(valid).isEmpty())
            assertEquals(1L, selectedEquipment(valid).first.single()["item_id"].referenceId())
        }
    }

    @Test fun priorNamedChoiceSurvivesTransferAndRespectsTheActiveList() {
        val ctx = kit("""{"fixedPicks":[{"id":"a","options":["Лук"]}]}""", CatalogueItem(1,1,"Лук"))
        val raw = """{"version":"2024","charClass":{"id":99},"classEquipmentChoices":{"__fixed":{"picks":{"a":["Лук"]}}}}"""
        val restored = ctx.copy(draft = assertNotNull(ctx.priorDndDraft(raw, false)))
        assertTrue(equipmentErrors(restored).isEmpty())
        assertEquals(1L, selectedEquipment(restored).first.single()["item_id"].referenceId())
        assertFails { ctx.priorDndDraft(raw.replace("Лук","Меч"), false) }
    }

    @Test fun preserveCustomEntriesAndExplicitWeaponBonusInDocument() {
        val ctx = kit("""{"fixed":[{"item_id":1,"params":{"magic_bonus":2}}]}""", CatalogueItem(1,1,"Лук"))
        val extra = listOf("Перо","Бумага","Перо").map { json("""{"name":"$it","count":1}""") }
        val values = mutableMapOf<String, JsonElement>()
        applyStartingPossessions(ctx.copy(draft = ctx.draft.copy(additionalEquipment = extra)),values)
        val bag = values.getValue("items").jsonObject.getValue("sections").jsonArray.single().jsonObject.getValue("items").jsonArray
        assertEquals(mapOf("Перо" to 2, "Бумага" to 1), bag.associate {
            it.jsonObject["override"].objectValue().text("name") to it.jsonObject["count"].number()
        })
        assertEquals(2, values.getValue("weapon").jsonArray.single().jsonObject["params"].objectValue()["magic_bonus"].number())
    }
}
