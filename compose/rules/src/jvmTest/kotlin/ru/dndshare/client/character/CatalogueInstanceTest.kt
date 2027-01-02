package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class CatalogueInstanceTest {
    private fun obj(text: String) = WireJson.parseToJsonElement(text).jsonObject
    private val type = WireJson.decodeFromString<ItemType>("""{"id":2,"name":"Вещи","instanceFields":[
        {"key":"length_ft","name":"Длина","type":"int","min":1,"default":50,"unit":"фт.",
         "applies_when":{"item_data_key":"measurement","value":"length"},
         "unit_cost_data_key":"unit_cost_copper","unit_weight_data_key":"unit_weight"},
        {"key":"finish","name":"Отделка","type":"select","options":[{"value":2,"label":"Хром"}]},
        {"key":"marked","name":"Метка","type":"bool","default":false}
    ]}""")
    private val rope = CatalogueItem(42,2,"Верёвка",data=obj("""{"desc":"Описание из справочника","measurement":"length",
        "unit_cost_copper":2,"unit_weight":0.2,"consumable":true}"""))

    private fun sheet(entry: JsonObject):CharacterSheet {
        val section=obj("""{"id":"bag","name":"Сумка","slots":{"rope:one":3}}""")
        val model=buildJsonObject {
            put("equipped",JsonArray(emptyList()))
            put("sections",JsonArray(listOf(JsonObject(section+("items" to JsonArray(listOf(entry)))))))
        }
        return CharacterSheet("DND5",1,buildJsonObject {
            put("values",buildJsonObject { put("items",model) })
        },1)
    }
    private fun CharacterSheet.row() = requireNotNull(inventoryEntry(values["items"].objectValue(),"rope:one"))
    private fun CharacterSheet.edit(item:CatalogueItem,input:CatalogueInstanceInput,fields:Map<String,String>,schema:ItemType? = type) =
        copy(data=applySheetPatches(data,editCatalogueInstance(row(),item,schema,input,fields)))

    @Test fun changingParametersUsesTheirTypesAndLeavesUnrelatedStateAndLocation() {
        val original=obj("""{"uid":"rope:one","item_id":42,"count":3,"params":{"length_ft":50,"magic":{"remaining":1}},
            "override":{"special":"keep"},"legacy":"keep"}""")
        val base=sheet(original)
        val input=rope.instanceInput(original).copy(name="Хромированная верёвка",description="",consumable=false)
        val next=base.edit(rope,input,mapOf("length_ft" to "30","finish" to "2","marked" to "true"))
        val row=next.row()
        assertEquals(obj("""{"length_ft":30,"magic":{"remaining":1},"finish":2,"marked":true}"""),row["params"])
        assertEquals(obj("""{"special":"keep","name":"Хромированная верёвка","desc":"","consumable":false}"""),row["override"])
        assertEquals(original-"params"-"override",row-"params"-"override")
        assertEquals("",inventoryDescription(row,rope))
        assertFalse(rope.inventoryConsumable(row))
        val space=next.values["items"].objectValue()["sections"].arrayValue().single().objectValue()
        assertEquals(JsonPrimitive(3),space["slots"].objectValue()["rope:one"])
        assertEquals("Хромированная верёвка · 30 фт. · Хром · Метка",inventoryDisplayName(row,mapOf(42L to rope),type))
        val totals=inventoryItemEconomy(rope,row,type)
        assertEquals(18.0,totals.weight)
        assertEquals(180,totals.cost.objectValue()["value"].number())
        assertEquals("Верёвка",rope.name)
    }

    @Test fun resettingFieldsUsesCatalogueValuesAndPotionsKeepTypeBasedConsumption() {
        val item=rope.copy(typeId=10)
        val old=obj("""{"uid":"rope:one","item_id":42,"count":2,"params":{"charges":1},
            "override":{"consumable":false,"weight":1.5,"name":"Старое","desc":"Своё","opaque":true}}""")
        val original=sheet(old)
        val next=original.edit(item,item.instanceInput(JsonObject(emptyMap())),emptyMap(),null).row()
        assertTrue(item.inventoryConsumable(old))
        assertTrue(item.inventoryConsumable(next))
        assertEquals(obj("""{"opaque":true}"""),next["override"])
        assertEquals(old["params"],next["params"])
        assertEquals("Описание из справочника",inventoryDescription(next,item))
    }

    @Test fun unavailableConditionalFieldsAndStaleRowsCannotOverwriteData() {
        val old=obj("""{"uid":"rope:one","item_id":42,"count":2,"params":{"length_ft":70,"magic":{"remaining":1}}}""")
        val current=sheet(old)
        val plain=rope.copy(data=obj("{}"))
        val input=plain.instanceInput(old)
        assertFalse(type.inventoryParameters(plain).any { it.key=="length_ft" })
        assertFailsWith<IllegalArgumentException> { current.edit(plain,input,mapOf("length_ft" to "20")) }
        assertFailsWith<IllegalArgumentException> { current.edit(rope,input,mapOf("finish" to "99")) }
        assertFailsWith<IllegalArgumentException> { current.edit(rope,input,mapOf("length_ft" to "0")) }
        assertFailsWith<IllegalArgumentException> { current.edit(rope,input,mapOf("length_ft" to "3"),null) }
        assertFailsWith<IllegalArgumentException> {
            sheet(JsonObject(old+("count" to JsonPrimitive(3)))).editCatalogueInstance(old,rope,type,input,emptyMap())
        }
        val offline=current.edit(plain,input.copy(description="Заметка"),emptyMap(),null)
        assertEquals(old["params"],offline.row()["params"])
    }

    @Test fun equipmentBonusUsesTheEditedInstanceInTheActualArmorCalculation() {
        val armor = CatalogueItem(44,12,"Кольчуга",data=obj("""{"armor":{"ac":13,"use_dex":false}}"""))
        val armorType = WireJson.decodeFromString<ItemType>("""{"id":12,"name":"Доспехи","instanceFields":[
            {"key":"magic_bonus","name":"Магический бонус","type":"int","min":0,"max":3,"default":0,"suffix":"+"}]}""")
        val character = CharacterSheet("DND5",1,obj("""{"values":{"items":{"equipped":[
            {"uid":"mail","item_id":44,"count":1,"params":{"magic_bonus":0,"opaque":true}}],"sections":[]}}}"""),1)
        val entry = inventoryEntry(character.values["items"].objectValue(),"mail")!!
        val patch = character.editCatalogueInstance(entry,armor,armorType,armor.instanceInput(entry),mapOf("magic_bonus" to "2"))
        val next = character.copy(data=applySheetPatches(character.data,patch))
        assertEquals(13,DndDerivedValues(character,mapOf(44L to armor)).tested().armor.total)
        assertEquals(15,DndDerivedValues(next,mapOf(44L to armor)).tested().armor.total)
        assertEquals(obj("""{"magic_bonus":2,"opaque":true}"""),inventoryEntry(next.values["items"].objectValue(),"mail")?.get("params"))
    }

    @Test fun measuredEconomyUsesTheParameterAndUnitKeysFromItsSchema() {
        val schema=WireJson.decodeFromString<ItemType>("""{"id":2,"name":"Вещи","instanceFields":[
            {"key":"capacity","name":"Ёмкость","type":"int","unit":"л.","unit_weight_data_key":"pounds_per_unit",
             "unit_cost_data_key":"copper_per_unit","applies_when":{"item_data_key":"measurement","value":"volume"}}]}""")
        val vessel=CatalogueItem(43,2,"Ёмкость",data=obj("""{"measurement":"volume","pounds_per_unit":0.5,"copper_per_unit":3}"""))
        val entry=obj("""{"uid":"rope:one","item_id":43,"count":2,"params":{"capacity":8}}""")
        val totals=inventoryItemEconomy(vessel,entry,schema)
        assertEquals(8.0,totals.weight)
        assertEquals(48,totals.cost.objectValue()["value"].number())
        assertEquals("Ёмкость · 8 л.",inventoryDisplayName(entry,mapOf(43L to vessel),schema))
    }

    @Test fun newInstancesUseDefaultsFromTheTypeAndOlderCachesKeepStoredLengths() {
        val source=sheet(obj("""{"uid":"rope:one","item_id":42,"count":1,"params":{"length_ft":25}}"""))
        val add=inventoryInsertPatch(source,"bag",7,rope,"",1,type=type)
        val after=source.copy(data=applySheetPatches(source.data,listOf(add)))
        val rows=inventorySpaceEntries(after.values["items"].objectValue(),"bag")
        assertEquals(obj("""{"length_ft":50,"marked":false}"""),rows.last()["params"])
        assertEquals(5.0,inventoryItemEconomy(rope,rows.first()).weight)
        assertEquals(10.0,inventoryItemEconomy(rope,rows.last(),type).weight)
    }
}
