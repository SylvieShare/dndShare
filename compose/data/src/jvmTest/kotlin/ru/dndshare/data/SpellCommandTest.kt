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
        put("application_targets",buildJsonObject { put("count",1);put("per_slot",1) })
    })
    private val sheet = CharacterSheet("DND5",7,raw,3)
    private val derived = DndDerivedValues(sheet,mapOf(35L to spell))
    private fun cast(vararg targets: String) = buildJsonObject {
        put("entryKey","spark");put("spendSlot",true);put("pool","short_rest");put("castLevel",1)
        put("targets",JsonArray(targets.map(::JsonPrimitive)))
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
