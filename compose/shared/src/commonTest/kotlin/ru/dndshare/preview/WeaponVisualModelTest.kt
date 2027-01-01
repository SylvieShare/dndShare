package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.characters.weaponDamageColumns
import ru.dndshare.preview.characters.weaponOrderPatch

class WeaponVisualModelTest {
    @Test fun versatileDamageDisplaysSharedDiceAndModifiersOnce() {
        val blade = WeaponDamagePart(1,8,"Рубящий",color="#ffc000")
        val alternate = blade.copy(sides=10)
        val shared = blade.copy(sides=6)
        val fire = WeaponDamagePart(2,6,"Огонь",color="#ff5500")
        val view = WeaponReadout(JsonObject(emptyMap()),CatalogueItem(1,1,"Меч"),1,true,
            attack=5,statModifier=3,damageBonus=3,parts=listOf(blade,shared,fire),twoHanded=listOf(alternate,shared,fire),
            properties=emptyList(),range="",criticalThreshold=20,extraCriticalDice=0,
            basePartCount=2,twoHandedPartCount=2,damageSources=listOf(FormulaSource("Сила","3")))
        val columns=weaponDamageColumns(view)
        assertEquals(listOf("1d8{Рубящий|#ffc000}","1d6{Рубящий|#ffc000}","2d6{Огонь|#ff5500}","3"),
            columns.map { it.expression })
        assertEquals(listOf("1d10{Рубящий|#ffc000}",null,null,null),columns.map { it.alternative })
        assertEquals(listOf("Рубящий","Огонь"),columns.flatMap { it.types }.map { it.label }.distinct())
    }

    @Test fun dragUsesCurrentKeysAndPreservesInstanceState() {
        val raw=Json.parseToJsonElement("""{"values":{"weapon":[{"uid":"a","params":{"count":2}},
            {"uid":"b","params":{"count":5}},{"uid":"new","params":{"count":7}}]}}""").jsonObject
        val rows=raw["values"].objectValue()["weapon"].arrayValue()
        val keys=rows.map { it.objectValue().text("uid") }
        val next=applySheetPatches(raw,listOf(weaponOrderPatch(keys,"b",0)))
        assertEquals(listOf(rows[1],rows[0],rows[2]),next["values"].objectValue()["weapon"].arrayValue())
        val stale=weaponOrderPatch(keys.take(2),"b",0)
        assertFailsWith<IllegalArgumentException> { applySheetPatches(raw,listOf(stale)) }
    }

    @Test fun cataloguePreservesTheSvgAndAnExplicitlyClearedValue() {
        val svg="""<svg viewBox="0 0 24 24"></svg>"""
        val item=CatalogueItem(1,1,"Оружие",svg=svg)
        assertEquals(svg,WireJson.encodeToJsonElement(CatalogueItem.serializer(),item).jsonObject.text("svg"))
        assertEquals(JsonNull,WireJson.encodeToJsonElement(CatalogueItem.serializer(),item.copy(svg=null)).jsonObject["svg"])
    }
}
