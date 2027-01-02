package ru.dndshare.client

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class RedWeaponsTest {
    private fun item(id:Long,key:String,kind:String,facts:String)=CatalogueItem(id,1,key,data=buildJsonObject {
        put("red_key",key);put("red_kind",kind);put("facts",Json.parseToJsonElement(facts))
    })
    private val source=Json.parseToJsonElement("""{"values":{"luck":{"current":3},"inventory":{"extra":42,"entries":[
        {"uid":"g","key":"gun","equipped":true,"ammoUid":"a","loaded":4,"count":1},
        {"uid":"a","key":"ap","count":8,"note":"мой запас"},
        {"uid":"b","key":"normal","count":32},
        {"uid":"c","key":"shell","count":1}
    ]}}}""").jsonObject
    private fun play(doc:JsonObject=source,steps:Int=1):RedPlay {
        val records=listOf(
            item(1,"gun","weapon","""{"magazine":25,"reloadActions":$steps,"ammo":["rifle"],"damage":"5d6",
                "ranged":true,"autofire":4,"suppressiveFire":true,"weaponType":"assaultRifle"}"""),
            item(2,"ap","ammo","""{"ammoVariety":"rifle"}"""),
            item(3,"normal","ammo","""{"ammoVariety":"rifle"}"""),
            item(4,"shell","ammo","""{"ammoVariety":"shotgunShell"}"""))
        return RedPlay(doc["values"].objectValue(),RedCore(buildJsonObject {}),records.associateBy { it.redKey })
    }
    private fun RedPlay.gun()=requireNotNull(weapon(entries.first()))

    @Test fun damageUsesTheAmmunitionFromTheAttackEvenAfterReloading() {
        val base=play()
        val acid=item(2,"ap","ammo","""{"ammoVariety":"rifle","ammoType":"acid"}""")
        val sleep=item(3,"normal","ammo","""{"ammoVariety":"rifle","ammoType":"sleep"}""")
        val entries=base.entries.toMutableList()
        entries[0]=JsonObject(entries.first()+("lastAttack" to buildJsonObject {
            put("mode","single");put("ammoKey","ap")
        }))
        val document=applySheetPatches(source,listOf(SheetPatch(
            path=sheetPath("values","inventory","entries"),value=JsonArray(entries)
        )))
        fun actor(doc:JsonObject)=RedPlay(doc["values"].objectValue(),base.core,
            base.catalogue+mapOf("ap" to acid,"normal" to sleep))
        val before=actor(document).gun()
        assertEquals(RedDamageKind.ArmorWear,before.loadedDamageKind)
        assertEquals(listOf(RedDamageKind.ArmorWear,RedDamageKind.ManualEffect),before.ammunition.map { it.damageKind })
        val after=actor(applySheetPatches(document,before.reload("b"))).gun()
        assertEquals(RedDamageKind.ManualEffect,after.loadedDamageKind)
        assertEquals(RedDamageKind.ArmorWear,after.lastDamageKind)
        assertEquals(acid,after.lastAmmo)
        assertEquals("damage",after.request(true).text("kind"))
        assertEquals("Износ · ap",after.request(true).text("title"))
    }

    @Test fun changingStockIsAtomicAndConservesAmmunition() {
        val weapon=play().gun()
        assertEquals(listOf("a","b"),weapon.ammunition.map { it.uid })
        assertFailsWith<IllegalArgumentException>{weapon.reload("c")}
        val move=weapon.reload("b")
        assertEquals(1,move.size)
        val actor=play(applySheetPatches(source,move))
        assertEquals(25,actor.gun().loaded)
        assertEquals("b",actor.gun().row.text("ammoUid"))
        assertEquals(12,actor.entries[1]["count"].number())
        assertEquals("мой запас",actor.entries[1].text("note"))
        assertEquals(7,actor.entries[2]["count"].number())
        assertEquals(42,actor.inventory["extra"].number())
        val same=play(applySheetPatches(source,weapon.reload("a")))
        assertEquals(12,same.gun().loaded)
        assertEquals(0,same.entries[1]["count"].number())
        assertFailsWith<IllegalArgumentException>{same.adjust("a",0,false)}
    }

    @Test fun multiStepAndMissingOriginalStockNeverDiscardRounds() {
        val first=applySheetPatches(source,play(steps=2).gun().reload("b"))
        val gun=play(first,2).gun()
        assertEquals(1,gun.progress)
        assertEquals(4,gun.loaded)
        assertEquals(32,play(first).entries[2]["count"].number())
        val finished=play(applySheetPatches(first,gun.reload("b")),2).gun()
        assertEquals(0,finished.progress)
        assertEquals(25,finished.loaded)
        val orphan=play(applySheetPatches(source,listOf(SheetPatch(
            path=sheetPath("values","inventory","entries"),value=JsonArray(play().entries.filterNot { it.text("uid")=="a" })
        ))))
        assertFailsWith<IllegalArgumentException>{orphan.gun().reload("b")}
    }

    @Test fun disabledParentsAndCyclesBlockCyberWeaponsAndSpentDamageCannotRepeat() {
        val actor=play()
        val row=actor.entries.first()
        fun linked(parent:String,disabled:Boolean):RedWeapon {
            val installed=Json.parseToJsonElement("""[{"uid":"link","parentUid":"arm"},
                {"uid":"arm","disabled":$disabled,"parentUid":"$parent"}]""")
            val doc=applySheetPatches(source,listOf(SheetPatch(path=sheetPath("values","cyberware"),
                value=buildJsonObject {put("installations",installed)})))
            return requireNotNull(play(doc).weapon(JsonObject(row+("linkedCyberUid" to JsonPrimitive("link")))))
        }
        assertNull(linked("",false).unavailable(8))
        assertNotNull(linked("",true).unavailable(8))
        assertNotNull(linked("link",false).unavailable(8))
        fun damage(mode:String,margin:Int,done:Boolean=false):Boolean {
            val state=buildJsonObject { put("mode",mode);put("margin",margin);put("dv",12);put("damageResolved",done) }
            return requireNotNull(actor.weapon(JsonObject(row+("lastAttack" to state)))).canDamage
        }
        assertTrue(damage("autofire",2))
        assertFalse(damage("autofire",0))
        assertFalse(damage("suppressive",3))
        assertFalse(damage("single",2,true))
    }

    @Test fun modesUseTheSameEntryAndNeverSendDistanceWithManualDefense() {
        val gun=play().gun()
        assertEquals(listOf("single","aimed","autofire","suppressive"),gun.modes.map { it.key })
        assertFailsWith<IllegalArgumentException>{gun.attack("autofire",false,10,null,null,0,0)}
        val loaded=play(applySheetPatches(source,gun.reload("b"))).gun()
        val shot=loaded.attack("autofire",false,25,null,null,-1,2)
        assertEquals("g",shot.text("entryUid"))
        assertEquals(25,shot["distance"].number())
        assertNull(shot["dv"])
        assertEquals(2,shot["luck"].number())
        val aimed=loaded.attack("aimed",true,null,14,null,0,0)
        assertEquals("head",aimed.text("location"))
        assertNull(aimed["distance"])
        assertFailsWith<IllegalArgumentException>{loaded.attack("single",true,5,null,null,0,0)}
        assertFailsWith<IllegalArgumentException>{loaded.attack("single",false,5,14,null,0,0)}
    }
}
