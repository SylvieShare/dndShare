package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class RedHealthTest {
    private val source=WireJson.parseToJsonElement("""{"values":{
        "roles":[{"key":"solo","choices":{"damageDeflection":2}}],
        "stats":{"BODY":6,"WILL":6,"LUCK":6},"health":{"current":40,"stabilized":true},"luck":{"current":1},
        "inventory":{"entries":[{"uid":"item","key":"jacket","equipped":true}]},
        "cyberware":{"installations":[{"uid":"skin","key":"cyberware-skin-weave"}]}}}""").jsonObject
    private val items=mapOf("jacket" to CatalogueItem(5,1,"Куртка",data=WireJson.parseToJsonElement(
        """{"facts":{"bodySP":11,"headSP":0},"red_kind":"armor","red_key":"jacket"}""").jsonObject))
    private fun game(doc: JsonObject)=testRedHealth(RedPlay(doc.getValue("values").jsonObject,RedCore(JsonObject(emptyMap())),items))

    @Test fun manualNpcProjectionMatchesServerArmorReceipts() {
        // Same manual cases as TestRedImpactArmorReceipt, including an odd SP and a blocked hit.
        fun verify(hit:RedHit,amount:Int,current:Int,sp:Int,hp:Int,nextSp:Int,protection:Int) {
            val result=hit.preview(amount,current,sp)
            assertEquals(hp,result.remaining)
            assertEquals(protection,result.protection)
            assertEquals(nextSp,(sp-result.wear).coerceAtLeast(0))
            assertTrue(result.edits.isEmpty())
        }
        verify(RedHit(),8,23,5,20,4,5)
        verify(RedHit(),10,30,11,30,11,11)
        verify(RedHit(mode="half"),10,30,11,26,10,6)
        verify(RedHit(nonlethal=true,critical=true),30,4,7,1,7,7)
        verify(RedHit(location="head",critical=true),12,30,5,11,4,5)
        verify(RedHit(mode="ignore"),14,30,11,16,11,0)
        verify(RedHit(location="head",mode="half",wear=2),9,23,7,13,5,4)
        verify(RedHit(wear=10),3,9,1,7,0,1)
        assertEquals(WireJson.parseToJsonElement("""{"location":"head","armorMode":"half","critical":false,"nonlethal":true,"ablation":2}"""),
            RedHit("head","half",2,true,true).packet())
        assertFailsWith<IllegalArgumentException> { RedHit(wear=11) }
        assertFailsWith<IllegalArgumentException> { RedHit(location="leg") }
    }

    @Test fun damagePreviewUsesActualHealthAndIncludesTheMortalInjuryRule() {
        val hp=game(source)
        val head=hp.damage(12,"head","half",1,true,false)
        assertEquals(4,head.protection)
        assertEquals(2,head.deflected)
        assertEquals(6,head.penetrating)
        assertEquals(17,head.hpLoss)
        assertEquals(23,head.remaining)
        assertTrue(head.criticalInjury)
        val next=game(applySheetPatches(source,head.edits))
        assertEquals(head.remaining,next.current)
        assertEquals(6,next.armor("head"))
        assertEquals(11,next.armor("body"))
        val stun=next.damage(100,"body","full",2,true,true)
        assertEquals(1,stun.remaining)
        assertEquals(0,stun.wear)
        assertFalse(stun.criticalInjury)
        val downDoc=applySheetPatches(source,hp.damage(50,"body","ignore",1,false,false).edits)
        val down=game(downDoc)
        val hit=down.damage(1,"body","ignore",1,false,false)
        assertEquals(0,hit.remaining)
        assertTrue(hit.criticalInjury)
        assertEquals(1,game(applySheetPatches(downDoc,hit.edits))
            .health["deathSavePenalty"].number())
        assertFalse(down.damage(1,"body","full",1,false,false).criticalInjury)
    }

    @Test fun restRepairsBothImplantLocationsWithoutTouchingOtherArmorOrUnknownFields() {
        val installed=Json.parseToJsonElement("""[{"uid":"skin","key":"cyberware-skin-weave",
            "ablation":{"head":1,"body":3,"extension":7},"note":"архив"},
            {"uid":"spare","key":"cyberware-skin-weave","ablation":{"body":1}}]""")
        val doc=applySheetPatches(source,listOf(SheetPatch(path=sheetPath("values","cyberware","installations"),value=installed)))
        val actor=game(doc).actor
        val restored=game(applySheetPatches(doc,RedImplants(actor).repair("skin"))).actor
        val rows=RedImplants(restored).installed
        assertEquals(2,rows.first()["ablation"].objectValue()["body"].number())
        assertEquals(0,rows.first()["ablation"].objectValue()["head"].number())
        assertEquals(7,rows.first()["ablation"].objectValue()["extension"].number())
        assertEquals("архив",rows.first().text("note"))
        assertEquals(installed.jsonArray[1],rows.last())
        assertEquals(actor.inventory,restored.inventory)
        assertFailsWith<IllegalArgumentException>{ RedImplants(game(source).actor).repair("skin") }
    }

    @Test fun manualAblationAndShieldHitPointsUseSeparateBoundsAndPreserveNestedData() {
        val armor=CatalogueItem(5,1,"Защита",data=Json.parseToJsonElement(
            """{"red_kind":"armor","red_key":"jacket","facts":{"bodySP":11,"headSP":5,"shieldHP":10}}""").jsonObject)
        val actor=RedPlay(source.getValue("values").jsonObject,RedCore(JsonObject(emptyMap())),mapOf("jacket" to armor))
        val changes=actor.adjust("item",1,true,armor=mapOf("body" to 4,"head" to 5,"shieldHP" to 0))
        assertEquals(1,changes.size)
        val row=game(applySheetPatches(source,changes)).actor.entries.single()
        assertEquals(listOf(7,0,0),actor.armorTracks(row).map { it.remaining })
        for ((key,n) in listOf("head" to 6,"shieldHP" to 11,"body" to -1,"unknown" to 1))
            assertFailsWith<IllegalArgumentException>{ actor.adjust("item",1,true,armor=mapOf(key to n)) }
    }

    @Test fun reviveKeepsInjuriesAndRestoresOnlyTheSelectedHealth() {
        val hp=WireJson.parseToJsonElement(
            """{"dead":true,"current":0,"deathSavePenalty":3,"injuries":[{"key":"scar"}],"extension":1}""")
        val doc=applySheetPatches(source,listOf(SheetPatch(path=sheetPath("values","health"),value=hp)))
        val actor=game(doc)
        assertFailsWith<IllegalArgumentException>{ actor.revive(0) }
        assertFailsWith<IllegalArgumentException>{ actor.revive(actor.stats.maximum+1) }
        val restored=game(applySheetPatches(doc,actor.revive(4)))
        assertFalse(restored.dead)
        assertEquals(4,restored.current)
        assertEquals(0,restored.health.getValue("deathSavePenalty").number())
        assertEquals(1,restored.health["extension"].number())
        assertEquals(actor.injuries,restored.injuries)
        assertFailsWith<IllegalArgumentException>{ restored.revive(4) }
    }

    @Test fun wearAndRoleStateAreCommittedWithHealthAndTurnReset() {
        val hero = game(source)
        assertEquals(11,hero.armor("body"))
        assertEquals(7,hero.armor("head"))
        val hit = hero.damage(19,"body","full",1,false,false)
        assertEquals(6,hit.hpLoss)
        val first = applySheetPatches(source,hit.edits)
        val next = game(first)
        assertEquals(10,next.armor("body"))
        assertEquals(34,next.current)
        assertEquals(9,next.damage(19,"body","full",1,false,false).hpLoss)
        assertFailsWith<IllegalArgumentException> { next.recover(1) }
        val stable = applySheetPatches(first,next.stabilize()+next.newTurn()+next.startSession())
        val after = game(stable)
        assertEquals(7,after.damage(19,"body","full",1,false,false).hpLoss)
        assertEquals(40,game(applySheetPatches(stable,after.recover(1))).current)
        assertEquals(6,after.actor.values["luck"].objectValue()["current"].number())
        val limited = hero.damage(80,"body","ignore",2,true,true)
        assertEquals(0,limited.wear)
        assertEquals(1,game(applySheetPatches(source,limited.edits)).current)
    }

    @Test fun fireUsesHighestDamageAndGameEffectsRemainReversible() {
        var doc=source
        fun apply(patches: List<SheetPatch>) { doc=applySheetPatches(doc,patches) }
        apply(game(doc).condition("fire4"))
        apply(game(doc).condition("fire2"))
        apply(game(doc).endTurn())
        assertEquals(36,game(doc).current)
        assertFailsWith<IllegalArgumentException> { game(doc).condition("fire2") }
        val record=CatalogueItem(1,1,"Игровой эффект",data=WireJson.parseToJsonElement(
            """{"red_kind":"drug","red_key":"drug-black-lace","facts":{"quantity":2,"hours":1}}""").jsonObject)
        fun play() = testRedHealth(RedPlay(doc.getValue("values").jsonObject,RedCore(JsonObject(emptyMap())),items+(record.redKey to record)))
        apply(play().actor.acquire(record,false))
        val id=play().actor.entries.last().text("uid")
        apply(play().consume(id) { 3 })
        assertEquals(-6,play().actor.values["humanity"].objectValue()["current"].number())
        assertFailsWith<IllegalArgumentException> { play().consume(id) }
        apply(play().endEffect(play().conditions.last().text("uid"),true))
        assertEquals(0,play().actor.values["humanity"].objectValue()["current"].number())
        assertEquals(1,play().actor.entries.last()["count"].number())
    }
}
