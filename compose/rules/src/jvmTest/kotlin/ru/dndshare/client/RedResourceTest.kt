package ru.dndshare.client

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class RedResourceTest {
    private val source=Json.parseToJsonElement("""{"values":{"stats":{"BODY":5,"WILL":5,"EMP":6,"LUCK":7},
        "health":{"current":35,"stabilized":true},"humanity":{"current":60},"luck":{"current":5},
        "cyberware":{"installations":[{"key":"sample"}]}}}""").jsonObject
    private val items=mapOf("sample" to CatalogueItem(1,1,"Модуль",data=Json.parseToJsonElement(
        """{"facts":{"humanity":2,"cyberCategory":"borgware"}}""").jsonObject))
    private fun actor(values:JsonObject)=testRedHealth(RedPlay(values,RedCore(buildJsonObject {}),items))

    @Test fun enforceOnlyAtExplicitSaveAndPreserveNeighbourFields() {
        val (health,humanity,luck)=actor(source["values"].objectValue()).resources()
        assertEquals(35,health.range.last)
        assertEquals(56,humanity.range.last)
        assertEquals(60,humanity.current)
        assertEquals(7,luck.range.last)
        assertFailsWith<IllegalArgumentException> { health.edit(36) }
        assertFailsWith<IllegalArgumentException> { humanity.edit(57) }
        assertFailsWith<IllegalArgumentException> { luck.edit(-1) }
        val next=applySheetPatches(source,listOf(health.edit(17),humanity.edit(-1),luck.edit(7)))
        val values=next["values"].objectValue()
        assertEquals(JsonPrimitive(true),values["health"].objectValue()["stabilized"])
        assertEquals(7,values["luck"].objectValue()["current"].number())
        assertEquals("−2 к действиям",actor(values).resources()[0].notice)
        assertTrue(actor(values).resources()[1].notice.contains("Киберпсихоз"))
        assertEquals(0,actor(values).stats.score("EMP"))
    }

    @Test fun compareOddHealthAndHumanityBoundaries() {
        val rows=buildJsonArray {
            for ((hp,hum) in listOf(0 to -1,1 to 0,17 to 19,18 to 33,34 to 56,35 to 60)) {
                val next=applySheetPatches(source,listOf(
                    SheetPatch(path=sheetPath("values","health","current"),value=JsonPrimitive(hp)),
                    SheetPatch(path=sheetPath("values","humanity","current"),value=JsonPrimitive(hum))))
                val actor=actor(next["values"].objectValue())
                val (life,mind)=actor.resources()
                add(buildJsonObject {
                    put("hp",hp);put("humanity",hum);put("maximum",life.range.last)
                    put("state",actor.stats.wound);put("cap",mind.range.last)
                    put("empathy",actor.stats.score("EMP"));put("below",mind.notice.isNotEmpty())
                })
            }
        }
        val dir=Path.of("build/test-red")
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("resources.json"),rows.toString())
        ru.dndshare.testing.verifyRules("red-resources", rows)
    }
}
