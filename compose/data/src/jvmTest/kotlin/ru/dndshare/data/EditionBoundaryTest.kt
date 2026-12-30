package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class EditionBoundaryTest {
    private val classic = GameContext(1,"DND5e",1,"2014")
    private val revised = GameContext(1,"DND5e",2,"2024")
    private val red = GameContext(3,"Cyberpunk",4,"RED")
    private val owner = User(7,"alice",listOf("ADMIN"),classic)
    private fun auth(user:User=owner)=Response(200,WireJson.encodeToString(AuthReply(true,user)))
    private fun answer(edition:GameContext)=Response(200,buildJsonObject {
        put("gameContext", WireJson.encodeToJsonElement(edition))
    }.toString())

    @Test fun guestChoiceStaysLocalAndCannotOverwriteAnAuthenticatedChoice()=runTest {
        val db=Memory()
        var signedIn=false
        val account=Account(Transport { path,_,_ ->
            assertEquals("/api/user/checkAuth",path)
            if(signedIn)auth() else Response(200,"""{"auth":false}""")
        },db)
        account.restore()
        val guestRevision=account.state.value.revision
        account.choose(red)
        assertEquals(red,db.record<GameContext>("guest:edition"))
        assertNull(db.rows["profile"])
        signedIn=true
        account.restore()
        assertEquals(409,assertFailsWith<Problem>{account.choose(revised,guestRevision)}.status)
        assertEquals(classic,account.state.value.edition)
        assertEquals(red,db.record<GameContext>("guest:edition"))
    }

    @Test fun staleTabCannotSendUnderAnotherOwner()=runTest {
        val db=Memory()
        val account=Account(Transport { path,_,_ -> assertEquals("/api/user/checkAuth",path);auth() },db)
        account.restore()
        val other=WireJson.encodeToString(Profile(User(9,"bob"),Long.MAX_VALUE))
        db.rows["profile"]=other
        assertFailsWith<CancellationException> { account.choose(red) }
        assertEquals(other,db.rows["profile"])
        assertNull(account.state.value.user)
    }

    @Test fun delayedEditionDoesNotUndoRoleChangeOrAReplacementProfile()=runTest {
        for(other in listOf(owner.copy(roles=emptyList()),owner.copy(gameContext=red),User(9,"bob"))){
            val db=Memory()
            val replacement=WireJson.encodeToString(Profile(other,Long.MAX_VALUE))
            val account=Account(Transport { path,_,_ ->
                if(path.endsWith("checkAuth")) auth() else {
                    db.rows["profile"]=replacement
                    answer(revised)
                }
            },db)
            account.restore()
            val error=runCatching { account.choose(revised) }.exceptionOrNull()
            assertTrue(error is CancellationException || error is Problem && error.status==409)
            assertEquals(replacement,db.rows["profile"])
            assertNotEquals(revised,account.state.value.edition)
            if("ADMIN" !in other.roles)assertFalse(account.state.value.admin)
        }
    }

    @Test fun showsNewerEditionFromTheSameSessionWithoutReopeningThePage()=runTest {
        val db=Memory()
        val account=Account(Transport { path,_,_ ->
            if(path.endsWith("checkAuth"))auth() else {
                val before=requireNotNull(db.record<Profile>("profile"))
                db.rows["profile"]=WireJson.encodeToString(before.copy(user=owner.copy(gameContext=red)))
                answer(revised)
            }
        },db)
        account.restore()
        val revision=account.state.value.revision
        assertEquals(409,assertFailsWith<Problem>{account.choose(revised)}.status)
        assertEquals(red,account.state.value.edition)
        assertEquals(red,account.state.value.user?.gameContext)
        assertEquals(revision,account.state.value.revision)
    }

    @Test fun aWriteChecksTheOriginalProfileEvenAfterTheLastRead()=runTest {
        val db=Memory()
        var race=false
        val replacement=WireJson.encodeToString(Profile(owner.copy(gameContext=red),Long.MAX_VALUE))
        val store=object:LocalStore by db {
            override suspend fun replace(key:String,expected:String?,value:String?):Boolean {
                if(race && key=="profile")db.rows[key]=replacement
                return db.replace(key,expected,value)
            }
        }
        val account=Account(Transport { path,_,_ -> if(path.endsWith("checkAuth"))auth() else answer(revised) },store)
        account.restore()
        race=true
        assertEquals(409,assertFailsWith<Problem>{account.choose(revised)}.status)
        assertEquals(replacement,db.rows["profile"])
        assertEquals(classic,account.state.value.edition)
    }

    @Test fun aLateResponseNeverHoldsTheLogoutLockOrChangesTheNextIdentity()=runTest {
        val db=Memory()
        val sent=CompletableDeferred<Unit>()
        val delayed=CompletableDeferred<Response>()
        val account=Account(Transport { path,_,_ -> when(path){
            "/api/user/checkAuth" -> auth()
            "/api/user/logout" -> Response(204)
            "/api/account/game-context" -> { sent.complete(Unit); delayed.await() }
            else -> error(path)
        } },db)
        account.restore()
        val revision=account.state.value.revision
        val result=async { runCatching { account.choose(revised,revision) } }
        sent.await()
        withTimeout(2000){ account.logout() }
        delayed.complete(answer(revised))
        assertTrue(result.await().isFailure)
        assertNull(db.rows["profile"])
        assertNull(account.state.value.user)
        assertEquals(409,assertFailsWith<Problem> { account.choose(red,revision) }.status)
        assertNull(db.rows["guest:edition"])
    }

    @Test fun networkFailuresAndMismatchedRepliesNeverChangeTheEdition()=runTest {
        val db=Memory()
        var reply=Response(0)
        val account=Account(Transport { path,_,_ -> if(path.endsWith("checkAuth"))auth() else reply },db)
        account.restore()
        val old=db.rows["profile"]
        for(response in listOf(Response(0),Response(500),answer(red))){
            reply=response
            assertFailsWith<Problem>{ account.choose(revised) }
            assertEquals(old,db.rows["profile"])
            assertEquals(classic,account.state.value.edition)
        }
        reply=answer(revised)
        account.choose(revised)
        assertEquals(revised,account.state.value.edition)
        val saved=db.record<Profile>("profile")!!
        assertEquals(owner.copy(gameContext=revised),saved.user)
        assertEquals(WireJson.decodeFromString<Profile>(old!!).expires,saved.expires)
        val offline=Account(Transport { path,_,_ -> assertEquals("/api/user/checkAuth",path);Response(0) },db)
        offline.restore()
        assertTrue(offline.state.value.offline)
        assertEquals(revised,offline.state.value.edition)
        assertEquals(0,assertFailsWith<Problem>{ offline.choose(red) }.status)
        assertEquals(saved,db.record<Profile>("profile"))
    }

    @Test fun staleUnauthorizedReplyCannotRevokeANewerLogin()=runTest {
        for(rotated in listOf(true,false)){
            val db=Memory()
            val replacement=WireJson.encodeToString(Profile(owner,Long.MAX_VALUE))
            val account=Account(Transport { path,_,_ ->
                if(path.endsWith("checkAuth"))auth() else {
                    if(rotated)db.rows["profile"]=replacement
                    Response(401)
                }
            },db)
            account.restore()
            assertEquals(401,assertFailsWith<Problem>{account.choose(revised)}.status)
            assertEquals(if(rotated)replacement else null,db.rows["profile"])
            assertEquals(!rotated,account.state.value.expired)
        }
    }

    @Test fun anotherWindowChoosingAnEditionDuringRestoreWins()=runTest {
        val db=Memory()
        val replacement=WireJson.encodeToString(Profile(owner.copy(gameContext=red),Long.MAX_VALUE))
        db.rows["profile"]=WireJson.encodeToString(Profile(owner,Long.MAX_VALUE))
        val account=Account(Transport { _,_,_ -> db.rows["profile"]=replacement; auth() },db)
        account.restore()
        assertEquals(red,account.state.value.edition)
        assertEquals(replacement,db.rows["profile"])
    }
}
