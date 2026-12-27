package ru.dndshare.preview

import ru.dndshare.data.presentationAsset

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.sessions.*

class PublicDisplayTest {
    private val player = Json.parseToJsonElement("""{"uid":"b","health":{"current":0,"maximum":15,"label":"Без сознания"}}""").jsonObject
    private val combat = buildJsonObject {
        put("active",true);put("currentUid","b")
        put("combatants",buildJsonArray {
            add(buildJsonObject { put("uid","a") })
            add(player)
            add(buildJsonObject { put("uid","c") })
        })
        put("graveyard",buildJsonArray { add(buildJsonObject { put("count",2) }) })
    }
    private val blank = JsonObject(emptyMap())
    @Test fun queueFollowsPublicOrderAndSurpriseEndsWithRoundZero() {
        val actor = buildJsonObject {
            put("uid","a"); put("surprised",true)
            put("states",buildJsonArray { add(buildJsonObject { put("name","Ярость") }) })
        }
        assertEquals(listOf("Врасплох","Ярость"),publicConditions(actor,0).map { it.text("name") })
        assertEquals(listOf("Ярость"),publicConditions(actor,1).map { it.text("name") })
        val swapped = JsonObject(combat + ("combatants" to JsonArray(listOf(player,actor))))
        val turns = publicTurns(swapped,blank)
        assertEquals("b",turns.current?.text("uid"))
        assertEquals(listOf(actor),turns.next)
    }

    @Test fun activeTurnAndHiddenFields() {
        val turns = publicTurns(combat,blank)
        assertEquals(player,turns.current)
        assertEquals(listOf("c","a"),turns.next.map { it.text("uid") })
        assertTrue(turns.retired.isEmpty())
        assertNull(publicHealth(player,blank))
        val words = buildJsonObject { put("showHealth",true);put("showGraveyard",true) }
        assertEquals("Без сознания",publicHealth(player,words))
        assertEquals(1,publicTurns(combat,words).retired.size)
        assertEquals("0 / 15 HP",publicHealth(player,JsonObject(words+("healthDisplay" to JsonPrimitive("numbers")))))
        assertNull(publicTurns(blank,words).current)
    }
    @Test fun clockUsesServerOffsetAndDoesNotAdvanceWhilePaused() {
        val timer = buildJsonObject { put("endsAt",10000L);put("remainingMs",8000L) }
        assertEquals(5000L,timerLeft(timer,4000L,1000L))
        assertEquals(0L,timerLeft(timer,4000L,10000L))
        assertEquals(8000L,timerLeft(JsonObject(timer+("paused" to JsonPrimitive(true))),4000L,11000L))
        assertEquals("00:01",timerCaption(1))
        assertEquals("01:00:01",timerCaption(3600001L))
        assertEquals("168:00:00",timerCaption(604800000L))
    }
    @Test fun displayMediaRejectsUnexpectedOrigins() {
        assertNull(presentationAsset("file:///data/local/test.mp4"))
        assertNull(presentationAsset("https://storage.yandexcloud.net.example/dndshare/private"))
        assertNull(presentationAsset("https://dndshare.ru/api/admin-panel/stats"))
        assertNotNull(presentationAsset("https://storage.yandexcloud.net/dndshare/images/video.mp4"))
    }
}
