package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class FormDraftsTest {
    private fun fields(name:String)=buildJsonObject { put("name",name) }
    private val base=fields("base")
    private val edit=fields("edit")

    private class InterruptibleStore(private val db:Memory, var failures:Int):LocalStore by db {
        var writes=0
        override suspend fun replace(key:String,expected:String?,value:String?):Boolean {
            writes++
            if (writes<=failures) throw Problem(0,"Недоступно хранилище")
            return db.replace(key,expected,value)
        }
    }

    @Test fun interruptedLastEditIsRetriedWithoutAnotherKeystroke()=runTest {
        val db=Memory()
        val store=InterruptibleStore(db,1)
        val slot=FormDrafts(store).item(1,8,null)
        slot.open(base)
        val outcomes=mutableListOf<Boolean>()
        slot.autosave(flowOf(edit)) { _, saved -> outcomes+=saved }
        assertEquals(listOf(true),outcomes)
        assertEquals(2,store.writes)
        assertEquals(edit,FormDrafts(db).item(1,8,null).open(base))
    }

    @Test fun interruptedWriteDoesNotStopObservationOrReplayObsoleteFields()=runTest {
        val db=Memory()
        val store=InterruptibleStore(db,3)
        val slot=FormDrafts(store).word(1,5,7)
        slot.open(base)
        val outcomes=mutableListOf<Pair<JsonObject,Boolean>>()
        slot.autosave(flow {
            emit(fields("first"))
            delay(500)
            emit(fields("obsolete"))
            delay(20)
            emit(edit)
        }) { value,saved -> outcomes+=value to saved }
        assertEquals(listOf(fields("first") to false,edit to true),outcomes)
        assertEquals(4,store.writes)
        assertEquals(edit,FormDrafts(db).word(1,5,7).open(base))
    }

    @Test fun competingDraftIsNeverReplacedByAnAutomaticRetry()=runTest {
        val db=Memory()
        val store=InterruptibleStore(db,0)
        val stale=FormDrafts(store).item(1,8,2)
        stale.open(base)
        val newer=FormDrafts(db).item(1,8,2)
        newer.open(base)
        newer.save(edit)
        val error=assertFailsWith<Problem> {
            stale.autosave(flowOf(fields("old"))) { _,_ -> fail("Conflict must stop autosave") }
        }
        assertEquals(409,error.status)
        assertEquals(1,store.writes)
        assertEquals(edit,FormDrafts(db).item(1,8,2).open(base))
    }

    @Test fun personalDraftMigrationPreservesBothEditorsAndIsOwnerScoped()=runTest {
        val db=Memory()
        val (_,space)=login(Transport { _,_,_->alice },db)
        val old="account:7:form:personal:hero:notes"
        val next="account:7:form:item:personal:hero:notes"
        val foreign="account:9:form:personal:hero:notes"
        val raw="""{"base":{"content":"A"},"fields":{"content":"B","panel":"C"}}"""
        db.rows[old]=raw
        db.rows[foreign]=raw
        val form=space.formDrafts.personal("hero",7,"notes")!!
        val original=buildJsonObject { put("content","A") }
        assertTrue(form.hasChanges(original))
        assertEquals(raw,db.rows[old])
        assertNull(db.rows[next])
        val restored=assertNotNull(form.open(original))
        assertEquals(JsonPrimitive("C"),restored["panel"])
        assertNull(db.rows[old])
        assertEquals(raw,db.rows[next])
        assertEquals(raw,db.rows[foreign])
        assertNull(space.formDrafts.item(1,2,null).open(original))
        form.finish()
        assertNull(db.rows[next])
    }

    @Test fun migrationCannotReplaceASecondDraftOrAcceptALateWriter()=runTest {
        val db=Memory()
        val drafts=FormDrafts(db,7)
        val old="form:personal:hero:notes"
        val next="form:item:personal:hero:notes"
        val slot=drafts.personal("hero",7,"notes")!!
        slot.open(base)
        slot.save(edit)
        val fresh=db.rows.getValue(next)
        db.rows[old]=fresh.replace("edit","other")
        val both=db.rows.toMap()
        assertEquals(409,assertFailsWith<Problem> { slot.save(fields("late")) }.status)
        val review=drafts.personal("hero",7,"notes")!!
        assertEquals(edit,review.open(base))
        assertTrue(review.hasPreviousDraft)
        assertEquals(both,db.rows)
        review.save(fields("revised"))
        review.finish()
        assertEquals(fields("other"),drafts.personal("hero",7,"notes")!!.open(base))
        db.rows[next]=fresh
        db.rows[old]=fresh
        assertEquals(edit,drafts.personal("hero",7,"notes")!!.open(base))
        assertNull(db.rows[old])
    }

    @Test fun alreadyAppliedCopyCannotHideASecondDraft()=runTest {
        for (oldApplied in listOf(false,true)) {
            val db=Memory()
            val old="form:personal:hero:notes"
            val next="form:item:personal:hero:notes"
            val draft="""{"base":{"name":"base"},"fields":{"name":"edit"}}"""
            db.rows[if(oldApplied) old else next]=draft.replace("edit","base")
            db.rows[if(oldApplied) next else old]=draft
            val slot=FormDrafts(db,7).personal("hero",7,"notes")!!
            assertTrue(slot.hasChanges(base))
            assertEquals(edit,slot.open(base))
            assertFalse(slot.hasPreviousDraft)
            assertNull(db.rows[old])
            assertEquals(draft,db.rows[next])
        }
    }

    @Test fun redRoleNotesFollowStableIdentityAndSurviveAnotherDraftFinishing()=runTest {
        val db=Memory()
        val forms=login(Transport { _,_,_->alice },db).second.formDrafts
        fun openSlot(key:String="exec",uid:String="old:role/1")=requireNotNull(forms.roleNotes("hero",7,key,uid))
        assertNull(forms.roleNotes("hero",9,"exec","old:role/1"))
        assertNull(forms.roleNotes("hero",7,"exec",""))
        val first=openSlot()
        assertNull(first.open(base))
        first.save(edit)
        assertNull(db.rows["account:7:pending"])
        assertNull(openSlot("nomad").open(base))
        assertNull(openSlot("exec:old","role/1").open(base))
        assertNull(openSlot(uid="old%3Arole%2F1").open(base))
        assertNull(forms.roleNotes("other",7,"exec","old:role/1")!!.open(base))
        val next=openSlot()
        assertEquals(edit,next.open(base))
        next.save(fields("updated"))
        first.finish()
        val changed=openSlot()
        val conflict=assertFailsWith<EditConflict> { changed.open(fields("server")) }
        assertEquals(fields("updated"),conflict.draft)
        changed.rebase(fields("server"),conflict.draft)
        assertEquals(fields("updated"),openSlot().open(fields("server")))
        db.clear("account:7:"+personalDraftPrefix("hero"))
        assertNull(openSlot().open(base))
    }

    @Test fun personalTextIsLocalAndScopedByOwnerSheetAndField()=runTest {
        val db=Memory()
        val (_,space)=login(Transport { _,_,_->alice },db)
        assertNull(space.formDrafts.personal("hero",9,"notes"))
        assertNull(FormDrafts(db).personal("hero",7,"notes"))
        assertFailsWith<IllegalArgumentException> { space.formDrafts.personal("hero",7,"notes:extra") }
        val slot=requireNotNull(space.formDrafts.personal("hero",7,"notes"))
        assertNull(slot.open(base))
        slot.save(edit)
        assertNull(db.rows["account:7:pending"])
        assertTrue(slot.hasChanges(base))
        assertFalse(slot.hasChanges(edit))
        assertTrue(slot.hasChanges(base))
        assertNull(space.formDrafts.personal("hero",7,"person_appearance")!!.open(base))
        assertNull(space.formDrafts.personal("hero2",7,"notes")!!.open(base))
        val (_,offline)=login(Transport { _,_,_->Response(0) },db)
        val restored=offline.formDrafts.personal("hero",7,"notes")!!
        assertEquals(edit,restored.open(base))
        val newer=offline.formDrafts.personal("hero",7,"notes")!!
        assertEquals(edit,newer.open(base))
        newer.save(fields("newer"))
        restored.finish()
        val another=offline.formDrafts.personal("hero",7,"notes")!!
        val conflict=assertFailsWith<EditConflict> { another.open(fields("changed")) }
        assertEquals(JsonPrimitive("newer"),conflict.differences.single().local)
        another.finish()
        assertNull(db.rows["account:7:form:personal:hero:notes"])
        assertNull(db.rows["account:7:form:item:personal:hero:notes"])
    }

    @Test fun unappliedPanelIsSeparateFromInlineTextAcrossRestartConflictAndCancellation()=runTest {
        val db=Memory()
        fun slot()=FormDrafts(db,7).personal("hero",7,"notes")!!
        fun note(text:String,panel:String?=null)=buildJsonObject {
            put("content",text)
            if (panel!=null) put("panel",panel)
        }
        val original=note("Начало")
        val inline=note("<p>Встроенный</p>")
        val pending=note("<p>Встроенный</p>","<p>Панель</p>")
        val first=slot()
        first.open(original)
        first.save(inline)
        first.save(pending)
        assertEquals(pending,slot().open(original))
        val review=slot()
        val remote=note("Другой текст")
        val conflict=assertFailsWith<EditConflict> { review.open(remote) }
        assertEquals(pending,conflict.draft)
        review.rebase(remote,conflict.draft)
        val restored=slot()
        assertEquals(pending,restored.open(remote))
        restored.save(inline)
        assertEquals(inline,slot().open(remote))
        restored.save(note("<p>Встроенный</p>",""))
        assertEquals(JsonPrimitive(""),slot().open(remote)?.get("panel"))
        restored.finish()
        assertNull(slot().open(remote))
        assertNull(db.rows["pending"])
    }

    @Test fun explicitRebasePreservesTheEditedTextAndRejectsLateWriters()=runTest {
        val forms=FormDrafts(Memory(),7)
        fun slot()=forms.personal("hero",7,"notes")!!
        val first=slot()
        first.open(base)
        first.save(edit)
        val changed=fields("remote")
        val review=slot()
        assertFailsWith<EditConflict> { review.open(changed) }
        val stale=slot()
        assertFailsWith<EditConflict> { stale.open(changed) }
        review.rebase(changed,edit)
        review.save(fields("late"))
        assertEquals(409,assertFailsWith<Problem> { stale.rebase(changed,edit) }.status)
        stale.finish()
        assertEquals(edit,slot().open(changed))
        assertFailsWith<EditConflict> { slot().open(base) }
    }

    @Test fun losingASheetRemovesOnlyItsTextDrafts()=runTest {
        val db=Memory()
        val forms=FormDrafts(db,7)
        for (hero in listOf("hero","hero2")) {
            for (field in listOf("notes","person_appearance")) {
                val slot=forms.personal(hero,7,field)!!
                slot.open(base)
                slot.save(edit)
            }
        }
        db.forgetSheetExtras("hero")
        assertNull(forms.personal("hero",7,"notes")!!.open(base))
        assertNull(forms.personal("hero",7,"person_appearance")!!.open(base))
        assertEquals(edit,forms.personal("hero2",7,"notes")!!.open(base))
    }

    @Test fun creationIdentitySurvivesProcessRestartUntilExplicitCompletion()=runTest {
        val db=Memory()
        fun reopen()=FormDrafts(db).word(1,5,null)
        val a=reopen()
        a.open(base)
        a.save(edit)
        val stale=reopen()
        stale.open(base)
        val first=a.prepareCreation(edit)
        assertEquals(409,assertFailsWith<Problem> { stale.prepareCreation(edit) }.status)
        val fresh=reopen()
        assertEquals(edit,fresh.open(base))
        assertEquals(first,fresh.prepareCreation(edit))
        fresh.save(fields("revised"))
        val next=reopen()
        assertEquals(fields("revised"),next.open(base))
        assertEquals(first,next.prepareCreation(fields("revised")))
        next.finish()
        val another=reopen()
        assertNull(another.open(base))
        assertNotEquals(first,another.prepareCreation(edit))
    }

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

    @Test fun rejectedAttachmentRechecksRoleBeforeClosingPrivateDrafts()=runTest {
        val drafts=FormDrafts(Memory())
        val dm=SessionView(Campaign("s","A","active"),"gm")
        var access=Response(503)
        val api=Sessions(Transport { path,method,_ ->
            when {
                path=="/api/sessions/s" -> access
                path=="/api/sessions/s/materials" && method=="POST" -> Response(403)
                else -> error(path)
            }
        },null,drafts)
        val slot=drafts.world("s",StoryKind.Material,null)
        slot.open(base);slot.save(edit)
        val body=buildJsonObject { put("name","Карта");put("kind","image");put("assetId",9) }
        suspend fun submit() {
            assertEquals(403,assertFailsWith<Problem> { api.story(dm).save(StoryKind.Material,null,null,body) }.status)
        }
        submit()
        assertEquals(edit,slot.open(base))
        access=Response(200,"""{"session":{"uuid":"s","name":"A","status":"active"},"myRole":"gm"}""")
        submit()
        assertEquals(edit,slot.open(base))
        assertNull(drafts.worldEpochs.value["s"])
        access=Response(403)
        submit()
        assertEquals(1,drafts.worldEpochs.value["s"])
        slot.save(fields("late"))
        assertNull(drafts.world("s",StoryKind.Material,null).open(base))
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
            assertEquals(setOf("account:9:keep","sealed-work:v1:7"),db.rows.keys)
            assertFalse(db.rows.values.any { it.contains("edit") })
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
