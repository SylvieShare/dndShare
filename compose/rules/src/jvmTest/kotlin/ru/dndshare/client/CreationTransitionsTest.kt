package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import org.junit.Test
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

class CreationTransitionsTest {
    private fun obj(text: String) = WireJson.parseToJsonElement(text).jsonObject

    private val items =
        listOf(
            CatalogueItem(1, 8, "Раса"),
            CatalogueItem(2, 9, "Класс"),
            CatalogueItem(3, 9, "Другой класс"),
            CatalogueItem(10, 3, "Расовая способность", data = obj("""{"race_ids":[1]}""")),
            CatalogueItem(20, 4, "Классовая способность", data = obj("""{"class_ids":[2]}""")),
            CatalogueItem(30, 4, "Новая способность", data = obj("""{"class_ids":[3]}""")),
            CatalogueItem(7, 7, "Черта"),
        )
    private val draft =
        CreationDraft(
            selected = mapOf("race" to 1, "charClass" to 2),
            name = "Имя",
            media = mapOf("path" to "/image.png"),
            choices =
                mapOf(
                    "feats" to listOf("7"),
                    "7|focus" to listOf("1"),
                    "origin:7|focus" to listOf("2"),
                    "10|language" to listOf("6"),
                    "20|style" to listOf("defense"),
                    "classSkills" to listOf("1"),
                ),
        )

    private fun context(d: CreationDraft = draft) =
        CreationContext(d, items, HandbookMetadata(), JsonObject(emptyMap()))

    @Test
    fun selectingTheClassAfterRaceKeepsRaceAndOriginFeatChoices() {
        val first = draft.copy(selected = mapOf("race" to 1))
        val chosen = chooseCreationItem(context(first), "charClass", 2)
        assertEquals(listOf("1"), chosen.choices["7|focus"])
        assertEquals(listOf("2"), chosen.choices["origin:7|focus"])
        assertEquals(listOf("6"), chosen.choices["10|language"])
        assertNull(chosen.choices["20|style"])
        assertEquals(first.name, chosen.name)
        assertEquals(first.media, chosen.media)
    }

    @Test
    fun sourceReplacementInvalidatesItsOwnSelectionsAndPreservesOtherSteps() {
        val next = chooseCreationItem(context(), "charClass", 3)
        assertNull(next.choices["20|style"])
        assertNull(next.choices["classSkills"])
        assertEquals(draft.choices["7|focus"], next.choices["7|focus"])
        val race = chooseCreationVariant(context(), "other")
        assertNull(race.choices["7|focus"])
        assertNull(race.choices["10|language"])
        assertEquals(draft.choices["20|style"], race.choices["20|style"])
        assertEquals(draft.choices["origin:7|focus"], race.choices["origin:7|focus"])
        assertEquals(draft, chooseCreationItem(context(), "charClass", 2))
    }

    @Test fun onlyChangingBaseClassResetsGearAndRepricesTheShop() {
        val kit = obj("""{"weapons":{"optionId":"pair","picks":{"blade":[61,62]}}}""")
        val purchases = listOf(obj("""{"item_id":61,"count":1}"""))
        val active = draft.copy(selected=draft.selected+("subclass" to 88L),
            equipmentChoices=kit, buyEquipment=true, cart=purchases,
            additionalEquipment=listOf(obj("""{"name":"Набор"}""")),
            wealth=obj("""{"classKey":"bard","gold":100,"rolls":[2,2,2,2,2]}"""))
        val ctx=context(active).copy(allItems=items.map {
            if(it.id==3L) it.copy(nameEn="Wizard",data=obj("""{"starting_gold":73}""")) else it
        },rules=obj("""{"wealth":{"wizard":{"dice":4,"multiplier":10}}}"""))
        val child=chooseCreationItem(ctx,"subclass",89)
        assertEquals(89L,child.selected["subclass"])
        assertEquals(active.equipmentChoices,child.equipmentChoices)
        assertEquals(active.additionalEquipment,child.additionalEquipment)
        assertEquals(active.cart,child.cart)
        assertEquals(active.wealth,child.wealth)
        assertTrue(child.buyEquipment)
        val changed=chooseCreationItem(ctx,"charClass",3)
        assertNull(changed.selected["subclass"])
        assertTrue(changed.equipmentChoices.isEmpty() && changed.additionalEquipment.isEmpty())
        assertTrue(changed.cart.isEmpty() && changed.buyEquipment)
        assertEquals(obj("""{"classKey":"wizard","gold":73,"rolls":[],"multiplier":10}"""),changed.wealth)
        val missing=ctx.copy(allItems=items.filterNot { it.id==2L }).refreshSelections().draft
        assertFalse(missing.buyEquipment)
        assertNull(missing.wealth)
    }

    @Test fun changingBooksOnlyInvalidatesMissingBranches() {
        val book = Book(19, "Источник")
        val restricted = draft.copy(contentSources = obj("""{"mode":"selected","ids":[18]}"""),
            raceVariant = "missing", selected = draft.selected + ("subclass" to 99L))
        val catalog = items.map { if (it.id == 1L) it.copy(contentSources = listOf(book)) else it }
        val ctx = context(restricted).copy(allItems = catalog)
        val refreshed = ctx.refreshSelections()
        assertEquals(mapOf("charClass" to 2L), refreshed.draft.selected)
        assertEquals("", refreshed.draft.raceVariant)
        assertNull(refreshed.draft.choices["10|language"])
        assertEquals(draft.name, refreshed.draft.name)
        assertEquals(draft.media, refreshed.draft.media)
        assertTrue(ctx.copy(draft = refreshed.draft).refreshSelections().removed.isEmpty())
        assertEquals(restricted, ctx.copy(allItems = emptyList()).refreshSelections().draft)
        val raceOnly = ctx.copy(draft = restricted.copy(selected = draft.selected)).refreshSelections()
        assertEquals(draft.choices["classSkills"], raceOnly.draft.choices["classSkills"])
    }

    private val limited = obj("""{"mode":"selected","ids":[18]}""")
    private val restricted = listOf(Book(19,"Другая книга"))

    @Test fun changingBooksFreesOnlyUnavailableSpellSlotsAndKeepsPersonalMaterials() {
        val bard = CatalogueItem(2,9,"Бард",data=obj("""{"spellcasting":{"spells_known":3,"ability":6}}"""))
        fun spell(id:Long) = CatalogueItem(id,5,"Магия $id",data=obj("""{"lvl":1,"classes":[2]}"""))
        val selected = draft.copy(contentSources=limited, choices=mapOf(
            "spells1" to listOf("51","52","53","54"), "classSkills" to listOf("52")))
        val ctx=context(selected).copy(allItems=items.filterNot { it.id==2L }+listOf(bard,spell(51),
            spell(52).copy(contentSources=restricted),spell(53).copy(contentSources=restricted,userId=7L),
            spell(54).copy(hidden=true)))
        val result=ctx.refreshSelections()
        assertEquals(listOf("51","53"),result.draft.choices["spells1"])
        assertEquals(listOf("52"),result.draft.choices["classSkills"])
        assertTrue(result.removed.any { "Магия 52" in it })
        val next=ctx.copy(draft=result.draft)
        assertTrue(next.refreshSelections().removed.isEmpty())
        assertEquals(listOf("51","53","55"),pickCreationChoice(next,"spells1","55",3).choices["spells1"])
    }

    @Test fun replacingSubclassOnlyRetiresChoicesNoLongerOffered() {
        val base=CatalogueItem(2,9,"Класс",data=obj("""{"subclass_level":1,"skill_choice":{"count":1},"subclasses":[8,9]}"""))
        val first=CatalogueItem(8,17,"Школа")
        val second=CatalogueItem(9,17,"Другая школа")
        val feature=CatalogueItem(88,4,"Тайная магия",data=obj("""{"class_ids":[2],"subclass_ids":[8]}"""))
        val selected=draft.copy(selected=draft.selected+("subclass" to 8L),choices=draft.choices+("88|school" to listOf("x")))
        val ctx=context(selected).copy(allItems=items.filterNot { it.id==2L }+listOf(base,first,second,feature))
        val next=chooseCreationItem(ctx,"subclass",9)
        assertNull(next.choices["88|school"])
        assertEquals(selected.choices["classSkills"],next.choices["classSkills"])
        assertEquals(selected.choices["20|style"],next.choices["20|style"])
    }

    @Test fun lostSubclassKeepsClassSkillsMoneyAndEquipment() {
        val base = CatalogueItem(2,9,"Класс",data=obj("""{"subclass_level":1,"skill_choice":{"count":1},"subclasses":[8]}"""))
        val sub = CatalogueItem(8,17,"Школа",contentSources=restricted)
        val feature = CatalogueItem(88,4,"Тайная магия",data=obj("""{"class_ids":[2],"subclass_ids":[8]}"""))
        val pack=obj("""{"item_id":21,"count":3}""")
        val selected=draft.copy(selected=draft.selected+("subclass" to 8L),contentSources=limited,
            choices=draft.choices+("88|school" to listOf("x")),buyEquipment=true,
            equipmentChoices=obj("""{"kit":{"optionId":"A"}}"""),wealth=obj("""{"gold":72}"""),
            cart=listOf(pack))
        val next=context(selected).copy(allItems=items.filterNot { it.id==2L }+listOf(base,sub,feature,CatalogueItem(21,2,"Набор")))
            .refreshSelections().draft
        assertNull(next.selected["subclass"])
        assertNull(next.choices["88|school"])
        assertEquals(selected.choices["classSkills"],next.choices["classSkills"])
        assertEquals(selected.choices["20|style"],next.choices["20|style"])
        assertEquals(selected.wealth,next.wealth)
        assertTrue(next.buyEquipment)
        assertEquals(selected.equipmentChoices,next.equipmentChoices)
        assertEquals(selected.cart,next.cart)
    }

    @Test fun removingAnItemOptionClearsItsDependenciesButKeepsInlineValues() {
        val power=CatalogueItem(20,4,"Дар",data=obj("""{"class_ids":[2],"choices":[
            {"key":"parent","source":"item","from_item_type_id":41},
            {"key":"child","source":"inline","depends_on_choice":"parent"},
            {"key":"keep","source":"inline","options":[{"value":"61","label":"Свой"}]}]}"""))
        val selected=draft.copy(contentSources=limited,choices=mapOf(
            "20|parent" to listOf("61"), "20|child" to listOf("x"), "20|keep" to listOf("61")))
        val ctx=context(selected).copy(allItems=items.filterNot { it.id==20L }+listOf(power,CatalogueItem(61,41,"Исток",contentSources=restricted)))
        val result=ctx.refreshSelections()
        assertTrue(result.draft.choices["20|parent"].isNullOrEmpty())
        assertTrue(result.draft.choices["20|child"].isNullOrEmpty())
        assertEquals(listOf("61"),result.draft.choices["20|keep"])
        assertTrue(ctx.copy(draft=result.draft).refreshSelections().removed.isEmpty())
    }

    @Test fun missingKitEntryLeavesAnEmptySlotAndKeepsUnrelatedPurchases() {
        val kit = CatalogueItem(2,9,"Воин",data=obj("""{"starting_kit":{"fixedPicks":[
            {"id":"weapon","label":"Оружие","count":2,"options":[61,62]}]}}"""))
        val rows=listOf(obj("""{"item_id":61,"count":1}"""),obj("""{"item_id":62,"count":2}"""))
        val free=obj("""{"name":"Записка","count":1}""")
        val selected=draft.copy(version="2024",contentSources=limited,cart=rows,additionalEquipment=rows+free,
            equipmentChoices=obj("""{"__fixed":{"picks":{"weapon":[61,62]},"extra":42}}"""))
        val ctx=context(selected).copy(allItems=items.filterNot { it.id==2L }+listOf(kit,CatalogueItem(61,1,"Меч",contentSources=restricted),
            CatalogueItem(62,1,"Лук")))
        val result=ctx.refreshSelections()
        assertEquals(obj("""{"__fixed":{"picks":{"weapon":[null,62]},"extra":42}}"""),result.draft.equipmentChoices)
        assertEquals(rows.drop(1),result.draft.cart)
        assertEquals(rows.drop(1)+free,result.draft.additionalEquipment)
        assertTrue(ctx.copy(draft=result.draft).refreshSelections().removed.isEmpty())
        assertEquals(selected,ctx.copy(allItems=emptyList()).refreshSelections().draft)
    }
}
