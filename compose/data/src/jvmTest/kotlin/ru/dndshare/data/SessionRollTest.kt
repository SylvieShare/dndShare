package ru.dndshare.data

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class SessionRollTest {
    private val session = CharacterSession("3645911c-c767-40b5-a3d0-77b9d796c832","Север")
    private val sheet = CharacterSheet("DND5",7,Json.parseToJsonElement("""
        {"values":{"name":"Ада","STR":{"value":{"base":9}},"lvl":{"level":4},"items":{"equipped":[],
        "sections":[{"id":"bag","name":"Вещи","items":[{"uid":"first","item_id":13,"count":3}],"slots":{"first":0}}]}}}
    """).jsonObject,8)
    private val records = mapOf(13L to CatalogueItem(13,1,"Искра",data=Json.parseToJsonElement(
        """{"attacks":[{"dice_id":"d8","count":1}]}"""
    ).jsonObject))
    private val derived = DndDerivedValues(sheet,records)

    @Test fun baseActionsMatchWebRulesAndKeepNegativeBonuses() {
        val unarmed = presetAction(derived,PresetAction.Unarmed)
        assertEquals(1,unarmed.attack.bonus)
        assertEquals(0,rollSheet(unarmed.damage,derived).total)
        val improvised = presetAction(derived,PresetAction.Improvised,true)
        assertEquals(-1,improvised.attack.bonus)
        assertEquals("2d4-1",improvised.damage.formula)
        assertTrue(rollSheet(improvised.damage,derived).total in 1..7)
    }

    @Test fun movingOneFromAStackNeverDuplicatesTheUid() {
        val patches = sheet.equipAttack("first",records)
        val active = sheet.copy(data=applySheetPatches(sheet.data,patches))
        val row = active.values["weapon"].arrayValue().single().jsonObject
        val id = row.text("uid")
        assertNotEquals("first",id)
        assertEquals(2,inventoryEntry(active.values["items"].objectValue(),"first")!!["count"].number())
        assertEquals("1d8-1",weaponReadout(active,row,records,HandbookMetadata())?.expression())
        val removed = weaponItemMenuPatches(active,id,"weapon-to-inventory",buildJsonObject {},records)
        val stored = active.copy(data=applySheetPatches(active.data,removed))
        assertTrue(stored.values["weapon"].arrayValue().isEmpty())
        assertEquals(1,inventoryEntry(stored.values["items"].objectValue(),id)!!["count"].number())
    }

    @Test fun serverRollKeepsOriginalPreparedDiceAndRequestAcrossProcessRestart() = runTest {
        val plan = prepareD20Roll(presetAction(derived,PresetAction.Unarmed).attack,derived,"advantage")
        val result = resolvePreparedD20(plan,listOf(3,14))
        val db = Memory()
        val sent = mutableListOf<String>()
        val network = Transport { path,_,body ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero" -> Response(200,WireJson.encodeToString(sheet))
                path.endsWith("/dice-roll") -> {
                    sent += requireNotNull(body)
                    assertEquals(body,db.rows["account:7:d20-roll:hero"])
                    if (sent.size == 1) Response(0) else Response(200,buildJsonObject {
                        put("version",sheet.version); put("eventId",429); put("roll",WireJson.encodeToJsonElement(result))
                    }.toString())
                }
                else -> error(path)
            }
        }
        val (client,space)=login(network,db)
        space.characters.open("hero")
        assertFailsWith<Problem> { space.d20Rolls.d20("hero",sheet,session,plan) }
        assertEquals(409,assertFailsWith<Problem> { client.account.logout() }.status)
        val reopened = login(network,db).second
        assertNotNull(reopened.d20Rolls.pending("hero"))
        assertFailsWith<Problem> { reopened.d20Rolls.d20("hero",sheet,session,plan) }
        assertFailsWith<Problem> { reopened.characters.edit("hero",reopened.characters.cached("hero")!!,
            listOf(sheet.manualStatPatch("STR",14))) }
        val (roll,_) = reopened.d20Rolls.d20("hero")
        assertEquals(15,roll.total)
        assertEquals(14,roll.selected)
        assertEquals(2,sent.size)
        assertEquals(sent[0],sent[1])
        assertNull(reopened.d20Rolls.pending("hero"))
        Files.createDirectories(Path.of("build/test-rolls"))
        Files.writeString(Path.of("build/test-rolls/d20.json"),sent.first())
    }

    @Test fun saveFreezesBothOutcomesAndRecoversOneAfterTimeout() = runTest {
        val effect = CatalogueItem(82,9,"Опутан",data=Json.parseToJsonElement(
            """{"repeat_save":{"ability":1,"dc":12,"condition":"Освободиться"}}""").jsonObject)
        val items=mapOf(effect.id to effect)
        val affected=sheet.copy(data=applySheetPatches(sheet.data,listOf(SheetPatch(
            path=sheetPath("values","states"),value=Json.parseToJsonElement("""[{"uid":"state","effect_id":82,"params":{}}]""")))))
        val context=DndDerivedValues(affected,items)
        val state=statusMechanic(affected,items,"state")!!
        assertFailsWith<IllegalArgumentException> { state.bind("repeat") }
        val binding=state.bind("repeat",true)
        val status=statusSaveOutcomes(affected,items,binding)
        assertEquals(status.before,status.resolve(11))
        assertTrue(status.resolve(12).isEmpty())
        val plan=prepareD20Roll(context.checks("STR").save.copy(statusAction=binding),context,"normal")
        val roll=resolvePreparedD20(plan,listOf(19))
        val db=Memory()
        var fresh=affected
        val sends=mutableListOf<String>()
        val network=Transport { path,_,body ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero" -> Response(200,WireJson.encodeToString(fresh))
                path.endsWith("/dice-roll") -> {
                    sends+=requireNotNull(body)
                    val doc=WireJson.parseToJsonElement(body).jsonObject
                    assertEquals(status,WireJson.decodeFromJsonElement<StatusSaveOutcomes>(doc.getValue("statusSave")))
                    fresh=sheet.copy(version=9,data=applySheetPatches(affected.data,listOf(SheetPatch(
                        path=sheetPath("values","states"),value=status.resolve(roll.total)))))
                    if (sends.size==1) Response(0) else Response(200,buildJsonObject {
                        put("version",fresh.version);put("roll",WireJson.encodeToJsonElement(roll))
                    }.toString())
                }
                else -> error(path)
            }
        }
        val access=login(network,db).second
        access.characters.open("hero")
        assertFailsWith<IllegalArgumentException> { access.d20Rolls.d20("hero",affected,session,plan) }
        assertFailsWith<Problem> { access.d20Rolls.d20("hero",affected,session,plan,status) }
        val resumed=login(network,db).second
        val (_,saved)=resumed.d20Rolls.d20("hero")
        assertEquals(fresh,saved.sheet)
        assertEquals(sends.first(),sends.last())
        assertNull(resumed.d20Rolls.pending("hero"))
        Files.createDirectories(Path.of("build/test-rolls"))
        Files.writeString(Path.of("build/test-rolls/save.json"),sends.first())
    }

    @Test fun paidRepeatPreservesPreconditionsAndUsesOneReceiptAfterRestart() = runTest {
        val db=Memory()
        val sent=mutableListOf<String>()
        val path=sheetPath("values","items","sections")+sheetSelector("id",JsonPrimitive("bag"))+
            sheetPath("items")+sheetSelector("uid",JsonPrimitive("first"))+sheetPath("count")
        val cost=createSheetEdit(sheet.data,listOf(SheetPatch(path=path,value=JsonPrimitive(2))))
        val next=sheet.copy(version=9,data=applySheetPatches(sheet.data,cost.patches))
        val plan=prepareD20Roll(SheetRollRequest("Повторная проверка",ability=1),DndDerivedValues(sheet,records),"normal")
        val result=resolvePreparedD20(plan,listOf(13))
        val server=Transport { endpoint,method,raw ->
            when {
                endpoint.endsWith("/checkAuth") -> alice
                endpoint.endsWith("/dice-roll") -> {
                    sent.add(requireNotNull(raw))
                    if (sent.size==1) Response(0) else Response(200,buildJsonObject {
                        put("version",9);put("eventId",91);put("roll",WireJson.encodeToJsonElement(result))
                    }.toString())
                }
                method=="GET" -> Response(200,WireJson.encodeToString(if (sent.isEmpty()) sheet else next))
                else -> error("Unexpected $method $endpoint")
            }
        }
        val ws=login(server,db).second
        ws.characters.open("hero")
        val invalid=cost.copy(before=listOf(cost.before.single().copy(value=JsonPrimitive(0))))
        assertFailsWith<IllegalArgumentException> { ws.d20Rolls.d20("hero",sheet,session,plan,cost=invalid) }
        assertTrue(sent.isEmpty())
        assertFailsWith<Problem> { ws.d20Rolls.d20("hero",sheet,session,plan,cost=cost) }
        val reopened=login(server,db).second
        val (rolled,fresh)=reopened.d20Rolls.d20("hero")
        assertEquals(13,rolled.selected)
        assertEquals(next,fresh.sheet)
        assertEquals(2,sent.size)
        assertEquals(sent[0],sent[1])
        val packet=Json.parseToJsonElement(sent.first()).jsonObject
        assertEquals(3,packet["before"].arrayValue().single().objectValue()["value"].number())
        assertEquals(2,packet["patches"].arrayValue().single().objectValue()["value"].number())
        assertNull(reopened.d20Rolls.pending("hero"))
        Files.createDirectories(Path.of("build/test-rolls"))
        Files.writeString(Path.of("build/test-rolls/reroll.json"),sent.first())
    }
}
