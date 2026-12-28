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
