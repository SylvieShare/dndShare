package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.sessions.*

class ConversationTest {
    private fun message(id:Int,from:String,to:String,type:String="chat_message")=buildJsonObject {
        put("id",id)
        put("type",type)
        putJsonObject("data") {
            put("senderCharUuid",from)
            put("recipientCharUuid",to)
            put("message","Строка $id")
        }
    }

    @Test fun inboxGroupsOnlyMessagesAndKeepsTheLatestPerSender() {
        val a=message(4,"a","me")
        val b=message(6,"b","me")
        val game=message(5,"a","me","rps_challenge")
        val next=message(7,"a","me")
        assertEquals(listOf(listOf(next,a),listOf(b),listOf(game)),inboxThreads(listOf(a,b,game,next),"me"))
    }

    @Test fun overlappingHistoryPagesExcludeUnrelatedPeopleAndKeepBothDirections() {
        val a=message(4,"a","me")
        val b=message(5,"me","a")
        val game=message(8,"me","a","rps_challenge")
        val rows=listOf(a,b,message(6,"b","me"),message(7,"me","b"),game,a,message(9,"a","me","item_transfer"))
        assertEquals(listOf(game,b,a),chatHistory(rows,"me","a"))
    }

    @Test fun draftsAreSeparatePerPeerAndPerOwner() {
        val first=ChatDrafts()
        first["a"]="Текст\nсо строками"
        first["b"]="б".repeat(2200)
        assertEquals(2000,first["b"].length)
        assertEquals("",ChatDrafts()["a"])
        first["b"]=""
        assertEquals("Текст\nсо строками",first["a"])
    }
}
