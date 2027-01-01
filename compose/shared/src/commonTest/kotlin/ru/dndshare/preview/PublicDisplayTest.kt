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

    @Test fun everyManualRedConditionHasAPublicSymbol() {
        for (key in ru.dndshare.client.red.redConditions.keys) assertNotNull(redCombatIcon(key))
        assertEquals(redCombatIcon("fire2"),redCombatIcon("fire"))
        assertNull(redCombatIcon("drug-secret"))
    }

    @Test fun queueReservesSpaceOnlyForOverflowAndRespectsScale() {
        for ((width,height) in listOf(320 to 640,390 to 915,720 to 840,900 to 450,1366 to 768,1920 to 1080)) {
            for (scale in listOf(.75f,1f,1.25f)) {
                val base = publicCombatFrame(width.toFloat(),height.toFloat(),scale,0)
                val full = publicCombatFrame(width.toFloat(),height.toFloat(),scale,base.slots)
                assertEquals(base,full)
                val crowded = publicCombatFrame(width.toFloat(),height.toFloat(),scale,base.slots+1)
                assertTrue(crowded.slots in 1..base.slots)
                assertTrue(crowded.slots*(crowded.card+crowded.gap)-crowded.gap+38 <= crowded.width)
                assertTrue(crowded.spot <= crowded.width && crowded.graves >= 1)
                assertTrue(crowded.width*crowded.scale <= width && crowded.height*crowded.scale <= height)
            }
        }
        val wide = publicCombatFrame(1920f,1080f,1f,25)
        assertEquals(12,wide.slots)
        assertEquals(7,wide.graves)
    }

    @Test fun iconsAcceptFlatVectorGeometryOnly() {
        val icon = assertNotNull(displayGlyph("""<svg viewBox="0 0 24 24" fill="none" stroke="currentColor">
            <path d="M12 2v20"/><circle cx="4" cy="5" r="2" fill="currentColor"/></svg>"""))
        assertEquals(2,icon.shapes.size)
        assertFalse(icon.shapes.first().fill)
        assertTrue(icon.shapes.last().fill)
        assertEquals(1f,icon.shapes.first().stroke)
        for (invalid in listOf("<script/>","<image href='file:///abc'/>","<path d='M1 2' onclick='call()'/>",
            "<path d='M1 NaN'/>","<path d='M999999999 3'/>","<g><path d='M1 3'/></g>","<path d='M1 1'/>".repeat(140)))
            assertNull(displayGlyph("<svg>$invalid</svg>"))
    }

    @Test fun activeTurnAndHiddenFields() {
        val turns = publicTurns(combat,blank)
        assertEquals(player,turns.current)
        assertEquals(listOf("c","a"),turns.next.map { it.text("uid") })
        assertTrue(turns.retired.isEmpty())
        assertNull(publicHealth(player,blank))
        val words = buildJsonObject { put("showHealth",true);put("showGraveyard",true) }
        assertEquals("Без сознания",publicHealth(player,words)?.label)
        assertEquals(1,publicTurns(combat,words).retired.size)
        assertEquals("0 / 15 HP",publicHealth(player,JsonObject(words+("healthDisplay" to JsonPrimitive("numbers"))))?.label)
        val down = Json.parseToJsonElement("""{"health":{"kind":"down","label":"Без сознания","current":0,"maximum":15}}""").jsonObject
        assertNull(publicHealth(down,blank))
        assertEquals(PublicHealth("Без сознания",PublicHealthKind.Down,"Нет хитов"),publicHealth(down,words))
        assertEquals(.55f,publicHealth(down,words)?.portraitAlpha)
        val wounded = Json.parseToJsonElement("""{"health":{"kind":"wounded","label":"Ранен"}}""").jsonObject
        assertEquals(PublicHealth("Ранен",PublicHealthKind.Wounded),publicHealth(wounded,words))
        assertEquals(1f,publicHealth(wounded,words)?.portraitAlpha)
        assertNull(publicTurns(blank,words).current)
    }
    @Test fun publicHealthKeepsASevereWoundDistinctFromZeroHitPoints() {
        val critical = buildJsonObject { put("health",buildJsonObject {
            put("kind","critical"); put("label","При смерти"); put("current",7); put("maximum",28)
        }) }
        val down = buildJsonObject { put("health",buildJsonObject {
            put("kind","down"); put("label","При смерти"); put("current",0); put("maximum",28)
        }) }
        val words = buildJsonObject { put("showHealth",true); put("healthDisplay","words") }
        val numbers = JsonObject(words+("healthDisplay" to JsonPrimitive("numbers")))
        assertEquals(PublicHealth("Тяжело ранен",PublicHealthKind.Critical,"Тяж. ранен"),publicHealth(critical,words))
        assertEquals(PublicHealth("7 / 28 HP",PublicHealthKind.Critical),publicHealth(critical,numbers))
        assertEquals(1f,publicHealth(critical,numbers)?.portraitAlpha)
        assertEquals(PublicHealth("При смерти",PublicHealthKind.Down,"Нет хитов"),publicHealth(down,words))
        assertEquals(PublicHealth("0 / 28 HP",PublicHealthKind.Down),publicHealth(down,numbers))
        assertEquals(.55f,publicHealth(down,numbers)?.portraitAlpha)
        assertNull(publicHealth(critical,blank))
        assertNull(publicHealth(down,blank))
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
