package ru.dndshare.preview

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.dndshare.data.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlinx.serialization.json.*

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

    @Test fun catalogueRetriesReuseTheSQLiteDraftAfterReopen()=runBlocking {
        require(context.packageName=="ru.dndshare.preview.smoke")
        val owner=7255L
        val routes=mutableListOf<String>()
        val transport=Transport { path,method,body ->
            if (path.startsWith("/api/handbook/creations/")) {
                assertEquals("PUT",method)
                routes+=path
                when {
                    routes.size<=2 -> Response(0)
                    path.endsWith("/items") -> Response(200,"""{"id":85}""")
                    else -> Response(200,"""{"id":90,"typeId":1,"userId":7255,"value":"Language"}""")
                }
            } else api(owner).exchange(path,method,body)
        }
        repeat(2) { attempt ->
            AndroidStorage(context).use { storage ->
                val client=Client(transport,storage)
                client.account.restore()
                val space=client.workspace(client.account.state.value)
                val word=space.formDrafts.word(1,1,null)
                val item=space.formDrafts.item(1,8,null)
                val savedWord=word.open(WireJson.encodeToJsonElement(WordForm("")).jsonObject)
                val savedItem=item.open(WireJson.encodeToJsonElement(ItemForm()).jsonObject)
                val entry=ItemForm("Origin")
                val label=WordForm("Language")
                if (attempt==1) {
                    assertEquals(label,WireJson.decodeFromJsonElement<WordForm>(requireNotNull(savedWord)))
                    assertEquals(entry,WireJson.decodeFromJsonElement<ItemForm>(requireNotNull(savedItem)))
                }
                val record=CatalogueSubmission(GameContext(sourceId=1,sourceVersionId=1),ItemType(8,"Расы"),null,entry,emptyMap(),item)
                val term=WordSubmission(1,null,label,word)
                if (attempt==0) {
                    assertEquals(0,(runCatching { record.submit(space.catalogueEdits) }.exceptionOrNull() as Problem).status)
                    assertEquals(0,(runCatching { term.submit(space.catalogueEdits) }.exceptionOrNull() as Problem).status)
                } else {
                    assertEquals(85L,record.submit(space.catalogueEdits))
                    assertEquals(90L,term.submit(space.catalogueEdits).id)
                    item.finish()
                    word.finish()
                }
            }
        }
        assertEquals(4,routes.size)
        assertEquals(routes.take(2),routes.drop(2))
        assertNotEquals(routes[0].substringBeforeLast('/'),routes[1].substringBefore("/suggest"))
    }

    @Test fun expiredLoginReopensOnlyPendingWorkInTheOwnersSQLitePartition()=runBlocking {
        require(context.packageName=="ru.dndshare.preview.smoke")
        val owner=7256L
        val id="test-$owner"
        val prefix="account:$owner:"
        val changes=listOf(SheetPatch(path=sheetPath("values","name"),value=JsonPrimitive("Черновик")))
        var expired=false
        var sent=""
        val api=Transport { path,method,body ->
            when {
                path.endsWith("checkAuth") && expired -> Response(200,"""{"auth":false}""")
                method=="PATCH" && sent.isEmpty() -> {
                    sent=requireNotNull(body)
                    expired=true
                    Response(401)
                }
                method=="PATCH" -> {
                    assertEquals(sent,body)
                    val key=WireJson.parseToJsonElement(sent).jsonObject.text("mutationId")
                    Response(200,WireJson.encodeToString(SheetChange(1,2,key,changes)))
                }
                else -> this@ProfileStorageTest.api(owner).exchange(path,method,body)
            }
        }
        AndroidStorage(context).use { storage ->
            val client=Client(api,storage)
            client.account.restore()
            val repo=client.workspace(client.account.state.value).characters
            repo.list()
            val draft="z".repeat(300000)
            assertTrue(storage.replace(prefix+"wizard:2",null,draft))
            repo.edit(id,repo.open(id),changes)
            assertEquals(401,(runCatching { repo.flush(id) }.exceptionOrNull() as Problem).status)
            assertNull(client.account.state.value.user)
            assertNull(storage.read(prefix+"chars"))
            assertNull(storage.read(prefix+"wizard:2"))
            assertNull(storage.read(prefix+"sheet:$id"))
            val encrypted = requireNotNull(storage.read("sealed-work:v1:$owner"))
            assertFalse(encrypted.contains("Черновик"))
            assertTrue(runCatching { storage.draftVault.recover("sealed-work:v1:7257",encrypted) }.isFailure)
            assertFalse(requireNotNull(storage.read("sealed-work:v1:$owner")).isBlank())
        }
        AndroidStorage(context).use { storage ->
            val other=Client(this@ProfileStorageTest.api(7257),storage)
            other.account.restore()
            assertNull(other.workspace(other.account.state.value).characters.cached(id))
            other.account.logout()
            expired=false
            val client=Client(api,storage)
            client.account.restore()
            val repo=client.workspace(client.account.state.value).characters
            assertEquals("z".repeat(300000),storage.read(prefix+"wizard:2"))
            assertNull(storage.read("sealed-work:v1:$owner"))
            assertTrue(requireNotNull(repo.cached(id)).pending)
            assertFalse(repo.flush(id).pending)
            client.account.logout()
            assertNull(storage.read(prefix+"wizard:2"))
            assertNull(storage.read(prefix+"sheet:$id"))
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
