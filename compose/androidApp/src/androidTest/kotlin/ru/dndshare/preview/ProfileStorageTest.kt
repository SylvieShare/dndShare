package ru.dndshare.preview

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.data.*

/** Only synthetic identities, no network. Reopen the real SQLite file between cold starts. */
@RunWith(AndroidJUnit4::class)
class ProfileStorageTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private fun api(owner:Long)=Transport { path,method,_ ->
        val data="""{"values":{"name":"Герой $owner"}}"""
        check(method=="GET" || path=="/api/user/logout")
        when (path) {
            "/api/user/checkAuth" -> Response(200,"""{"auth":true,"user":{"id":$owner,"login":"user$owner"}}""")
            "/api/chars" -> Response(200,"""{"chars":[{"id":11,"uuid":"test-$owner","data":$data,"userId":$owner}]}""")
            "/api/char/test-$owner" -> Response(200,"""{"templateName":"DND5","data":$data,"version":1,"userId":$owner}""")
            "/api/user/logout" -> Response(204)
            else -> error(path)
        }
    }

    @Test fun offlineReopenAndOtherAccountCommit()=runBlocking {
        require(context.packageName=="ru.dndshare.preview.smoke")
        AndroidStorage(context).use { storage ->
            val client=Client(api(7101),storage)
            client.account.restore()
            val space=client.workspace(client.account.state.value)
            assertEquals(7101L,space.characters.list().chars.single().userId)
            assertEquals(7101L,space.characters.open("test-7101").sheet.userId)
        }
        AndroidStorage(context).use { first ->
            val offline=Client(Transport { _,_,_ -> Response(0) },first)
            offline.account.restore()
            assertTrue(offline.account.state.value.offline)
            val old=offline.workspace(offline.account.state.value)
            assertEquals(7101L,old.characters.cachedList()?.chars?.single()?.userId)
            assertEquals(7101L,old.characters.cached("test-7101")?.sheet?.userId)
            AndroidStorage(context).use { second ->
                val client=Client(api(7202),second)
                client.account.restore()
                val next=client.workspace(client.account.state.value)
                assertNull(next.characters.cachedList())
                assertNull(next.characters.cached("test-7101"))
                next.characters.list()
                val failure=runCatching { old.characters.cachedList() }.exceptionOrNull()
                assertTrue(failure is CancellationException)
                assertNull(offline.account.state.value.user)
                assertNull(first.read("account:7101:chars"))
                assertNull(first.read("account:7101:sheet:test-7101"))
                assertEquals(7202L,next.characters.cachedList()?.chars?.single()?.userId)
                client.account.logout()
                assertNull(first.read("profile"))
                assertNull(first.read("account:7202:chars"))
            }
        }
    }
}
