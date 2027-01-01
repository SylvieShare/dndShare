package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.model.Character

class ProfileBoundaryTest {
    private val bob=WireJson.encodeToString(Profile(User(9,"bob"),Long.MAX_VALUE))
    private val row=Character(1,"hero",buildJsonObject {},userId=7)
    private val cards=CharactersReply(listOf(row))
    private val sheet=CharacterSheet("DND5",7,buildJsonObject { put("values",buildJsonObject {}) },8)
    private val api=Transport { path,_,_->
        when(path) {
            "/api/user/checkAuth" -> alice
            "/api/chars" -> Response(200,WireJson.encodeToString(cards))
            "/api/char/hero" -> Response(200,WireJson.encodeToString(sheet))
            else -> error(path)
        }
    }

    @Test fun newLoginNeverFlashesGuestDuringTheProfileCommit()=runTest {
        val db=Memory()
        login(api,db)
        val entered=CompletableDeferred<Unit>()
        val proceed=CompletableDeferred<Unit>()
        val store=object:LocalStore by db {
            override suspend fun replace(key:String,expected:String?,value:String?):Boolean {
                if (key=="profile") { entered.complete(Unit);proceed.await() }
                return db.replace(key,expected,value)
            }
        }
        val account=Account(Transport { _,_,_ -> Response(200,"""{"auth":true,"user":{"id":9,"login":"bob"}}""") },store)
        val restoring=launch { account.restore() }
        entered.await()
        assertTrue(account.state.value.checking)
        assertNull(account.state.value.user)
        proceed.complete(Unit)
        restoring.join()
        assertEquals(9L,account.state.value.user?.id)
        assertFalse(account.state.value.checking)
    }

    @Test fun aThirdTabCannotBeOverwrittenDuringAProfileCommit()=runTest {
        val db=Memory()
        login(api,db)
        val store=object:LocalStore by db {
            override suspend fun replace(key:String,expected:String?,value:String?):Boolean {
                if (key=="profile") db.rows[key]=bob
                return db.replace(key,expected,value)
            }
        }
        val account=Account(api,store)
        assertEquals(409,assertFailsWith<Problem> { account.restore() }.status)
        assertNull(account.state.value.user)
        assertFalse(account.state.value.checking)
        assertEquals(bob,db.rows["profile"])
    }

    @Test fun twoColdWindowsCanUseTheSameConfirmedProfile()=runTest {
        val db=Memory()
        val entered=CompletableDeferred<Unit>()
        val proceed=CompletableDeferred<Unit>()
        val first=Account(api,db,now={100})
        val second=Account(Transport { _,_,_ ->
            entered.complete(Unit)
            proceed.await()
            alice
        },db,now={200})
        val restoring=async { second.restore() }
        entered.await()
        assertTrue(second.state.value.checking)
        assertNull(second.state.value.user)
        first.restore()
        val saved=db.read("profile")
        proceed.complete(Unit)
        restoring.await()
        assertEquals(first.state.value,second.state.value)
        assertEquals(7L,second.state.value.user?.id)
        assertEquals(saved,db.read("profile"))
    }

    @Test fun aColdWindowCanAdoptTheProfileThatWonItsWrite()=runTest {
        val db=Memory()
        val winner=Account(api,db,now={100})
        val store=object:LocalStore by db {
            override suspend fun replace(key:String,expected:String?,value:String?):Boolean {
                if (key=="profile") winner.restore()
                return db.replace(key,expected,value)
            }
        }
        val window=Account(api,store,now={200})
        window.restore()
        assertEquals(winner.state.value,window.state.value)
        assertEquals(30L*86400000L+100,db.record<Profile>("profile")?.expires)
    }

    @Test fun aColdResponseCannotAdoptAnotherOwnerOrDifferentPermissions()=runTest {
        for (replacement in listOf(bob,
            WireJson.encodeToString(Profile(User(7,"alice",roles=listOf("HANDBOOK_ADMIN")),Long.MAX_VALUE)),
            WireJson.encodeToString(Profile(User(7,"alice",roles=listOf("ADMIN")),0L)))) {
            val db=Memory()
            val account=Account(Transport { _,_,_ ->
                db.rows["profile"]=replacement
                alice
            },db)
            account.restore()
            assertFalse(account.state.value.checking)
            assertNull(account.state.value.user)
            assertEquals(replacement,db.read("profile"))
        }
    }

    @Test fun expiredOrSwitchedProfileNeverYieldsPrivateCachedRows()=runTest {
        for (replacement in listOf(bob,null,"broken",WireJson.encodeToString(Profile(User(7,"alice"),0)))) {
            for (list in listOf(true,false)) {
                val db=Memory()
                val (client,space)=login(api,db)
                space.characters.list()
                space.characters.open("hero")
                if (replacement==null) db.rows.remove("profile") else db.rows["profile"]=replacement
                assertFailsWith<CancellationException> {
                    if (list) space.characters.cachedList() else space.characters.cached("hero")
                }
                assertNull(client.account.state.value.user)
                if (replacement==bob) assertEquals(bob,db.rows["profile"])
            }
        }
    }

    @Test fun aSwitchDuringLocalReadDropsTheResult()=runTest {
        val db=Memory()
        val store=object:LocalStore by db {
            override suspend fun read(key:String):String? {
                val value=db.read(key)
                if (key=="account:7:chars" && value!=null) db.rows["profile"]=bob
                return value
            }
        }
        val client=Client(api,store)
        client.account.restore()
        val space=client.workspace(client.account.state.value)
        space.characters.list()
        assertFailsWith<CancellationException> { space.characters.cachedList() }
        assertEquals(bob,db.rows["profile"])
    }

    @Test fun aLateCacheCommitRequiresTheExactAuthorizingProfile()=runTest {
        val db=Memory()
        val store=object:LocalStore by db {
            override suspend fun replacePair(first:LocalChange,second:LocalChange,checks:Map<String,String?>):Boolean {
                if (first.key=="account:7:chars") db.rows["profile"]=bob
                return db.replacePair(first,second,checks)
            }
        }
        val client=Client(api,store)
        client.account.restore()
        val space=client.workspace(client.account.state.value)
        assertFailsWith<CancellationException> { space.characters.list() }
        assertNull(client.account.state.value.user)
        assertNull(db.rows["account:7:chars"])
        assertEquals(bob,db.rows["profile"])
    }

    @Test fun onlyIdenticalCacheWritesCanConvergeAcrossTabs()=runTest {
        val key="account:7:chars"
        for (different in listOf(false,true)) {
            val db=Memory()
            val winner=if (different) CharactersReply(emptyList()) else cards
            val store=object:LocalStore by db {
                override suspend fun replacePair(first:LocalChange,second:LocalChange,checks:Map<String,String?>):Boolean {
                    if (first.key==key) db.rows[key]=WireJson.encodeToString(winner)
                    return db.replacePair(first,second,checks)
                }
            }
            val client=Client(api,store)
            client.account.restore()
            val space=client.workspace(client.account.state.value)
            if (different) assertEquals(409,assertFailsWith<Problem> { space.characters.list() }.status)
            else assertEquals(cards,space.characters.list())
            assertEquals(winner,space.characters.cachedList())
            assertEquals(7L,client.account.state.value.user?.id)
        }
    }

    @Test fun identicalCachedBytesCannotBypassAnOwnerChange()=runTest {
        val db=Memory()
        val store=object:LocalStore by db {
            override suspend fun replacePair(first:LocalChange,second:LocalChange,checks:Map<String,String?>):Boolean {
                if (first.key=="account:7:chars") {
                    db.rows[first.key]=requireNotNull(first.value)
                    db.rows["profile"]=bob
                }
                return db.replacePair(first,second,checks)
            }
        }
        val client=Client(api,store)
        client.account.restore()
        val workspace=client.workspace(client.account.state.value)
        assertFailsWith<CancellationException> { workspace.characters.list() }
        assertNull(client.account.state.value.user)
        assertEquals(bob,db.rows["profile"])
    }

    @Test fun wrongOwnerOrOrphanSessionsAreNeverCached()=runTest {
        for (foreign in listOf(CharactersReply(listOf(row.copy(userId=9))),
            CharactersReply(listOf(row),mapOf("other" to listOf(CharacterSession("id","private")))))) {
            val db=Memory()
            val (_,space)=login(Transport { path,_,_->if(path.endsWith("checkAuth")) alice
                else Response(200,WireJson.encodeToString(foreign)) },db)
            assertEquals(403,assertFailsWith<Problem> { space.characters.list() }.status)
            assertNull(db.rows["account:7:chars"])
            db.rows["account:7:chars"]=WireJson.encodeToString(foreign)
            assertNull(space.characters.cachedList())
        }
    }

    @Test fun aMisfiledPrivateDraftCannotBeOpenedOrSentAsAnotherUser()=runTest {
        val db=Memory()
        val (_,space)=login(api,db)
        val repo=space.characters
        val initial=repo.open("hero")
        val edited=repo.edit("hero",initial,listOf(ru.dndshare.client.character.SheetPatch(
            path=ru.dndshare.client.character.sheetPath("values","name"),value=JsonPrimitive("private"))))
        val wrong=edited.copy(sheet=sheet.copy(userId=9))
        db.rows["account:7:sheet:hero"]=WireJson.encodeToString(wrong)
        assertNull(repo.cached("hero"))
        assertEquals(initial,repo.open("hero"))
        assertFalse(requireNotNull(db.rows["account:7:sheet:hero"]).contains("private"))
    }

    @Test fun foreignPublicSheetDoesNotRemainAvailableAfterNetworkLoss()=runTest {
        val db=Memory()
        var online=true
        val (_,space)=login(Transport { path,_,_ ->
            when {
                path.endsWith("checkAuth") -> alice
                !online -> Response(0)
                else -> Response(200,WireJson.encodeToString(sheet.copy(userId=9,publicVisible=true)))
            }
        },db)
        assertTrue(space.characters.open("guest-sheet").sheet.publicVisible)
        assertNull(space.characters.cached("guest-sheet"))
        online=false
        assertEquals(0,assertFailsWith<Problem> { space.characters.open("guest-sheet") }.status)
        assertNull(space.characters.cached("guest-sheet"))
    }

    @Test fun validOfflineRestartPreservesTheLocalListAndSheet()=runTest {
        val db=Memory()
        val (_,space)=login(api,db)
        space.characters.list()
        val saved=space.characters.open("hero")
        val (client,offline)=login(Transport { _,_,_->Response(0) },db)
        assertTrue(client.account.state.value.offline)
        assertEquals(cards,offline.characters.cachedList())
        assertEquals(saved,offline.characters.cached("hero"))
    }
}
