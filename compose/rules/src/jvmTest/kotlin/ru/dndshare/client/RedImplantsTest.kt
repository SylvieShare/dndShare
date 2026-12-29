package ru.dndshare.client

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class RedImplantsTest {
    private val source=Json.parseToJsonElement("""{"values":{
        "stats":{"EMP":6,"BODY":6},"humanity":{"current":39,"extra":42},"economy":{"cashEb":700},
        "cyberware":{"installations":[{"uid":"base","key":"cyberware-cyberarm","disabled":true},
            {"uid":"borg","key":"borg"},{"uid":"free","key":"tattoo"}]},
        "inventory":{"entries":[{"uid":"ammo","key":"pack","count":8,"note":"остаток"}]}
    }}""").jsonObject
    private fun item(id:Long,key:String,facts:String,kind:String="cyberware")=CatalogueItem(id,1,key,
        data=buildJsonObject {put("red_key",key);put("red_kind",kind);put("facts",Json.parseToJsonElement(facts))})
    private val records=listOf(
        item(1,"cyberware-cyberarm","""{"cyberCategory":"cyberArm","foundation":true,"slots":4,"humanity":7}"""),
        item(2,"borg","""{"cyberCategory":"borgware","humanity":14}"""),
        item(3,"tattoo","""{"cyberCategory":"fashionware","humanity":0}"""),
        item(4,"gun","""{"cyberCategory":"cyberArm","weapon":true,"size":2,"price":500,"humanity":7,"humanityRoll":"2d6","magazine":12,"ammo":["pistol"]}"""),
        item(5,"pack","""{"ammoVariety":"pistol"}""","ammo"),
    ).associateBy { it.redKey }

    private fun play(doc:JsonObject=source,missing:Boolean=false)=RedPlay(doc["values"].objectValue(),
        RedCore(buildJsonObject {}),if(missing) records-"borg" else records)

    @Test fun therapyUsesTheInstalledLimitAndNeverChangesOtherResources() {
        val implants=RedImplants(play())
        assertEquals(54,implants.cap)
        assertEquals(40,implants.therapy(1))
        assertEquals(54,implants.therapy(24))
        for (invalid in listOf(-1,0,25,1000)) assertFailsWith<IllegalArgumentException>{implants.recover(invalid)}
        val next=play(applySheetPatches(source,implants.recover(24)))
        assertEquals(54,RedImplants(next).current)
        assertNull(RedImplants(next).therapy(1))
        assertEquals(42,next.values["humanity"].objectValue()["extra"].number())
        assertEquals(play().economy,next.economy)
        assertEquals(play().inventory,next.inventory)
        assertNull(RedImplants(play(missing=true)).therapy(1))
    }

    @Test fun removalCannotLoseAmmunitionWhenTheSourceStackIsMissingOrFull() {
        val gun=Json.parseToJsonElement("""{"uid":"gun","key":"gun","count":1,"loaded":4,"ammoUid":"ammo"}""")
        fun equipped(count:Int?):RedPlay {
            val entries=buildJsonArray {
                add(gun)
                if (count!=null) addJsonObject { put("uid","ammo");put("key","pack");put("count",count) }
            }
            return play(applySheetPatches(source,listOf(SheetPatch(
                path=sheetPath("values","inventory","entries"),value=entries))))
        }
        for (invalid in listOf(null,99997,100000)) {
            val actor=equipped(invalid)
            assertFailsWith<IllegalArgumentException>{actor.adjust("gun",0,false)}
            assertEquals(gun,actor.entries.first())
        }
        val allowed=equipped(99996)
        val changed=play(applySheetPatches(source,allowed.adjust("gun",0,false)))
        assertEquals(100000,changed.entries.single()["count"].number())
    }

    @Test fun removingLoadedLinkedWeaponReturnsRoundsButNotPriceOrHumanity() {
        var doc=source
        fun actor()=play(doc)
        fun implants()=RedImplants(actor())
        val changes=implants().add(records.getValue("gun"),"base","Левая") { 3 }
        doc=applySheetPatches(doc,changes)
        val uid=implants().installed.last().text("uid")
        assertFalse(implants().operational(uid))
        assertEquals(52,implants().cap)
        assertEquals(33,implants().current)
        assertEquals(200,actor().cash)
        assertFailsWith<IllegalArgumentException>{implants().remove("base")}
        doc=applySheetPatches(doc,implants().toggle("base","disabled"))
        assertTrue(implants().operational(uid))
        val gun=actor().entries.last()
        assertEquals(uid,gun.text("linkedCyberUid"))
        doc=applySheetPatches(doc,requireNotNull(actor().weapon(gun)).reload("ammo"))
        assertEquals(0,actor().entries.first()["count"].number())
        val removal=implants().remove(uid)
        assertEquals(2,removal.size)
        doc=applySheetPatches(doc,removal)
        assertEquals(54,implants().cap)
        assertEquals(33,implants().current)
        assertEquals(200,actor().cash)
        assertEquals(play(source).inventory,actor().inventory)
    }
}
