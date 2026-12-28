package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class PasswordChangeTest {
    private val player=Response(200,"""{"auth":true,"user":{"id":7,"login":"alice"}}""")
    private val guest=Response(200,"""{"auth":false}""")

    @Test fun codePointLimitsMatchTheServerWithoutTruncation()=runTest {
        val db=Memory()
        val calls=mutableListOf<JsonObject>()
        val (client,_)=login(Transport { path,method,raw ->
            if(path.endsWith("checkAuth")) player else {
                assertEquals("/api/account/password",path)
                assertEquals("PUT",method)
                calls+=WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                Response(204)
            }
        },db)
        for(value in listOf("💜".repeat(3),"unchanged","a".repeat(257))) {
            assertEquals(400,assertFailsWith<Problem>{client.account.changePassword("unchanged",value)}.status)
        }
        assertTrue(calls.isEmpty())
        val valid="💜".repeat(256)
        client.account.changePassword("unchanged",valid)
        assertEquals(valid,calls.single().text("newPassword"))
        assertEquals(7L,client.account.state.value.user?.id)
        assertFalse(db.rows.values.any{it.contains("💜")||it.contains("unchanged")})
    }

    @Test fun failedChangeDoesNotExtendSessionOrSignOutOnWrongPassword()=runTest {
        val db=Memory()
        var status=400
        val (client,_)=login(Transport { path,_,_->if(path.endsWith("checkAuth")) player else Response(status) },db)
        val before=db.rows.getValue("profile")
        for(code in listOf(400,429,503,0)) {
            status=code
            assertEquals(code,assertFailsWith<Problem>{client.account.changePassword("old","other")}.status)
            assertEquals(before,db.rows["profile"])
        }
        status=401
        assertEquals(401,assertFailsWith<Problem>{client.account.changePassword("old","other")}.status)
        assertNull(client.account.state.value.user)
        assertNull(db.rows["profile"])
    }

    @Test fun priorCheckCannotRevokeAnAlreadyRotatedSession()=runTest {
        for(denied in listOf(guest,Response(401))){
            val db=Memory()
            var delayed=false
            val result=CompletableDeferred<Response>()
            val account=Account(Transport{path,_,_->
                if (path.endsWith("password")) Response(204) else if(delayed) result.await() else player
            },db){100}
            account.restore()
            delayed=true
            val stale=launch(start=CoroutineStart.UNDISPATCHED){account.refreshRoles(account.state.value.revision)}
            account.changePassword("before","after")
            result.complete(denied)
            stale.join()
            assertEquals(7L,account.state.value.user?.id)
            assertNotNull(db.rows["profile"])
            account.refreshRoles(account.state.value.revision)
            assertNull(account.state.value.user)
        }
    }

    @Test fun latePasswordResponseCannotOverwriteAnotherTabsProfile()=runTest {
        val db=Memory()
        val bob=WireJson.encodeToString(Profile(User(9,"bob"),Long.MAX_VALUE))
        val (client,_)=login(Transport {path,_,_->
            if(path.endsWith("checkAuth")) player else {
                db.rows["profile"]=bob
                Response(204)
            }
        },db)
        assertEquals(409,assertFailsWith<Problem>{client.account.changePassword("before","after")}.status)
        assertEquals(bob,db.rows["profile"])
    }
}
