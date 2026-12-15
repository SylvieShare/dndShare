package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class RedModifiersTest {
    @Test fun limitedAndConditionalAdjustmentsAreNotAppliedTwice() {
        val values = WireJson.parseToJsonElement("""{
          "stats":{"BODY":6,"WILL":5,"EMP":8,"MOVE":4,"REF":7,"DEX":6},"humanity":{"current":38},
          "health":{"current":30,"conditions":[{"key":"effect","bonuses":[{"target":"stat:WILL","value":2}]}]},
          "inventory":{"entries":[{"uid":"a","key":"armor","equipped":true},{"uid":"b","key":"armor","equipped":true}]},
          "cyberware":{"installations":[{"uid":"c","key":"cyberware-implanted-linear-frame-sigma","disabled":true}]}
        }""").jsonObject
        val armor = CatalogueItem(1,1,"Куртка",data=WireJson.parseToJsonElement("""{
            "red_kind":"armor","red_key":"armor","facts":{"penalty":-2,"bonuses":[
                {"target":"stat:REF","value":1},{"target":"stat:MOVE","value":2,"conditional":true}
            ]}
        }""").jsonObject)
        val items=mapOf("armor" to armor)
        val core=RedCore(JsonObject(emptyMap()))
        val actor=RedPlay(values,core,items)
        val mods=actor.testedModifiers()
        assertEquals(6,mods.score("REF"))
        assertEquals(4,mods.score("DEX"))
        assertEquals(3,mods.score("EMP"))
        assertEquals(2,mods.score("MOVE"))
        assertEquals(6,mods.score("BODY"))
        assertEquals(60,mods.maximum)
        val patched=applySheetPatches(JsonObject(mapOf("values" to values)),actor.bonus("a","stat:MOVE",false))
        val next=RedPlay(patched.getValue("values").jsonObject,core,items)
        assertEquals(4,next.testedModifiers().score("MOVE"))
        assertFailsWith<IllegalArgumentException> { actor.bonus("a","stat:WILL",false) }
    }
}
