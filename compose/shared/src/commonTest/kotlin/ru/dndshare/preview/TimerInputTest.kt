package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.data.BoardPoint
import ru.dndshare.preview.sessions.*

class TimerInputTest {
    @Test fun durationAndPresetsMatchCreateLimits() {
        val form=TimerInput("Стража",broadcast=true)
        assertEquals(300,form.duration)
        for (minutes in listOf(1,5,10,30)) {
            val next=form.copy(seconds="59").preset(minutes)
            assertEquals(minutes*60,next.duration)
            assertTrue(next.broadcast)
            assertFalse(next.submitted().broadcast)
            assertEquals("",next.submitted().name)
            assertEquals(next.duration,next.submitted().duration)
        }
        fun time(m:String,s:String)=form.copy(minutes=m,seconds=s).duration
        assertEquals(5,time("","05"))
        assertEquals(119,time("1","59"))
        assertEquals(86400,time("1440",""))
        for ((m,s) in listOf("0" to "4","5" to "60","1440" to "1","-1" to "3","99999999999" to "0"))
            assertNull(time(m,s))
    }

    @Test fun publicDisplayRequiresExplicitConsentAndBoundsClockSkew() {
        val snapshot=TimerSnapshot(Json.parseToJsonElement("""{"serverTime":8600,"timers":[
            {"id":1,"broadcast":true,"changedAt":10000,"endsAt":70000,"remainingMs":61400},
            {"id":2,"broadcast":false},{"id":3},{"id":4,"broadcast":"true"}]}""").jsonObject)
        val public=snapshot.broadcast.single()
        assertEquals(JsonPrimitive(1),public["id"])
        assertEquals(60000L,timerLeft(public,snapshot.server,0))
        assertEquals(0L,timerLeft(public,snapshot.server,61000))
        assertEquals(45000L,timerLeft(public,24000,1000))
    }

    @Test fun restoredAndDraggedTimersRespectTheMeasuredHeader(){
        assertEquals(BoardPoint(154f,184f),BoardPoint(300f,70f).inFrame(390f,915f,226f,58f,174f))
        assertEquals(BoardPoint(10f,208f),BoardPoint(-10f,800f).inFrame(915f,390f,306f,172f,120f))
    }
}
