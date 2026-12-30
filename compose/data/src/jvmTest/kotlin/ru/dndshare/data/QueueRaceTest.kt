package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class QueueRaceTest {
    private val saved = CharacterSheet("DND5", 7, Json.parseToJsonElement(
        """{"values":{"name":"Алла","notes":"Старая запись"}}""").jsonObject, 1)
    private val rename = listOf(SheetPatch(path = sheetPath("values","name"), value = JsonPrimitive("Юна")))
    private val note = listOf(SheetPatch(path = sheetPath("values","notes"), value = JsonPrimitive("Новая запись")))

    @Test fun refreshWithReorderedJsonKeepsDisplayedSheetWritableButRejectsRealChanges() = runTest {
        val db=Memory()
        var remote=saved
        val api=Transport { path,_,_ ->
            if (path.endsWith("checkAuth")) alice else Response(200,WireJson.encodeToString(remote))
        }
        val first=login(api,db).second.characters
        val second=login(api,db).second.characters
        val displayed=first.open("a")
        remote=saved.copy(data=Json.parseToJsonElement(
            """{"values":{"notes":"Старая запись","name":"Алла"}}""").jsonObject)
        assertEquals(saved,remote)
        assertNotEquals(WireJson.encodeToString(saved),WireJson.encodeToString(remote))
        assertEquals(displayed,second.open("a"))
        val edited=first.edit("a",displayed,rename)
        assertEquals("Юна",edited.displayed.values.text("name"))
        assertEquals(409,assertFailsWith<Problem> { second.edit("a",displayed,note) }.status)
        assertEquals(edited,second.cached("a"))
        val prior=first.open("b")
        remote=remote.copy(version=2)
        assertEquals(2L,second.open("b").sheet.version)
        assertEquals(409,assertFailsWith<Problem> { first.edit("b",prior,rename) }.status)
        assertEquals(2L,first.cached("b")?.sheet?.version)
    }

    @Test fun reopeningAnOwnerSheetWaitsForItsInFlightAcknowledgement() = runTest {
        val db=Memory()
        val started=CompletableDeferred<Unit>()
        val finish=CompletableDeferred<Unit>()
        val packets=mutableListOf<String>()
        val api=Transport { path,method,body ->
            when {
                path.endsWith("checkAuth") -> alice
                method=="PATCH" -> {
                    packets+=requireNotNull(body)
                    val request=WireJson.parseToJsonElement(body).jsonObject
                    started.complete(Unit)
                    finish.await()
                    Response(200,WireJson.encodeToString(SheetChange(1,2,request.text("mutationId"),rename)))
                }
                else -> Response(200,WireJson.encodeToString(saved))
            }
        }
        val (client,first)=login(api,db)
        first.characters.edit("a",first.characters.open("a"),rename)
        val old=launch { first.characters.flush("a") }
        started.await()
        old.cancel()
        client.account.restore()
        val next=client.workspace(client.account.state.value).characters
        val reopened=async(start=CoroutineStart.UNDISPATCHED) { next.flush("a") }
        try {
            assertEquals(1,packets.size,"A second workspace started a duplicate PATCH")
            assertFalse(reopened.isCompleted)
        } finally { finish.complete(Unit) }
        old.join()
        assertTrue(old.isCancelled)
        val confirmed=reopened.await()
        assertEquals(2L,confirmed.sheet.version)
        assertFalse(confirmed.pending)
        assertEquals("Юна",confirmed.sheet.name)
        assertEquals(1,packets.size)
    }

    @Test fun closedScreenFinishesAtMostOnePacketAndALostReplyKeepsTheOriginalId() = runTest {
        for (lose in listOf(false,true)) {
            val started=CompletableDeferred<Unit>()
            val finish=CompletableDeferred<Unit>()
            val packets=mutableListOf<String>()
            val api=Transport { path,method,body ->
                when {
                    path.endsWith("checkAuth") -> alice
                    method=="PATCH" -> {
                        packets+=requireNotNull(body)
                        val packet=WireJson.parseToJsonElement(body).jsonObject
                        val base=packet.getValue("baseVersion").jsonPrimitive.long
                        if (packets.size==1) {
                            started.complete(Unit)
                            finish.await()
                            if (lose) return@Transport Response(0)
                        }
                        Response(200,WireJson.encodeToString(SheetChange(base,base+1,packet.text("mutationId"),
                            if (base==1L) rename else note)))
                    }
                    else -> Response(200,WireJson.encodeToString(saved))
                }
            }
            val (client,first)=login(api,Memory())
            val repo=first.characters
            val edited=repo.edit("a",repo.open("a"),rename)
            repo.edit("a",edited,note)
            val old=launch { repo.flush("a") }
            started.await()
            old.cancel()
            finish.complete(Unit)
            old.join()
            assertEquals(1,packets.size)
            val next=client.workspace(client.account.state.value).characters
            val pending=assertNotNull(next.cached("a")).draft
            assertEquals(if(lose)2 else 1,pending.edits.size)
            assertEquals(lose,pending.sending!=null)
            val result=next.flush("a")
            assertEquals(3L,result.sheet.version)
            assertFalse(result.pending)
            assertEquals(if(lose)3 else 2,packets.size)
            if (lose) assertEquals(packets[0],packets[1])
            assertNotEquals(packets.first(),packets.last())
        }
    }

    @Test fun deliveryWaitersAreCancellableAndIsolatedBySheetAndProfile() = runTest {
        val gate=SheetDeliveries()
        val finish=CompletableDeferred<Unit>()
        val first=launch(start=CoroutineStart.UNDISPATCHED) { gate.exclusive(1,"a") { finish.await() } }
        val waiting=launch(start=CoroutineStart.UNDISPATCHED) { gate.exclusive(1,"a") { fail("cancelled waiter ran") } }
        waiting.cancelAndJoin()
        assertEquals("b",gate.exclusive(1,"b") { "b" })
        assertEquals(2,gate.exclusive(2,"a") { 2 })
        assertTrue(first.isActive)
        first.cancelAndJoin()
        assertFailsWith<Problem> { gate.exclusive(1,"a") { throw Problem(409,"stale") } }
        assertEquals(1,gate.exclusive(1,"a") { 1 })
    }

    @Test fun delayedReceiptCannotEraseNewerEditOrLoseItsRetryMarker() = runTest {
        val db = Memory()
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val requests = mutableListOf<String>()
        val api = Transport { path, method, body ->
            when {
                path.endsWith("checkAuth") -> alice
                method == "PATCH" -> {
                    requests.add(requireNotNull(body))
                    val request = WireJson.parseToJsonElement(body).jsonObject
                    val base = request.getValue("baseVersion").jsonPrimitive.long
                    if (requests.size == 1) { started.complete(Unit); resume.await() }
                    Response(200,WireJson.encodeToString(SheetChange(base,base+1,request.text("mutationId"),
                        if (base==1L) rename else note)))
                }
                else -> Response(200,WireJson.encodeToString(saved))
            }
        }
        val first = login(api,db).second.characters
        val second = login(api,db).second.characters
        first.edit("a",first.open("a"),rename)
        val attempt = async { assertFailsWith<Problem> { first.flush("a") } }
        started.await()
        val seen = second.open("a")
        assertNotNull(seen.draft.sending)
        second.edit("a",seen,note)
        resume.complete(Unit)
        assertEquals(409,attempt.await().status)
        val (client,reopened) = login(api,db)
        assertEquals(409,assertFailsWith<Problem> { client.account.logout() }.status)
        reopened.characters.retryPending()
        val result = assertNotNull(reopened.characters.cached("a"))
        assertEquals(3L,result.sheet.version)
        assertEquals("Юна",result.displayed.name)
        assertEquals("Новая запись",result.displayed.values.text("notes"))
        assertEquals(3,requests.size)
        assertEquals(requests[0],requests[1])
        assertFalse(result.pending)
        assertNull(db.read("account:7:pending"))
    }

    @Test fun completingAnOlderRequestCannotRemoveTheNextOne() = runTest {
        val db = Memory()
        val first = DocumentQueue(db,"table-requests")
        val second = DocumentQueue(db,"table-requests")
        val key = "exchange:xyz"
        first.putCommand(key,"A")
        second.clearCommand(key,"A")
        second.putCommand(key,"B")
        assertEquals(409,assertFailsWith<Problem> { first.clearCommand(key,"A") }.status)
        assertEquals(setOf(key),first.ids())
        assertEquals("B",db.read(key))
    }

    @Test fun retryMergesAnUnrelatedConcurrentIndexUpdate() = runTest {
        val db = Memory()
        var race = true
        val store = object : LocalStore by db {
            override suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String,String?>): Boolean {
                if (race) {
                    race=false
                    DocumentQueue(db,"pending").commit("beta",LocalChange("sheet:beta",null,"other"),true)
                }
                return db.replacePair(first,second,checks)
            }
        }
        val queue = DocumentQueue(store,"pending")
        queue.commit("alpha",LocalChange("sheet:alpha",null,"mine"),true)
        assertEquals(setOf("alpha","beta"),queue.ids())
        assertEquals("mine",db.read("sheet:alpha"))
        queue.commit("alpha",LocalChange("sheet:alpha","mine",null),false)
        assertEquals(setOf("beta"),queue.ids())
    }

    @Test fun staleRecordAndQuotaErrorsNeverPublishAnIndexOnlyUpdate() = runTest {
        val db = Memory()
        db.rows["map:abc"]="v2"
        val queue = DocumentQueue(db,"map-drafts")
        assertFailsWith<Problem> { queue.commit("abc",LocalChange("map:abc","v1","v3"),true) }
        assertTrue(queue.ids().isEmpty())
        val full = object : LocalStore by db {
            override suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String,String?>): Boolean = error("Quota")
        }
        assertFailsWith<IllegalStateException> {
            DocumentQueue(full,"map-drafts").commit("abc",LocalChange("map:abc","v2","v3"),true)
        }
        assertEquals(mapOf("map:abc" to "v2"),db.rows)
    }

    @Test fun normalizedReceiptRequiresReviewOnlyForOverlappingLaterEdits() = runTest {
        for (sameField in listOf(false,true)) {
            val db = Memory()
            val normalized = listOf(SheetPatch(path = sheetPath("values","name"), value = JsonPrimitive("Юна II")))
            val later = if (sameField) listOf(SheetPatch(path = sheetPath("values","name"), value = JsonPrimitive("Мирра"))) else note
            var sent = 0
            val remote = saved.copy(version=2,data=applySheetPatches(saved.data,normalized))
            val api = Transport { path, method, raw ->
                when {
                    path.endsWith("checkAuth") -> alice
                    method == "PATCH" -> {
                        val id = WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject.text("mutationId")
                        val receipt = if (++sent == 1) SheetChange(1,2,id,normalized) else SheetChange(2,3,id,note)
                        Response(200,WireJson.encodeToString(receipt))
                    }
                    else -> Response(200,WireJson.encodeToString(if (sent==0) saved else remote))
                }
            }
            val repo = login(api,db).second.characters
            val before = repo.edit("name",repo.open("name"),rename)
            repo.edit("name",before,later)
            val out = repo.flush("name")
            if (sameField) {
                assertNotNull(out.draft.blocked)
                assertEquals(1,sent)
                assertEquals("Мирра",out.displayed.name)
                val restored = login(api,db).second.characters
                val review = restored.review("name",restored.open("name"))
                assertEquals(JsonPrimitive("Юна II"),review.differences.single().server)
                val resolved = restored.resolve("name",review.choose(false))
                assertFalse(resolved.pending)
                assertEquals("Юна II",resolved.displayed.name)
            } else {
                assertEquals(2,sent)
                assertFalse(out.pending)
                assertEquals("Юна II",out.displayed.name)
                assertEquals("Новая запись",out.displayed.values.text("notes"))
            }
        }
    }

    @Test fun resourceComparisonShowsOnlyTheChangedCounterWithoutSplittingTheCommand() {
        val server = Json.parseToJsonElement("""[{"title":"Печати","value":4,"total":4},{"value":5}]""")
        val local = Json.parseToJsonElement("""[{"title":"Печати","value":1,"total":4},{"value":5}]""")
        val field = fieldDifferences(local,server,sheetPath("values","resources")).single()
        assertEquals(sheetPath("values","resources","№1 · Печати","value"),field.path)
        assertEquals(JsonPrimitive(1),field.local)
        assertEquals(JsonPrimitive(4),field.server)
    }

    @Test fun excludedOwnerCanKeepAnUnchangedSheetEditOnlyAfterReview() = runTest {
        val db = Memory()
        var attempts = 0
        var remote = saved
        var memberships = Response(200, """{"sessions":[{"uuid":"table","name":"Маяк"}]}""")
        val api = Transport { path, method, _ -> when {
            path.endsWith("checkAuth") -> alice
            method == "PATCH" -> { attempts++; Response(403) }
            path.endsWith("/sessions") -> memberships
            else -> Response(200, WireJson.encodeToString(remote))
        }}
        val repo = login(api, db).second.characters
        val initial = repo.open("hero")
        assertFalse("lostSession" in db.rows.getValue("account:7:sheet:hero"))
        val metadata = listOf(SheetEvent("resource_used","Печати",buildJsonObject {})).eventMetadata("table")
        val spend = listOf(SheetPatch(path = sheetPath("values","resources"), value = buildJsonArray {
            addJsonObject { put("value",1); put("total",4) }
        }))
        val pending = repo.edit("hero", initial, spend, metadata)
        repo.edit("hero", pending, note)
        assertEquals(403, assertFailsWith<Problem> { repo.flush("hero") }.status)
        memberships = Response(503)
        assertFailsWith<Problem> { repo.flush("hero") }
        assertFalse(requireNotNull(repo.cached("hero")).rejected)
        memberships = Response(200, """{"sessions":[]}""")
        val blocked = repo.flush("hero")
        assertTrue(blocked.lostSession)
        val restored = login(api, db).second.characters
        restored.retryPending()
        assertEquals(3, attempts)
        val reopened = restored.open("hero")
        assertEquals(blocked, reopened)
        val review = restored.review("hero", reopened)
        assertTrue(review.lostSession && review.canKeep)
        remote = saved.copy(version=2)
        assertFalse(restored.review("hero",reopened).canKeep)
        val changed = assertFailsWith<SheetReviewChanged> { restored.resolve("hero", review.choose(true)) }
        assertFalse(changed.updated.finished)
        assertFalse(changed.updated.canKeep)
        assertEquals(2L,changed.updated.remote.version)
        assertEquals(reopened,restored.cached("hero"))
        remote = saved
        val kept = restored.resolve("hero", review.choose(true))
        assertEquals(2, kept.draft.edits.size)
        assertEquals(spend, kept.draft.edits.first().patches)
        assertTrue(kept.draft.edits.first().metadata.isEmpty())
        assertNotEquals(pending.draft.edits.first().id, kept.draft.edits.first().id)
        assertEquals("Новая запись", kept.displayed.values.text("notes"))
        assertFalse(kept.lostSession || kept.rejected)
    }

    @Test fun reviewNeverDetachesUnknownOperationsOrMixedDestinations() {
        fun events(type:String, room:String) = listOf(SheetEvent(type,"Тест",buildJsonObject {})).eventMetadata(room)
        val resource = events("resource_used","table")
        for (metadata in listOf(events("spell_used","table"), resource + events("resource_used","other"))) {
            val edit = createSheetEdit(saved.data,rename,metadata)
            val state = SavedSheet(saved,SheetDraft(edits=listOf(edit)),rejected=true,lostSession=true)
            val review = SheetReview.start(state,saved)
            assertFalse(review.canKeep)
            assertFailsWith<IllegalArgumentException> { review.choose(true) }
        }
    }

    @Test fun rejectedEditStopsRetryingAndCanBeSkippedWithoutDroppingTheNextOne() = runTest {
        val db = Memory()
        var attempts=0
        val api = Transport { path,method,_ -> when {
            path.endsWith("checkAuth") -> alice
            method=="PATCH" -> { attempts++; Response(422) }
            else -> Response(200,WireJson.encodeToString(saved))
        }}
        val repo = login(api,db).second.characters
        val original = repo.open("hero")
        assertFalse("rejected" in db.rows.getValue("account:7:sheet:hero"))
        val before = repo.edit("hero",original,rename)
        repo.edit("hero",before,note)
        assertTrue(repo.flush("hero").rejected)
        val restored = login(api,db).second.characters
        restored.retryPending()
        val review = restored.review("hero",restored.open("hero"))
        assertTrue(review.rejected)
        val next = restored.resolve("hero",review.choose(false))
        assertEquals(1,attempts)
        assertFalse(next.rejected)
        assertEquals("Алла",next.displayed.name)
        assertEquals("Новая запись",next.displayed.values.text("notes"))
        assertEquals(1,next.draft.edits.size)
    }

    @Test fun anEditAndRollCannotPassAStaleApplicationCheck()=runTest {
        val db=Memory()
        val snapshot=SavedSheet(saved)
        val raw=WireJson.encodeToString(snapshot)
        db.rows["sheet:hero"]=raw
        val sheet=DocumentQueue(db,"pending")
        val casting=DocumentQueue(db,"spell-requests")
        val roll=DocumentQueue(db,"d20-requests")
        val use=LocalChange("spell-action:hero",null,"potion")
        val hit=LocalChange("d20-roll:hero",null,"dice")
        val edit=LocalChange("sheet:hero",raw,"edited")
        val beforeUse=sheetConditions("hero",snapshot,use.key)
        val beforeRoll=sheetConditions("hero",snapshot,hit.key)
        val beforeEdit=sheetConditions("hero")
        casting.commit("hero",use,true,beforeUse)
        assertFailsWith<Problem> { roll.commit("hero",hit,true,beforeRoll) }
        assertFailsWith<Problem> { sheet.commit("hero",edit,true,beforeEdit) }
        assertEquals(raw,db.read("sheet:hero"))
        assertNull(db.read(hit.key))
        assertTrue(sheet.ids().isEmpty() && roll.ids().isEmpty())
        casting.commit("hero",LocalChange(use.key,"potion",null),false)
        roll.commit("hero",hit,true,beforeRoll)
        assertFailsWith<Problem> { casting.commit("hero",use,true,beforeUse) }
        roll.commit("hero",LocalChange(hit.key,"dice",null),false)
        sheet.commit("hero",edit,true,beforeEdit)
        assertFailsWith<Problem> { casting.commit("hero",use,true,beforeUse) }
        assertFailsWith<Problem> { roll.commit("hero",hit,true,beforeRoll) }
        assertEquals("edited",db.read("sheet:hero"))
        assertTrue(casting.ids().isEmpty() && roll.ids().isEmpty())
    }
}
