package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class CompletionTest {
    private fun entry(id: Long,data: String) = CatalogueItem(id,4,"Вариант $id",data=Json.parseToJsonElement(data).jsonObject)
    private val parent = entry(5,"""{"ability_selection":{"counts":[{"level":1,"count":2}],"replace_count":1}}""")
    private val sheet = CharacterSheet("DND5",1,Json.parseToJsonElement("""{"values":{
        "lvl":{"level":3},"states":[{"uid":"status","effect_id":8}],
        "abilities_class":[{"id":5,"uid":"set"},{"id":6,"selection_source":5,"uid":"existing","used":2}],
        "spells":{"grants":[{"id":401,"key":"manual","source":{"kind":"manual"}}]}
    }}""").jsonObject,1)
    private val library = listOf(parent,entry(6,"""{"selection_parent_id":5}"""),
        entry(7,"""{"selection_parent_id":5,"granted_spells":[{"spell":402,"ability":6}]}"""),
        entry(8,"""{"selection_parent_id":5,"level":7}"""),entry(9,"""{"selection_parent_id":11}"""))
        .associateBy { it.id }

    private fun complete(id: Long, items: Map<Long,CatalogueItem> = library) =
        completeAbilitySet(sheet,parent,mapOf(id to JsonObject(emptyMap())),items,HandbookMetadata())

    @Test fun addsMissingAbilityAndGrantedSpellWithoutChangingOtherValues() {
        val changes = complete(7)
        assertEquals(2,changes.size)
        val next = sheet.copy(data=applySheetPatches(sheet.data,changes))
        val entries = next.values["abilities_class"].arrayValue()
        assertEquals(3,entries.size)
        assertEquals("existing",entries[1].objectValue().text("uid"))
        assertEquals(2,entries[1].objectValue()["used"].number())
        assertTrue(entries.last().objectValue().text("uid").isNotBlank())
        assertEquals(sheet.values["states"],next.values["states"])
        val grants = next.values["spells"].objectValue()["grants"].arrayValue()
        assertEquals(listOf(401L,402L),grants.map { it.referenceId() })
        assertEquals(6,grants.last().objectValue()["casting_ability"].number())
    }

    @Test fun blocksRepeatedMissingForeignAndIneligibleEntries() {
        for (id in listOf(6L,8L,9L,109L)) assertFailsWith<IllegalArgumentException> { complete(id) }
        assertFailsWith<IllegalArgumentException> { complete(7,library-6L) }
        assertFailsWith<IllegalArgumentException> { complete(7,library + (7L to library.getValue(7L).copy(hidden=true))) }
    }

    @Test fun completionIndexesChoicesAndValidatesDependencyAgainstTheProjectedBook() {
        val spell = CatalogueItem(402,5,"Заговор")
        val provider = entry(7,"""{"selection_parent_id":5,"max_use":3,
            "choices":[{"key":"gift","source":"item","from_item_type_id":5,"grant_spells":true}]}""")
        val dependent = entry(6,"""{"selection_parent_id":5,"selection_requirements":{"spells":[402]}}""")
        val items = library + mapOf(6L to dependent,7L to provider,402L to spell)
        val answers = mapOf(7L to Json.parseToJsonElement("""{"gift":[402]}""").jsonObject)
        val changes = completeAbilitySet(sheet,parent,answers,items,HandbookMetadata())
        val result = applySheetPatches(sheet.data,changes)["values"].objectValue()
        assertEquals(JsonArray(listOf(JsonPrimitive(402))),result["feature_choices"].objectValue()["7"])
        assertEquals(3,result["abilities_class"].arrayValue().last().jsonObject["count"].number())
        assertEquals(sheet.values["states"],result["states"])
        val limited = sheet.copy(data = JsonObject(sheet.data + ("settings" to
            Json.parseToJsonElement("""{"contentSources":{"mode":"selected","ids":[3]}}"""))))
        for (blocked in listOf(spell,provider)) {
            val catalog = items + (blocked.id to blocked.copy(contentSources=listOf(Book(7,"Вторая книга"))))
            assertFailsWith<IllegalArgumentException> { completeAbilitySet(limited,parent,answers,catalog,HandbookMetadata()) }
        }
    }

    @Test fun expiryTimeUsesGameUnits() {
        val labels = mapOf(1 to "1 раунд",12 to "12 раундов",22 to "22 раунда",101 to "101 раунд")
        for ((n,label) in labels) assertEquals(label,statusDurationLabel(buildJsonObject {
            put("kind","rounds");put("value",n)
        }))
    }
}
