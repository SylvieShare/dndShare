package ru.dndshare.client

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class SystemContractsTest {
    @Test fun listAndSheetNameEveryRedRoleInOrder() {
        val values=Json.parseToJsonElement("""{"roles":[{"key":"solo","rank":4},{"key":"netrunner","rank":3},
            {},{"key":"custom"}]}""").jsonObject
        assertEquals("Соло · 4 / Нетраннер · 3 / custom",redRoleSummary(values,
            mapOf("solo" to "Соло","netrunner" to "Нетраннер")))
        assertEquals("",redRoleSummary(buildJsonObject {},emptyMap()))
    }

    @Test fun v20TracksEachHealthPositionAndPreservesRowProperties() {
        var doc = Json.parseToJsonElement("""{"health":["bashing","lethal"],"disciplines":[{"name":"Влияние","custom":true}]}""").jsonObject
        for (next in listOf("lethal","aggravated","","bashing")) {
            val health = testVampire(doc).nextWound(doc,0)
            assertEquals(7, health.size)
            assertEquals(next, health[0].jsonPrimitive.content)
            assertEquals("lethal", health[1].jsonPrimitive.content)
            doc = JsonObject(doc + ("health" to health))
        }
        val fields = editVampireRow(doc, "disciplines", 0, points = 3)
        assertEquals(5, fields.size)
        assertEquals("Влияние", fields.first().jsonObject.text("name"))
        assertEquals(JsonPrimitive(true), fields.first().jsonObject["custom"])
        assertEquals(3, changeBlood(JsonObject(emptyMap()), 3, 5)["current"].number())
    }

    @Test fun importedV20RowsOnlyChangeTheSelectedField() {
        for (key in listOf("disciplines","backgrounds")) {
            val rows=Json.parseToJsonElement("""[null,"archive",{"name":"Тень","value":"3","extra":42},
                {"future":1},{},["old"],{"value":{"points":3}}]""").jsonArray
            val doc=JsonObject(mapOf(key to rows))
            val renamed=editVampireRow(doc,key,2,name="Величие")
            val expected=rows.toMutableList()
            expected[2]=JsonObject(rows[2].jsonObject+("name" to JsonPrimitive("Величие")))
            assertEquals(JsonArray(expected),renamed)
            for(index in listOf(1,3)) assertFailsWith<IllegalArgumentException>{ editVampireRow(doc,key,index,points=2) }
            val unsupported=JsonObject(mapOf(key to JsonPrimitive("old")))
            assertFailsWith<IllegalArgumentException>{ editVampireRow(unsupported,key,0,name="Новая") }
        }
    }

    @Test fun unknownV20CountersAreNotPresentedAsEmpty() {
        for (raw in listOf("""{"max":"custom","current":1}""","""{"current":{"unknown":true}}""","""[12,20]""")) {
            assertNull(Json.parseToJsonElement("""{"blood_pool":$raw}""").jsonObject.vampireBloodPool())
        }
        assertEquals(JsonObject(emptyMap()),JsonObject(emptyMap()).vampireBloodPool())
        assertNull(JsonPrimitive(7).vampirePoints(5))
        assertEquals(7,JsonPrimitive(7).vampirePoints(10))
        assertNull(JsonObject(emptyMap()).vampirePoints(5))
        assertEquals(0,JsonNull.vampirePoints(5))
        val values=Json.parseToJsonElement("""{"disciplines":["legacy",{"name":"Тень","value":3},null,{"future":1}]}""").jsonObject
        assertEquals(listOf(1,2,4),(0..4).filter { values.vampireRankEntry("disciplines",it)!=null })
    }

    @Test fun unrecognizedV20HealthIsNeverResetOnClick() {
        val document=Json.parseToJsonElement("""{"health":["custom","lethal",null,{"severity":2},"","","","tail"]}""").jsonObject
        val totals=testVampire(document)
        assertFailsWith<IllegalArgumentException>{ totals.nextWound(document,0) }
        assertFailsWith<IllegalArgumentException>{ totals.nextWound(document,3) }
        val expected=document.getValue("health").jsonArray.toMutableList()
        expected[1]=JsonPrimitive("aggravated")
        assertEquals(JsonArray(expected),totals.nextWound(document,1))
        assertFailsWith<IllegalArgumentException>{ totals.nextWound(JsonObject(mapOf("health" to JsonPrimitive("old"))),1) }
    }

    @Test fun v20RenamingAndChangingRankKeepTheOtherFieldsAndAdditionalRows() {
        for (key in listOf("disciplines","backgrounds")) {
            val rows=JsonArray(List(6) { index -> buildJsonObject {
                put("name","Запись $index"); put("value",2); put("source","Из Vue $index")
            } })
            val renamed=editVampireRow(JsonObject(mapOf(key to rows)),key,2,name="Величие")
            val ranked=editVampireRow(JsonObject(mapOf(key to renamed)),key,2,points=4)
            assertEquals(6,ranked.size)
            assertEquals("Величие",ranked[2].jsonObject.text("name"))
            assertEquals("Из Vue 2",ranked[2].jsonObject.text("source"))
            assertEquals(4,ranked[2].jsonObject["value"].number())
            for (i in rows.indices) if (i!=2) assertEquals(rows[i],ranked[i])
        }
    }

    @Test fun redChecksUseTheSelectedSkillWithoutSendingClientTotals() {
        val values=Json.parseToJsonElement("""{"skills":[{"uid":"one","key":"science","rank":2},
            {"uid":"two","key":"science","rank":5}]}""").jsonObject
        val actor=RedPlay(values,RedCore(buildJsonObject {}),emptyMap())
        val req=redSkillRequest(actor,"science","Наука",actor.skills.last())
        val options=redRollOptions(req,1,2,-2,14)
        assertEquals("two",options.text("skillUid"))
        assertEquals("14",options.text("dv"))
        assertFalse("rank" in options || "total" in options)
        assertEquals("one",redSkillRequest(actor,"science","Наука").text("skillUid"))
        assertFalse("skillUid" in redSkillRequest(actor,"other","Знания"))
        assertFailsWith<IllegalArgumentException> { redSkillRequest(actor,"other","Знания",actor.skills.first()) }
        assertFailsWith<IllegalArgumentException> { redRollOptions(req,2,1,0,10) }
        assertFailsWith<IllegalArgumentException> { redRollOptions(req,0,2,0,201) }
    }

    @Test fun generatedRulesAndAllStartingKitsUseTheActualCoreCatalogue() {
        val root = Path.of("..").toAbsolutePath().normalize()
        val out = Files.createDirectories(root.resolve("rules/build/test-red"))
        val profiles = Path.of(requireNotNull(System.getProperty("creation.profiles")))
        val core = RedCore(WireJson.parseToJsonElement(Files.readString(profiles.resolve("red.json"))).jsonObject)
        val items = WireJson.parseToJsonElement(Files.readString(root.resolve("../internal/cyberpunkred/core.json")))
            .jsonObject.getValue("items").jsonArray.mapIndexed { i, raw ->
                val row = raw.jsonObject
                CatalogueItem(i + 1L, 1, row.text("name"), data = buildJsonObject {
                    put("red_key",row.text("key")); put("red_kind",row.text("kind"))
                    put("facts",row["facts"] ?: JsonObject(emptyMap()))
                })
            }
        assertEquals(10, core.roles.size)
        val products=items.filter { it.redShopProduct() && it.redKind!="cyberware" }
        val byKey=items.associateBy { it.redKey }
        val matrix=mutableListOf<JsonObject>()
        fun review(input:RedDraft) {
            val wallet=redBudget(input,byKey)
            val general=if(input.method=="complete") RedLine("ammo-arrow-basic",1000)
                else products.firstNotNullOf { if (!it.fashion) wallet.offer(it) else null }
            val clothing=if (wallet.fashion>0) products.firstNotNullOf {
                if (it.fashion) wallet.offer(it)?.takeIf { line -> line.pool=="fashion" } else null
            } else null
            val specialized=if(input.method=="streetrat")input else {
                val ranks=core.ranks(input)
                val minimum=core.minimums(input)
                val key=ranks.keys.first { core.skillPrice(it)==1 && ranks.getValue(it)-(minimum[it] ?: 0)>=2 }
                val next=input.copy(skills=ranks+(key to (ranks.getValue(key)-2)),nativeRank=5)
                core.addSpecialization(next,"language","Японский").let { draft ->
                    draft.copy(extraSkills=listOf(draft.extraSkills.single().copy(rank=1)))
                }
            }
            val draft=specialized.copy(step=6,cart=listOfNotNull(general,clothing),
                life=mapOf("culture" to "Север"),home="Порт",name="Пилот")
            val cash=redBudget(draft,byKey)
            assertTrue(cash.general<wallet.general)
            if (clothing!=null) assertTrue(cash.fashion<wallet.fashion)
            assertFailsWith<IllegalArgumentException> { core.assemble(draft,emptyList(),true) }
            val full=core.assemble(draft,items,false)
            val partial=core.assemble(draft.copy(name=""),items,true)
            for ((document,complete) in listOf(full to true,partial to false)) {
                val values=document.getValue("values").jsonObject
                assertEquals(complete,values.getValue("creation").jsonObject.getValue("complete").jsonPrimitive.boolean)
                assertEquals(cash.general,values.getValue("economy").jsonObject.getValue("cashEb").jsonPrimitive.double)
            }
            matrix+=buildJsonObject {
                put("draft",WireJson.encodeToJsonElement(draft))
                put("full",full)
                put("partial",partial)
            }
        }
        for (role in core.roles) {
            val key = role.text("key")
            val draft = RedDraft(role = key, name = "Тест", method = "streetrat", rolls = listOf(4),
                specializations = core.skills.associate { it.text("key") to "Практика" })
            assertEquals(role["tables"].arrayValue()[3].jsonObject["BODY"].number(), core.attributes(draft)["BODY"])
            val answers=role["life"].arrayValue().associate { pair ->
                val field=pair.jsonArray.first().jsonPrimitive.content
                field to ("П".repeat(999)+"🌃 $key · $field")
            }
            assertTrue(answers.isNotEmpty(),key)
            for (partial in listOf(false,true)) {
                val filled=core.assemble(draft.copy(roleLife=answers),items,partial)
                val path=filled.getValue("values").jsonObject.getValue("lifepath").jsonObject
                assertEquals(answers,path.getValue("roleSpecific").jsonObject.mapValues { it.value.jsonPrimitive.content })
            }
            review(draft)
            val generated = core.assemble(draft, items, false)
            Files.writeString(out.resolve("character-$key-streetrat.json"), generated.toString())
            val built = generated.getValue("values").jsonObject
            assertEquals(JsonPrimitive(true),built["creation"].objectValue()["complete"])
            assertTrue(built["inventory"].objectValue()["entries"].arrayValue().isNotEmpty(), key)
            assertEquals(500.0, built["economy"].objectValue().getValue("cashEb").jsonPrimitive.double)
            verifyRedPlay(key,generated,core,items,out)
            val runner = draft.method("edgerunner").copy(rolls = (1..10).toList())
            assertNull(core.validate(runner, 3))
            val full = draft.method("complete")
            assertEquals(62, core.attributes(full).values.sum())
            assertNotNull(core.validate(full,4))
            for (method in listOf(full, runner)) {
                val ranks = core.ranks(method).toMutableMap()
                var left = core.skillBudget - core.skillCost(ranks)
                for ((name, initial) in ranks.entries.sortedBy { core.byKey[it.key]?.get("costMultiplier").number(1) }) {
                    val multiplier = core.byKey[name]?.get("costMultiplier").number(1)
                    val increase = minOf(left / multiplier, core.maxSkill - initial)
                    ranks[name] = initial + increase
                    left -= increase * multiplier
                }
                val ready = method.copy(skills = ranks)
                assertEquals(0, left)
                assertNull(core.validate(ready, 4))
                review(ready)
                val document = core.assemble(ready, items, false)
                Files.writeString(out.resolve("character-$key-${method.method}.json"), document.toString())
            }
        }
        assertEquals(30,matrix.size)
        Files.writeString(out.resolve("finish-matrix.json"),JsonArray(matrix).toString())
    }

    private fun verifyRedPlay(role: String,source: JsonObject,core: RedCore,items: List<CatalogueItem>,out: Path) {
        val records = items.associateBy { it.redKey }
        var doc = source
        fun actor() = RedPlay(doc.getValue("values").jsonObject,core,records)
        if (role=="netrunner") {
            val check=redSkillRequest(actor(),"perception","Внимание")
            val luck=actor().values["luck"].objectValue()["current"].number()
            Files.writeString(out.resolve("skill-request.json"),redRollOptions(check,1,luck,0,null).toString())
        }
        fun apply(changes: List<SheetPatch>) { doc = applySheetPatches(doc,changes) }
        assertFailsWith<IllegalArgumentException> { actor().transaction(-501,"Лишнее") }
        val hat = records.getValue("clothing-asia-pop-hat")
        apply(actor().transaction(1000,"Задание"))
        apply(actor().acquire(hat,true))
        val id = actor().entries.last().text("uid")
        assertEquals(1400,actor().cash)
        apply(actor().adjust(id,2,true))
        assertEquals(2,actor().entries.last()["count"].number())
        assertEquals(JsonPrimitive(true),actor().entries.last()["equipped"])
        apply(actor().adjust(id,0,false))
        apply(actor().living(records.getValue("housing-cargo-container")))
        apply(actor().living(records.getValue("lifestyle-kibble")))
        assertEquals(1100,actor().monthly())
        apply(actor().transaction(-actor().monthly()!!,"Жильё и образ жизни"))
        assertEquals(300,actor().cash)
        assertEquals(2,actor().economy["ledger"].arrayValue().size)
        apply(actor().skill("science",null,0,"Астрономия"))
        assertFailsWith<IllegalArgumentException> { actor().skill("science",null,2," астрономия ") }
        val skill = actor().skills.last()
        assertFailsWith<IllegalArgumentException> { actor().advance(skill.text("uid"),false) }
        apply(actor().changeIp(1000))
        val cost = actor().cost(skill,false)
        apply(actor().advance(skill.text("uid"),false))
        assertEquals(1000-cost,actor().ip)
        assertEquals(1,actor().skills.last()["rank"].number())
        apply(actor().advance(actor().roles.first().text("uid"),true))
        assertEquals(700-cost,actor().ip)
        if (role=="solo") {
            val main = actor().roles.first().text("uid")
            apply(actor().assign(main,"initiative",5))
            assertFailsWith<IllegalArgumentException> { actor().assign(main,"damageDeflection",1) }
        }
        if (role=="netrunner") {
            val deck = actor().deck
            val program = deck.programs.first { it.text("key")=="program-armor" }
            val uid = program.text("entryUid")
            assertFailsWith<IllegalArgumentException> { actor().adjust(uid,0,false) }
            apply(deck.unload(program.text("uid")))
            apply(actor().deck.load(uid))
            val installed = actor().deck.programs.last().text("uid")
            apply(actor().deck.toggle())
            assertTrue(actor().deck.connected)
            val snapshot=doc
            fun board()=RedArchitecture(actor().deck)
            apply(board().add(DiscoveredRoom(name="Врата",stats=mapOf("dv" to 1)),records))
            val gate=requireNotNull(board().selected).text("uid")
            apply(board().add(DiscoveredRoom(NetRoom.File,"Запись",gate),records))
            val check=board().actions(gate).single()
            Files.writeString(out.resolve("net-board.json"),buildJsonObject {
                put("document",doc)
                put("check",check)
                put("target",gate)
            }.toString())
            doc=snapshot
            assertFailsWith<IllegalArgumentException> { actor().deck.unload(installed) }
            apply(actor().deck.activate(installed))
            assertEquals(1,actor().deck.remaining)
            apply(actor().deck.turn())
            apply(actor().deck.activate(installed))
            assertFailsWith<IllegalArgumentException> { actor().deck.activate(installed) }
            apply(actor().deck.toggle())
            assertFalse(actor().deck.connected)
        }
        if (role=="netrunner") {
            val neural = RedImplants(actor()).installed.first { it.text("key")=="cyberware-neural-link" }
            val parent = neural.text("uid")
            val addon = records.getValue("cyberware-chipware-socket")
            assertFailsWith<IllegalArgumentException> { RedImplants(actor()).remove(parent) }
            assertFailsWith<IllegalArgumentException> { RedImplants(actor()).add(addon,"other","") }
            apply(actor().transaction(1000,"Задание"))
            val prior = RedImplants(actor()).current
            apply(RedImplants(actor()).add(addon,parent,"") { 2 })
            val id = RedImplants(actor()).installed.last().text("uid")
            assertEquals(prior-4,RedImplants(actor()).current)
            assertEquals(800,actor().cash)
            apply(RedImplants(actor()).toggle(id,"disabled"))
            apply(RedImplants(actor()).remove(id))
            assertEquals(prior-4,RedImplants(actor()).current)
            assertEquals(800,actor().cash)
        }
        apply(actor().startRole(if (role=="media") "tech" else "media"))
        assertFailsWith<IllegalArgumentException> { actor().startRole("nomad") }
        assertEquals(640-cost,actor().ip)
        Files.writeString(out.resolve("played-$role.json"),doc.toString())
    }
}
