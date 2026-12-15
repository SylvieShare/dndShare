package ru.dndshare.preview

import androidx.compose.ui.unit.*
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.*
import ru.dndshare.client.model.*

class CardPresentationTest {
    private fun card(type:Long,json:String)=CardData(
        CatalogueItem(11,type,"Название",data=Json.parseToJsonElement(json).jsonObject),ItemType(type,"Раздел"))

    @Test fun creatureUsesAbilityOrderAndKeepsZeroAndFractions() {
        val summary=card(6,"""{
          "stats":{"con":16,"str":10,"cha":8,"wis":11,"int":9,"dex":12},
          "combat":{"ac":15,"cr":"1/8","hp":5,"xp":0,"hp_formula":"1d8 + 1"},
          "identity":{"is_legendary":false,"named_npc":true}
        }""").summary()
        assertEquals(listOf(10,12,16,9,11,8),summary.attributes.map { it.second })
        assertEquals("1/8",summary.left.first().value)
        assertEquals("0 опыта",summary.left.first().note)
        assertEquals("1к8 + 1",summary.right.first().note)
        assertEquals(listOf("Именной"),summary.tags)
    }

    @Test fun talentPresentsTheOptionLabelBeforeItsValue() {
        assertEquals("Кислота",choiceCaption(Json.parseToJsonElement("""{"label":"Кислота","value":8}""")))
        assertEquals("Гром",choiceCaption(JsonPrimitive("Гром")))
    }

    @Test fun fixedAndRangedPricesAndEmptyGroups() {
        assertEquals("0 зм",card(12,"""{"cost":{"value":0,"suggest_id":3}}""").price())
        assertEquals("1–3 см",card(1,"""{"cost":{"min":1,"max":3,"suggest_id":2}}""").price())
        val schema=Json.parseToJsonElement("""[{"key":"list","type":"object_array","fields":[
          {"key":"flag","type":"boolean"},{"key":"cost","type":"number"}]}]""")
        val item=Json.parseToJsonElement("""{"list":[{"cost":null},{},{"flag":false,"cost":0}]}""").jsonObject
        val rows=describeEntry(schema,item)
        assertEquals(1,rows.count { it.section })
        assertEquals(listOf("Нет","0"),rows.filterNot { it.section }.map { it.text })
        assertEquals("list.cost",rows.last().path)
    }

    @Test fun selectionKeepsEditionAndQueryAcrossListAndStandaloneViews() {
        val url="/handbook/objects?type=6&item=12&sourceVersionId=1799&q=A%26B"
        val path=assertNotNull(appPath(url))
        assertEquals("A&B",linkArgument(path,"q"))
        assertEquals("12",linkArgument(path,"item"))
        assertEquals(path,appPath(path))
        assertEquals("/handbook/objects/6?q=A%26B&sourceVersionId=1799",path.pageKey)
        assertEquals(path.pageKey,appPath(path.withoutSelection()))
        assertEquals("/handbook/item/12?sourceVersionId=1799",appPath(itemAddress(12,1799)))
    }

    @Test fun menuStaysWithinScreenAndFlipsAboveLowerButtons() {
        val bounds=IntRect(40,700,400,760)
        fun position(point:IntOffset?)=ActionPosition(point,8).calculatePosition(
            bounds,IntSize(390,800),LayoutDirection.Ltr,IntSize(320,400))
        assertEquals(IntOffset(40,292),position(null))
        assertEquals(IntOffset(8,38),position(IntOffset(0,30)))
        assertEquals(IntOffset(62,381),position(IntOffset(388,789)))
    }
}
