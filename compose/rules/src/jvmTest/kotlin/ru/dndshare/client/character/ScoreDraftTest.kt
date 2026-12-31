package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*

class ScoreDraftTest {
    @Test fun exportForVueComparison() {
        val values=buildJsonObject {
            put("points",buildJsonObject {
                for ((i,group) in vtmPointGroups.withIndex()) for ((id,label) in group.second)
                    put(id,buildJsonObject { put("label",label);put("limit",if (i==7) 10 else 5) })
            })
            for (id in listOf("disciplines","backgrounds")) put(id,editVampireRow(JsonObject(emptyMap()),id,4,"Тень",5))
            put("xp",buildJsonArray {
                for (raw in listOf("15","""{"base":60,"bonuses":[-4,{"name":"Тень","value":2}]}""")) {
                    val draft=ScoreDraft.read(Json.parseToJsonElement(raw))!!
                    for (state in listOf(draft,draft.add().adjust(draft.rows.size){edit(amount="-7")}))
                        add(buildJsonObject { put("data",state.save());put("total",state.total!!) })
                }
            })
        }
        val file=java.nio.file.Path.of("build/test-vampire/client.json")
        java.nio.file.Files.createDirectories(file.parent)
        java.nio.file.Files.writeString(file,values.toString())
        ru.dndshare.testing.verifyRules("vampire", values)
    }

    @Test fun baseAndBonusesRoundTripWithAllSources() {
        val raw=Json.parseToJsonElement("""{"base":21,"from":"chapter","bonuses":[
            {"title":"Пир","value":-4,"uid":"a"},3,{"value":6,"readonly":true,"source_label":"Глава"}
        ]}""").jsonObject
        val score=ScoreDraft.read(raw)!!
        assertEquals(26L,score.total)
        assertEquals(raw,score.save())
        assertFailsWith<IllegalArgumentException> { score.remove(2) }
        assertFailsWith<IllegalArgumentException> { score.adjust(2) { edit(amount="1000") } }
        val next=score.base("32").adjust(0){edit("Пир 2","-1")}.add().adjust(3){edit("Волки","4")}
        assertEquals(44L,next.total)
        val wire=next.save()
        val rows=wire["bonuses"]!!.jsonArray
        assertEquals("Пир 2",rows[0].jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive("a"),rows[0].jsonObject["uid"])
        assertEquals(raw["bonuses"]!!.jsonArray[2],rows[2])
        assertEquals(JsonPrimitive(3),rows[1])
        assertEquals(raw["from"],wire["from"])
        assertEquals(41L,ScoreDraft.read(wire)!!.remove(1).total)
    }

    @Test fun legacySourceKeysAreNotEditableEvenWithoutReadonlyFlag() {
        val raw=Json.parseToJsonElement("""{"base":12,"bonuses":[
          {"title":"От класса","source":{"sourceId":"abilities:abilities_class","itemId":7},"value":2},
          {"name":"Вручную","value":-1},{"value":4,"source":{"sourceId":13}},
          {"value":1,"source":{"sourceId":""}}
        ]}""").jsonObject
        val draft=assertNotNull(ScoreDraft.read(raw))
        assertEquals(listOf(true,false,true,false),draft.rows.map { it.locked })
        assertFailsWith<IllegalArgumentException> { draft.remove(0) }
        assertFailsWith<IllegalArgumentException> { draft.adjust(0) { edit(amount="20") } }
        val saved=draft.adjust(1) { edit(amount="3") }.save()
        assertEquals(raw["bonuses"]!!.jsonArray.first(),saved["bonuses"]!!.jsonArray.first())
    }

    @Test fun scalarCanBeEditedWithoutHundredsOfTaps() {
        assertEquals(0L,ScoreDraft.read(null)!!.total)
        val score=ScoreDraft.read(JsonPrimitive(345))!!
        assertEquals(345L,score.total)
        assertEquals(2147483650L,score.base("2147483647").add().adjust(0){edit(amount="3")}.total)
        assertNull(score.base("2147483648").total)
        assertNull(score.add().adjust(0){edit(amount="-")}.total)
        assertFailsWith<IllegalArgumentException> { score.base("").save() }
    }

    @Test fun unknownValuesNeverBecomeZero() {
        for (invalid in listOf("""{"base":"?"}""","""{"bonuses":2}""","[]","""{"bonuses":[{"value":{}}]}"""))
            assertNull(ScoreDraft.read(Json.parseToJsonElement(invalid)))
    }
}
