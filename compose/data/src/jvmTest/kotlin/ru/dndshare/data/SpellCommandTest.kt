package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class SpellCommandTest {
    private val raw = Json.parseToJsonElement("""
        {"values":{"name":"Ада","spells":{"slot_pools":{"short_rest":[{"level":1,"total":1,"used":0}],
        "long_rest":[{"level":1,"total":2,"used":0}]},"tabs":[{"key":"book","spells":[
        {"id":35,"key":"spark","prepared":true}],"mode":"prepared","casting_ability":4}]}}}
    """).jsonObject
    private val spell = CatalogueItem(35,5,"Искра",data=buildJsonObject {
        put("lvl",1);put("concentration",true)
        putJsonArray("status_effects") { add(buildJsonObject { put("key","glow");putJsonObject("effect") { put("id",77) } }) }
        put("application_targets",buildJsonObject { put("count",1);put("per_slot",1) })
    })
    private val sheet = CharacterSheet("DND5",7,raw,3)
    private val derived = DndDerivedValues(sheet,mapOf(35L to spell))
    private fun cast(vararg targets: String) = buildJsonObject {
        put("entryKey","spark");put("spendSlot",true);put("pool","short_rest");put("castLevel",1)
        put("targets",JsonArray(targets.map(::JsonPrimitive)))
    }

    @Test fun exhaustedSelectionCannotSilentlySwitchRestPool() {
        val reference=assertNotNull(findSpellReference(sheet,"spark"))
        val options=spellSlotOptions(sheet,spell,reference)
        val choice=SpellSlotSelection.initial(1,options)
        assertEquals("short_rest",choice.pool)
        val used=sheet.copy(data=applySheetPatches(raw,listOf(spellSlotUsedPatch(sheet,"short_rest",1,1))))
        val remaining=spellSlotOptions(used,spell,reference)
        assertNull(choice.available(remaining))
        assertEquals("long_rest",remaining.single().text("pool"))
        assertFailsWith<IllegalArgumentException> { spellCastIntent(used,cast("self"),derived.items,null) }
        val switched=choice.copy(pool="long_rest")
        assertNotNull(switched.available(remaining))
        assertEquals("long_rest",switched.available(options.reversed())?.text("pool"))
        val fields=JsonObject(cast("self")+("pool" to JsonPrimitive(switched.pool)))
        assertEquals("long_rest",spellCastIntent(used,fields,derived.items,null).text("pool"))
        assertNull(switched.available(remaining+remaining))
        assertEquals((1..9).toList(),castCircles(1,remaining,false,true))
        assertEquals(listOf(1),castCircles(1,remaining,true,true))
        assertEquals(listOf(1),castCircles(1,remaining,false,false))
    }

    @Test fun bookChangesPreserveGrantsAndSpend() {
        val config=BookConfig("Ритуалы",null,"spellbook",5,2,-1)
        val add=sheet.configureBook(null,config)
        val changed=sheet.copy(data=applySheetPatches(raw,add))
        val newBook=changed.values["spells"].objectValue()
        val second=newBook["tabs"].arrayValue().last().jsonObject
        assertEquals(config,BookConfig.from(second))
        val grant=buildJsonObject { put("key","gift");put("id",501);put("tab_key",second.text("key")) }
        val attached=changed.copy(data=applySheetPatches(changed.data,listOf(SheetPatch(
            path=sheetPath("values","spells","grants"),value=JsonArray(listOf(grant))
        ))))
        val removed=attached.copy(data=applySheetPatches(attached.data,attached.removeBook(second.text("key"))))
        assertEquals(1,removed.values["spells"].objectValue()["tabs"].arrayValue().size)
        val detached=removed.values["spells"].objectValue()["grants"].arrayValue().single().jsonObject
        assertNull(detached["tab_key"])
        assertEquals(501,detached["id"].number())
        val spent=sheet.copy(data=applySheetPatches(raw,listOf(spellSlotUsedPatch(sheet,"long_rest",1,2))))
        val slots=spent.configurePools(mapOf("long_rest" to List(9) { if (it==0) 1 else 0 }))
        val updated=spent.copy(data=applySheetPatches(spent.data,slots))
        val pools=updated.values["spells"].objectValue()["slot_pools"].objectValue()
        assertEquals(1,pools["long_rest"].arrayValue().single().jsonObject["used"].number())
        assertEquals(1,pools["short_rest"].arrayValue().size)
        assertFailsWith<IllegalArgumentException>{ sheet.configureBook("book",config.copy(mode="oops")) }
    }

    @Test fun orderSlotsAndBookChanges() {
        val options = spellSlotOptions(sheet,spell,findSpellReference(sheet,"spark")!!)
        assertEquals(listOf("short_rest","long_rest"),options.map { it.text("pool") })
        val other = spell.copy(id=36,name="Туман")
        val patch = sheet.bookEntry("book",other,derived.items)
        val changed = sheet.copy(data=applySheetPatches(raw,listOf(patch)))
        val key = patch.value.jsonObject.text("key")
        assertEquals(36,findSpellReference(changed,key)?.get("id").number())
        assertFailsWith<IllegalArgumentException> { changed.bookEntry("book",other,derived.items) }
        val cleared = applySheetPatches(changed.data,listOf(changed.bookEntry("book",null,derived.items,key)))
        assertEquals(raw,cleared)
        val bonuses = sheet.castingBonuses("book",1,2)
        val boosted = sheet.copy(data=applySheetPatches(raw,bonuses))
        val stats = spellReadout(boosted,"spark",derived.items,derived.metadata,testBook(boosted,derived.items).getValue("spark"))
        assertEquals(3,stats.attack)
        assertEquals(12,stats.save)
    }

    @Test fun targetsRespectLimitsBeforeSending() = runTest {
        val api = Transport { path,_,_ -> if (path.endsWith("checkAuth")) alice else error(path) }
        val spells = login(api,Memory()).second.applications
        assertFailsWith<IllegalArgumentException> { spells.cast("hero",derived,cast("self","other"),null) }
        assertFailsWith<IllegalArgumentException> { spells.cast("hero",derived,cast("other"),null) }
        assertFailsWith<IllegalArgumentException> { spells.concentrate("hero",sheet,35,"token") }
    }

    @Test fun oneLinkedEffectNeedsItsActualKeyAndExplicitConfirmation() {
        val fields=cast("self")
        fun intent(item:CatalogueItem,input:JsonObject)=spellCastIntent(sheet,input,mapOf(item.id to item),"table")
        assertEquals("glow",intent(spell,fields).text("optionKey"))
        val conditional=spell.copy(data=JsonObject(spell.data + ("status_effects" to
            Json.parseToJsonElement("""[{"key":"glow","condition":"В сумраке","apply_on":"cast","effect":{"id":77}},
              {"key":"hit","apply_on":"hit","effect":{"id":78}}]"""))))
        assertFailsWith<IllegalArgumentException>{ intent(conditional,fields) }
        val allowed=JsonObject(fields+("conditionsMet" to JsonPrimitive(true)))
        assertEquals("glow",intent(conditional,allowed).text("optionKey"))
        assertFalse("conditionsMet" in intent(conditional,allowed))
        assertFailsWith<IllegalArgumentException> { intent(conditional,JsonObject(allowed+("optionKey" to JsonPrimitive("hit")))) }
        assertFailsWith<IllegalArgumentException> { intent(conditional,cast()) }
        val manual=intent(conditional,JsonObject(cast()+("manual" to JsonPrimitive(true))))
        assertTrue(manual["manual"]==JsonPrimitive(true))
        assertEquals("",manual.text("optionKey"))
    }

    @Test fun targetsShareBudgetAndRespectMembershipAndPermissions()=runTest {
        val policy=spellTargetPolicy(spell,3)
        assertEquals(3,policy.maximum)
        val chosen=SpellTargets().toggle("self",3).toggle("peer",3).forMaster(10,3)
        assertEquals(1,chosen.dm)
        assertEquals(chosen,chosen.toggle("third",3))
        assertEquals(SpellTargets(listOf("peer")),SpellTargets(dm=1).toggle("peer",1))
        assertEquals(SpellTargets(dm=1),SpellTargets(listOf("self")).forMaster(1,1))
        val session=CharacterSession("table","Партия")
        val campaign=Campaign("table","Партия","active")
        val person=buildJsonObject { put("charUuid","peer") }
        val view=SessionView(campaign,"player","hero",participants=listOf(person,person))
        assertEquals(setOf("peer"),view.applicationRecipients("hero").keys)
        val api=login(Transport { path,_,_ -> if(path.endsWith("checkAuth")) alice else error(path) },Memory()).second.applications
        val locked=campaign.copy(settings=Json.parseToJsonElement("""{"interactions":{"spells":false}}""").jsonObject)
        for (invalid in listOf(view.copy(session=locked),view.copy(myRole="gm"),view.copy(myCharUuid="another"),
                view.copy(participants=emptyList()),view.copy(session=campaign.copy(uuid="other")))) {
            assertFailsWith<IllegalArgumentException> { api.cast("hero",derived,cast("peer"),session,invalid) }
        }
        assertFailsWith<IllegalArgumentException> { api.cast("hero",derived,cast("peer","peer"),session,view) }
        assertFalse(api.pending("hero"))
    }

    @Test fun receiptMustAccountForEachPlayerAndMasterRequest() {
        val request=JsonObject(cast("self","peer")+("dmCount" to JsonPrimitive(1)))
        val player=buildJsonObject { put("id",11);put("purpose","use");put("senderCharUuid","hero");put("recipientCharUuid","peer") }
        val dm=buildJsonObject { put("id",12);put("purpose","use");put("senderCharUuid","hero");put("addressedToDm",true) }
        fun receipt(vararg rows:JsonObject)=buildJsonObject { putJsonObject("self") {};put("transfers",JsonArray(rows.toList())) }
        assertTrue(castReceiptMatches("hero",request,receipt(dm,player)))
        assertFalse(castReceiptMatches("hero",request,receipt(player)))
        assertFalse(castReceiptMatches("hero",request,receipt(dm,dm)))
        assertFalse(castReceiptMatches("hero",request,receipt(dm,JsonObject(player+("recipientCharUuid" to JsonPrimitive("other"))))))
        assertFalse(castReceiptMatches("hero",request,JsonObject(receipt(dm,player)-"self")))
    }

    @Test fun creationUsesItsOwnConditionAndQuantityAndCannotLeakSpellTargets() {
        val recipe=spell.copy(data=Json.parseToJsonElement("""{"lvl":1,"item_creation":[{
          "key":"berries","choose_count":true,"condition":"Нужна ветка","outputs":[{"item":91,"count":3,"per_slot":2,"scaling_step":2}]
        }]}""").jsonObject)
        val fields=JsonObject(cast("peer")+buildJsonObject {
            put("spendSlot",false);put("castLevel",3);put("dmCount",1);put("optionKey","stale")
            put("creationKey","berries");put("createAll",false);put("createdCount",5)
        })
        fun make(raw:JsonObject)=spellCastIntent(sheet,raw,mapOf(recipe.id to recipe),null)
        assertFailsWith<IllegalArgumentException>{make(fields)}
        val confirmed=JsonObject(fields+("conditionsMet" to JsonPrimitive(true)))
        val request=make(confirmed)
        assertEquals(5,request["createdCount"].number())
        assertEquals(JsonArray(listOf(JsonPrimitive("self"))),request["targets"])
        assertEquals(0,request["dmCount"].number())
        assertEquals("",request.text("optionKey"))
        assertFailsWith<IllegalArgumentException>{make(JsonObject(confirmed+("createdCount" to JsonPrimitive(6))))}
        assertEquals(0,spellOutputLimit(buildJsonObject { put("count",1000) },1,1))
    }

    @Test fun pendingTargetsOnlyIncludesOutgoingApplicationsOfThisCharacter()=runTest {
        val network=Transport { path,_,_ ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero/item-transfers" -> Response(200,"""{"transfers":[
                    {"id":7,"senderCharUuid":"hero","purpose":"use","status":"pending"},
                    {"id":8,"senderCharUuid":"other","purpose":"use","status":"pending"},
                    {"id":9,"senderCharUuid":"hero","purpose":"transfer","status":"pending"},
                    {"id":10,"senderCharUuid":"hero","purpose":"use","status":"pending","application":{"concentrationId":"focus"}},
                    {"id":11,"senderCharUuid":"hero","purpose":"use","status":"pending","application":{"concentrationId":"old"}},
                    {"id":12,"senderCharUuid":"other","purpose":"use","status":"pending","application":{"concentrationId":"focus"}}
                ]}""")
                else -> error(path)
            }
        }
        val api=login(network,Memory()).second.applications
        assertEquals(setOf(7L),api.pendingTargets("hero",setOf(7L,8L,9L),null))
        assertEquals(setOf(10L),api.pendingTargets("hero",emptySet(),"focus"))
        assertEquals(setOf(7L,10L),api.pendingTargets("hero",setOf(7L),"focus"))
        assertTrue(api.pendingTargets("hero",emptySet(),"").isEmpty())
    }

    @Test fun incompleteGroupReceiptKeepsTheOriginalRequestUntilEveryTargetIsConfirmed()=runTest {
        val db=Memory()
        val spell3=spell.copy(data=JsonObject(spell.data+("application_targets" to buildJsonObject { put("count",3) })))
        val book=DndDerivedValues(sheet,mapOf(35L to spell3))
        val session=CharacterSession("second","Партия")
        val room=SessionView(Campaign("second","Партия","active"),"player","hero",
            participants=listOf(buildJsonObject { put("charUuid","peer") }))
        val fields=JsonObject(cast("self","peer")+("dmCount" to JsonPrimitive(1)))
        val issued=mutableListOf<String>()
        val after=sheet.copy(version=4,data=applySheetPatches(raw,listOf(spellSlotUsedPatch(sheet,"short_rest",1,1))))
        val network=Transport { path,_,body ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero" -> Response(200,WireJson.encodeToString(if(issued.isEmpty())sheet else after))
                path.endsWith("/spell-cast") -> {
                    issued+=requireNotNull(body)
                    if (issued.size==1) Response(200,"""{"self":{},"transfers":[]}""")
                    else Response(200,"""{"self":{},"transfers":[
                      {"id":5,"purpose":"use","senderCharUuid":"hero","recipientCharUuid":"peer"},
                      {"id":6,"purpose":"use","senderCharUuid":"hero","addressedToDm":true}
                    ]}""")
                }
                else -> error(path)
            }
        }
        val space=login(network,db).second
        space.characters.open("hero")
        assertEquals(502,assertFailsWith<Problem>{space.applications.cast("hero",book,fields,session,room)}.status)
        assertTrue(space.applications.pending("hero"))
        val restored=login(network,db).second.applications
        val receipt=restored.retry("hero")
        assertEquals("second",receipt.sessionUuid)
        assertEquals(2,issued.size)
        assertEquals(issued.first(),issued.last())
        assertFalse(restored.pending("hero"))
        assertEquals(4,receipt.sheet.sheet.version)
    }

    @Test fun lostResponseRepeatsTheSameCastAndSpendsOneSlot() = runTest {
        val db=Memory()
        var current=sheet
        val commands=mutableListOf<String>()
        val network=Transport { path,_,body ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero" -> Response(200,WireJson.encodeToString(current))
                path.endsWith("/spell-cast") -> {
                    commands += requireNotNull(body)
                    val request=Json.parseToJsonElement(body).jsonObject
                    assertEquals(3,request["version"].number())
                    assertEquals("short_rest",request.text("pool"))
                    assertTrue(request.text("clientActionId").isNotBlank())
                    if (commands.size == 1) {
                        val change=spellSlotUsedPatch(current,"short_rest",1,1)
                        current=sheet.copy(version=4,data=applySheetPatches(raw,listOf(change)))
                        Response(0)
                    } else Response(200,"""{"transfers":[],"self":{"note":"Свет"}}""")
                }
                else -> error(path)
            }
        }
        val (client,space)=login(network,db)
        space.characters.open("hero")
        assertFailsWith<Problem> { space.applications.cast("hero",derived,cast("self"),null) }
        assertTrue(space.applications.pending("hero"))
        assertFailsWith<Problem> { client.account.logout() }
        val restored=login(network,db).second
        assertFailsWith<Problem> { restored.applications.cast("hero",derived,cast("self"),null) }
        val receipt=restored.applications.retry("hero")
        assertEquals(commands.first(),commands.last())
        assertEquals(2,commands.size)
        assertEquals(4,receipt.sheet.sheet.version)
        assertEquals("Свет",receipt.response["self"].objectValue().text("note"))
        assertFalse(restored.applications.pending("hero"))
        val available=spellSlotOptions(receipt.sheet.sheet,spell,findSpellReference(sheet,"spark")!!)
        assertEquals("long_rest",available.single().text("pool"))
    }
}
