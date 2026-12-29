package ru.dndshare.data

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.awaitCancellation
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
        val removed = active.returnAttackToBag(id)
        val stored = active.copy(data=applySheetPatches(active.data,removed))
        assertTrue(stored.values["weapon"].arrayValue().isEmpty())
        assertEquals(1,inventoryEntry(stored.values["items"].objectValue(),id)!!["count"].number())
    }

    @Test fun sessionLookupSelectsAutomaticallyAndFallsBackBeforeSending() = runTest {
        val second = CharacterSession("second", "Юг")
        val response = buildJsonObject { put("sessions", WireJson.encodeToJsonElement(listOf(session, second))) }
        var status = 200
        var available = response.toString()
        var unresponsive = false
        val requests = mutableListOf<String>()
        val (_, workspace) = login(Transport { path, method, _ ->
            when (path) {
                "/api/user/checkAuth" -> alice
                "/api/char/hero/sessions" -> {
                    requests += method
                    if (unresponsive) awaitCancellation()
                    Response(status, available)
                }
                else -> error(path)
            }
        }, Memory())
        assertEquals(second, workspace.characters.rollSession("hero", second.uuid))
        assertNull(workspace.characters.rollSession("hero", "left-session"))
        assertEquals(session, workspace.characters.rollSession("hero", null))
        available = """{"sessions":[]}"""
        assertNull(workspace.characters.rollSession("hero", null))
        status = 0
        assertNull(workspace.characters.rollSession("hero", second.uuid))
        assertNull(workspace.d20Rolls.pending("hero"))
        status = 503
        assertEquals(503, assertFailsWith<Problem> { workspace.characters.rollSession("hero", null) }.status)
        unresponsive = true
        assertNull(workspace.characters.rollSession("hero", second.uuid))
        assertEquals(List(7) { "GET" }, requests)
    }

    @Test fun specialWeaponAttackKeepsItsEventAndCostOnRetry() = runTest {
        val db = Memory()
        val sent = mutableListOf<JsonObject>()
        val uid = "spear"
        val event = buildJsonObject {
            put("id", "storm")
            put("status", "active")
            put("steps", buildJsonArray { add(buildJsonObject { put("key", "line") }) })
        }
        val weapon = buildJsonObject {
            put("uid", uid)
            put("item_id", 13)
            put("params", buildJsonObject { put("magic", buildJsonObject { put("remaining", 2) }) })
        }
        val original = sheet.copy(data = buildJsonObject {
            put("values", buildJsonObject { put("weapon", JsonArray(listOf(weapon))) })
        })
        val request = SheetRollRequest("Молния", "attack", targetUid = uid,
            eventData = buildJsonObject { put("weaponUseId", "storm") })
        val plan = prepareD20Roll(request, DndDerivedValues(original, records))
        val cost = SheetPatch(path = inventoryInstancePath(original, uid) + sheetPath("params", "magic", "remaining"),
            value = JsonPrimitive(1))
        val change = createSheetEdit(original.data, listOf(cost))
        val start = WeaponUsePlan(event, listOf(cost), null, 1)
        val network = Transport { path, _, body ->
            when {
                path.endsWith("checkAuth") -> alice
                path == "/api/char/hero" -> Response(200, WireJson.encodeToString(original))
                path.endsWith("/dice-roll") -> {
                    sent.add(Json.parseToJsonElement(requireNotNull(body)).jsonObject)
                    Response(0)
                }
                else -> error(path)
            }
        }
        val space = login(network, db).second
        space.characters.open("hero")
        assertFailsWith<Problem> { space.d20Rolls.d20("hero", original, session, plan, cost = change, weaponStart = start) }
        assertFailsWith<Problem> { space.d20Rolls.d20("hero") }
        assertEquals(2, sent.size)
        assertEquals(sent.first(), sent.last())
        assertEquals(event, sent.first()["weaponUse"].objectValue()["start"])
        assertEquals(uid, sent.first()["weaponUse"].objectValue().text("uid"))
        assertEquals(1, sent.first()["patches"].arrayValue().size)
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
        val context=DndDerivedValues(affected,items).tested()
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

    @Test fun holdTheOriginalStatusTransitionAcrossLostAttackResponse()=runTest {
        val affected=sheet.copy(data=applySheetPatches(sheet.data,listOf(SheetPatch(
            path=sheetPath("values","states"),value=Json.parseToJsonElement("""[{"effect_id":81,"uid":"a"}]""")))))
        val items=mapOf(
            81L to CatalogueItem(81,15,"Покров",data=Json.parseToJsonElement(
                """{"end_on":["attack"],"on_end_effect":{"id":82}}""").jsonObject),
            82L to CatalogueItem(82,15,"След"),
        )
        val intent=SheetRollRequest("Проверка","attack",ability=1)
        val edit=assertNotNull(attackCompletion(affected,items,intent,true,false))
        val plan=prepareD20Roll(intent,DndDerivedValues(affected,items),"normal")
        val roll=resolvePreparedD20(plan,listOf(14))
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
                    assertEquals(edit.patches.wireOperations(),doc["patches"])
                    assertEquals(edit.before,WireJson.decodeFromJsonElement<List<SheetPrecondition>>(doc.getValue("before")))
                    if (sends.size==1) {
                        fresh=affected.copy(version=9,data=applySheetPatches(affected.data,edit.patches))
                        Response(0)
                    } else Response(200,buildJsonObject {
                        put("version",fresh.version);put("roll",WireJson.encodeToJsonElement(roll))
                    }.toString())
                }
                else -> error(path)
            }
        }
        val access=login(network,db).second
        access.characters.open("hero")
        assertFailsWith<Problem> { access.d20Rolls.d20("hero",affected,session,plan,cost=edit) }
        val restored=login(network,db).second
        val (result,saved)=restored.d20Rolls.d20("hero")
        assertEquals(roll,result)
        assertEquals(2,sends.size)
        assertEquals(sends.first(),sends.last())
        assertNull(restored.d20Rolls.pending("hero"))
        assertEquals(edit.patches.single().value,saved.displayed.values["states"])
        Files.createDirectories(Path.of("build/test-rolls"))
        Files.writeString(Path.of("build/test-rolls/attack.json"),sends.first())
    }

    @Test fun effectDefinitionsFollowOnlyRelevantReferencesAndStopAtCycles()=runTest {
        val batches=mutableListOf<Set<Long>>()
        val entries=mapOf(
            81L to CatalogueItem(81,15,"Покров",data=Json.parseToJsonElement(
                """{"on_end_effect":{"id":82},"dictionary":{"id":900}}""").jsonObject),
            82L to CatalogueItem(82,15,"След",data=Json.parseToJsonElement("""{"on_end_effect":{"id":81}}""").jsonObject),
            90L to CatalogueItem(90,19,"Плащ",data=Json.parseToJsonElement(
                """{"armor_base":{"base_item_id":91},"status_effects":[{"effect_id":81}]}""").jsonObject),
            91L to CatalogueItem(91,12,"Основа")
        )
        val client=login(Transport { path,_,_ ->
            when {
                path.endsWith("checkAuth") -> alice
                path.startsWith("/api/items/by-ids?ids=") -> {
                    val ids=path.substringAfter("ids=").split(",").map { it.toLong() }.toSet()
                    batches+=ids
                    Response(200,buildJsonObject { put("items",WireJson.encodeToJsonElement(ids.mapNotNull(entries::get))) }.toString())
                }
                else -> error(path)
            }
        },Memory()).second
        assertEquals(entries,client.catalogue.sheetItems(setOf(90L)))
        assertEquals(listOf(setOf(90L),setOf(81L,91L),setOf(82L)),batches)
        assertEquals(setOf(91L),client.catalogue.referenceIds(Json.parseToJsonElement(
            """{"params":{"armor_base_item_id":91}}""").jsonObject))
    }
}
