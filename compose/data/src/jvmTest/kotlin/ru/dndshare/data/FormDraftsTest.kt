package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class FormDraftsTest {
    private fun fields(name:String)=buildJsonObject { put("name",name) }
    private val base=fields("base")
    private val edit=fields("edit")

    @Test fun reopenRevertAndFinish() = runTest {
        val db=Memory()
        fun reopen()=FormDrafts(db).item(1,8,null)
        val first=reopen()
        assertNull(first.open(base))
        first.save(edit)
        val second=reopen()
        assertEquals(edit,second.open(base))
        second.save(base)
        assertTrue(db.rows.isEmpty())
        second.save(edit)
        second.finish()
        second.save(edit)
        assertTrue(db.rows.isEmpty())
    }

    @Test fun staleCatalogueCacheRequiresRemoteComparison() = runTest {
        val db=Memory()
        val drafts=FormDrafts(db)
        val slot=drafts.item(1,8,117)
        slot.open(base)
        slot.save(edit)
        val reopened=drafts.item(1,8,117)
        val restored=requireNotNull(reopened.open(base))
        reopened.checkRemote(restored,base)
        val conflict=assertFailsWith<EditConflict> { reopened.checkRemote(restored,fields("remote")) }
        assertEquals(JsonPrimitive("edit"),conflict.differences.single().local)
        assertEquals(JsonPrimitive("remote"),conflict.differences.single().server)
        assertEquals(edit,drafts.item(1,8,117).open(base))
    }

    @Test fun staleWindowCannotOverwriteOrDiscardNewerDraft() = runTest {
        val drafts=FormDrafts(Memory())
        fun slot()=drafts.world("s",StoryKind.Npc,1,field="name")
        val first=slot()
        first.open(base)
        first.save(edit)
        val other=slot()
        assertEquals(edit,other.open(base))
        other.save(fields("latest"))
        assertEquals(409,assertFailsWith<Problem> { first.save(fields("lost")) }.status)
        first.finish()
        assertFailsWith<EditConflict> { slot().open(fields("server")) }
        assertEquals(fields("latest"),slot().open(base))
        assertNull(slot().open(fields("latest")))
        assertNull(slot().open(base))
    }

    @Test fun lostRoleClearsOnlyThisWorldAndStopsLateWrites() = runTest {
        val drafts=FormDrafts(Memory())
        val old=drafts.world("s",StoryKind.Npc,1)
        val other=drafts.world("ss",StoryKind.Npc,1)
        for (slot in listOf(old,other)) { slot.open(base);slot.save(edit) }
        var result=Response(503)
        val sessions=Sessions(Transport { _,_,_->result },null,drafts)
        assertFailsWith<Problem> { sessions.get("s") }
        assertEquals(edit,old.open(base))
        result=Response(200,"""{"session":{"uuid":"s","name":"A","status":"active"},"myRole":"player"}""")
        sessions.get("s")
        old.save(fields("late"))
        assertNull(drafts.world("s",StoryKind.Npc,1).open(base))
        assertEquals(edit,other.open(base))
    }

    @Test fun cachedProfileIsNotMountedDuringAuthAndDenialIsNotOffline() = runTest {
        for (denial in listOf(Response(401),Response(403),Response(200,"""{"auth":false}"""))) {
            val db=Memory()
            val (_,space)=login(Transport { _,_,_->alice },db)
            val slot=space.formDrafts.item(1,8,null)
            slot.open(base);slot.save(edit)
            db.rows["account:9:keep"]="ok"
            val pending=CompletableDeferred<Response>()
            val client=Client(Transport { _,_,_->pending.await() },db)
            val check=launch(start=CoroutineStart.UNDISPATCHED) { client.account.restore() }
            assertNull(client.account.state.value.user)
            assertTrue(client.account.state.value.checking)
            pending.complete(denial)
            check.join()
            assertFalse(client.account.state.value.offline)
            assertNull(client.account.state.value.user)
            assertEquals(setOf("account:9:keep"),db.rows.keys)
            assertFailsWith<CancellationException> { slot.save(fields("late")) }
        }
    }

    @Test fun roleLossKeepsOwnEntriesButRemovesModeratorDrafts() = runTest {
        val db=Memory()
        var response=alice
        val (client,space)=login(Transport { _,_,_->response },db)
        val mine=space.formDrafts.word(1,2,null)
        val admin=space.formDrafts.item(1,2,3,true)
        for (slot in listOf(mine,admin)) { slot.open(base);slot.save(edit) }
        response=Response(200,"""{"auth":true,"user":{"id":7,"login":"alice","roles":[]}}""")
        client.account.restore()
        val drafts=client.workspace(client.account.state.value).formDrafts
        assertEquals(edit,drafts.word(1,2,null).open(base))
        assertNull(drafts.item(1,2,3,true).open(base))
        assertFailsWith<CancellationException> { admin.save(fields("late")) }
    }

    @Test fun lateAuthCannotResurrectPreviousAccount() = runTest {
        val db=Memory()
        login(Transport { _,_,_->alice },db)
        val pending=CompletableDeferred<Response>()
        val slow=Client(Transport { _,_,_->pending.await() },db)
        val check=launch(start=CoroutineStart.UNDISPATCHED) { slow.account.restore() }
        val (_,other)=login(Transport { _,_,_->Response(200,"""{"auth":true,"user":{"id":9,"login":"bob","roles":[]}}""") },db)
        pending.complete(alice)
        check.join()
        assertNull(slow.account.state.value.user)
        assertEquals(other.user?.id,db.record<Profile>("profile")?.user?.id)
    }

    @Test fun restartOfflineAndSwitchAccount() = runTest {
        val db=Memory()
        val (_,space)=login(Transport { _,_,_->alice },db)
        val slot=space.formDrafts.item(1,8,null)
        slot.open(base);slot.save(edit)
        val (_,offline)=login(Transport { _,_,_->Response(0) },db)
        assertEquals(edit,offline.formDrafts.item(1,8,null).open(base))
        val (_,other)=login(Transport { _,_,_->Response(200,"""{"auth":true,"user":{"id":9,"login":"bob","roles":[]}}""") },db)
        assertEquals(9L,other.user?.id)
        assertNull(other.formDrafts.item(1,8,null).open(base))
        assertFailsWith<CancellationException> { slot.open(base) }
        assertNotNull(db.rows["profile"])
        assertFalse(db.rows.keys.any { it.startsWith("account:7:") })
    }
}
