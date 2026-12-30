package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

@OptIn(ExperimentalCoroutinesApi::class)
class ReconnectScheduleTest {
    @Test fun initialWorkBacksOffAndFurtherEditsCannotResetTheTimer()=runTest {
        val schedule=ReconnectSchedule()
        val checks=mutableListOf<Long>()
        val task=backgroundScope.launch { schedule.run(true,{true}) { checks+=currentTime } }
        repeat(40) {
            advanceTimeBy(4000)
            schedule.queued()
        }
        runCurrent()
        assertEquals(listOf(5000L,15000L,35000L,75000L,135000L),checks)
        task.cancelAndJoin()
        advanceTimeBy(70000)
        assertEquals(5,checks.size)
    }

    @Test fun idleSessionWakesOnItsFirstPersistedEditAndReopensWithTheSameIndex()=runTest {
        val db=Memory()
        val base=CharacterSheet("DND5",7,buildJsonObject {
            put("values",buildJsonObject { put("name","Лира") })
        },1)
        val before=login(Transport { path,_,_->if(path.endsWith("checkAuth")) alice
            else Response(200,WireJson.encodeToString(base)) },db).second.characters.open("hero")
        val calls=mutableListOf<String>()
        val api=Transport { path,_,_-> calls+=path;Response(0) }
        val (client,local)=login(api,db)
        val checks=mutableListOf<Long>()
        val first=backgroundScope.launch { local.offlineChecks(client.account.state.value) { checks+=currentTime } }
        advanceTimeBy(61000)
        assertEquals(listOf(60000L),checks)
        val draft=local.characters.edit("hero",before,listOf(
            SheetPatch(path=sheetPath("values","name"),value=JsonPrimitive("Астра"))))
        assertTrue(draft.pending)
        advanceTimeBy(5001)
        assertEquals(listOf(60000L,66000L),checks)
        first.cancelAndJoin()
        val (next,restored)=login(api,db)
        val launched=currentTime
        backgroundScope.launch { restored.offlineChecks(next.account.state.value) { checks+=currentTime } }
        advanceTimeBy(5001)
        assertEquals(launched+5000,checks.last())
        assertEquals(listOf("/api/user/checkAuth","/api/user/checkAuth"),calls)
        assertEquals(draft,restored.characters.cached("hero"))
    }

    @Test fun noFastProbesForGuestsOtherOwnersOrHttpFailures()=runTest {
        for (status in listOf(0,408,429,503)) {
            val db=Memory()
            login(Transport { _,_,_->alice },db)
            db.rows["account:9:pending"]="[\"hero\"]"
            if(status!=0) db.rows["account:7:pending"]="[\"sheet\"]"
            val (client,space)=login(Transport { _,_,_->Response(status) },db)
            val state=client.account.state.value
            assertTrue(state.offline)
            assertEquals(status==0,state.connectionLost)
            var checks=0
            val task=backgroundScope.launch { space.offlineChecks(state) { checks++ } }
            advanceTimeBy(59999)
            assertEquals(0,checks)
            advanceTimeBy(2)
            assertEquals(1,checks)
            task.cancelAndJoin()
        }
        val guest=Memory().apply { rows["guest:pending"]="[\"hero\"]" }
        val (client,space)=login(Transport { _,_,_->Response(0) },guest)
        backgroundScope.launch { space.offlineChecks(client.account.state.value) { fail("unexpected guest check") } }
        advanceTimeBy(59999)
    }

    @Test fun corruptIndexDoesNotDisableNormalSessionChecks()=runTest {
        var count=0
        backgroundScope.launch { ReconnectSchedule().run(true,{error("index missing")}) { count++ } }
        advanceTimeBy(60001)
        assertEquals(1,count)
    }
}
