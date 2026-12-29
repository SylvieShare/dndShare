package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class SharedSheetAccessTest {
    private val db=Memory()
    private val reads=mutableListOf<String>()
    private var result=Response(200,"""{"version":4}""")

    private suspend fun repo(signedIn:Boolean=true)=login(Transport { path,method,_ ->
        assertEquals("GET",method)
        when(path) {
            "/api/user/checkAuth" -> if(signedIn) alice else Response(200,"""{"auth":false}""")
            "/api/char/public/version" -> {reads+=path;result}
            else -> error(path)
        }
    },db)

    @Test fun noDuplicateFetchAtOpenAndPollingStopsWithThePage()=runTest {
        val repo=repo().second.characters
        val watch=launch { repo.awaitSharedChange("public",4,false) }
        advanceTimeBy(30000)
        assertTrue(reads.isEmpty())
        runCurrent()
        assertEquals(1,reads.size)
        assertTrue(watch.isActive)
        watch.cancelAndJoin()
        advanceTimeBy(60000)
        assertEquals(1,reads.size)
        assertFalse(db.rows.keys.any { it.contains("sheet:public") })
    }

    @Test fun resumedSheetChecksImmediatelyAndRecoversAfterTemporaryFailure()=runTest {
        val repo=repo().second.characters
        result=Response(503)
        val watch=launch { repo.awaitSharedChange("public",4,true) }
        runCurrent()
        assertEquals(1,reads.size)
        result=Response(200,"""{"version":5}""")
        advanceTimeBy(30000)
        runCurrent()
        assertTrue(watch.isCompleted)
        assertEquals(2,reads.size)
    }

    @Test fun revokedLinkDoesNotSignOutTheReader()=runTest {
        val (client,space)=repo()
        for (status in listOf(401,403,404)) {
            result=Response(status)
            val error=assertFailsWith<Problem>{space.characters.awaitSharedChange("public",4,true)}
            assertEquals(if(status==401)403 else status,error.status)
            assertEquals(7L,client.account.state.value.user?.id)
        }
        assertEquals(3,reads.size)
    }

    @Test fun guestDenialEndsTheWatchWithoutRetrying()=runTest {
        val repo=repo(false).second.characters
        result=Response(401)
        assertEquals(401,assertFailsWith<Problem>{repo.awaitSharedChange("public",4,true)}.status)
        assertEquals(1,reads.size)
    }
}
