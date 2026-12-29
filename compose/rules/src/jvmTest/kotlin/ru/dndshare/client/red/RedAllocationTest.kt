package ru.dndshare.client.red

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RedAllocationTest {
    private fun sheet(type:String,rank:Int,choices:JsonObject)=RedAllocation.sheet(buildJsonObject {
        put("key",type);put("rank",rank);put("choices",choices)
    })

    @Test fun allSpecialtyRangesMatchTheAllowedOperationsAtEachRank() {
        for (type in listOf("solo","tech","medtech")) for (rank in 1..10) {
            val empty=buildJsonObject {}
            val start=sheet(type,rank,empty)
            assertEquals(if(type=="tech")2*rank else rank,start.budget)
            for ((key,cost) in start.costs) {
                val limit=when {
                    key=="fumbleRecovery" -> if(rank>=4)1 else 0
                    type=="medtech" -> minOf(5,rank)
                    else -> rank/cost
                }
                assertEquals(0..limit,start.range(key))
                val full=sheet(type,rank,start.change(key,limit))
                assertEquals(start.budget-limit*cost,full.remaining)
                for (field in start.costs.keys) for (value in 0..11) {
                    assertEquals(value in full.range(field),runCatching { full.change(field,value) }.isSuccess,
                        "$type $rank $key $field $value")
                }
                if (rank==4) {
                    val wizard=RedAllocation.draft(type,full.change(key,limit))
                    assertEquals(full.remaining,wizard.remaining)
                    assertEquals(full.range(key),wizard.range(key))
                }
            }
        }
    }

    @Test fun recipesAreOnlyShortenedByTheWizard() {
        val choices=Json.parseToJsonElement("""{"pharmaceuticals":2,"knownRecipes":["b","a"],"extra":7}""").jsonObject
        val sheet=sheet("medtech",4,choices)
        assertEquals(2..4,sheet.range("pharmaceuticals"))
        assertFailsWith<IllegalArgumentException>{sheet.change("pharmaceuticals",1)}
        assertEquals(7,sheet.change("surgery",1)["extra"].number())
        val wizard=RedAllocation.draft("medtech",choices)
        assertEquals(0..4,wizard.range("pharmaceuticals"))
        assertEquals(listOf(JsonPrimitive("b")),wizard.change("pharmaceuticals",1)["knownRecipes"].arrayValue())
    }

    @Test fun commandDifficultyAndLuckRespectRoleRules() {
        fun action(kind:String,role:String="")=buildJsonObject { put("kind",kind);put("roleKey",role) }
        for (kind in listOf("check","initiative","medicine")) assertTrue(action(kind).redOptionalDifficulty())
        for (kind in listOf("manufacture-medicine","injury","net-threat","death","damage")) assertFalse(action(kind).redOptionalDifficulty())
        for (type in listOf("lawman","media")) assertFalse(action("role",type).redOptionalDifficulty())
        assertTrue(action("role","rockerboy").redOptionalDifficulty())
        assertFalse(action("check").set("dv" to JsonPrimitive(13)).redOptionalDifficulty())
        for (n in listOf(-100,100)) assertEquals(n,redRollOptions(action("medicine"),0,2,n,13)["modifier"].number())
    }
}
