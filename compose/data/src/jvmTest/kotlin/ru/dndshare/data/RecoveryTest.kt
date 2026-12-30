package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RecoveryTest {
    private val key = priorPrefix + "character:7:hero:queue:a"
    private val initial = buildJsonObject { put("values",buildJsonObject { put("name","Ада") }) }
    private val patch = SheetPatch(path=sheetPath("values","name"),value=JsonPrimitive("Алина"))
    private val after = applySheetPatches(initial,listOf(patch))
    private val group = PriorGroup(listOf(patch),buildJsonObject { put("action","name") })
    private val flight = PriorFlight(listOf(group),SheetPacket(9,"original",listOf(patch),listOf(group.metadata)))
    private val unsent = PriorQueue(initial,9,listOf(group))
    private fun prior(key: String,value: String) = PriorRecord(key,value,
        java.security.MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).toHexString())
    private fun record(queue: PriorQueue = unsent) = prior(key,WireJson.encodeToString(queue))
    private fun sheet(version: Long = 9,data: JsonObject = initial,owner: Long = 7) =
        Response(200,WireJson.encodeToString(CharacterSheet("DND5",owner,data,version)))
    private fun receipt(raw: String): Response {
        val packet = WireJson.parseToJsonElement(raw).jsonObject
        return Response(200,buildJsonObject {
            put("version",10);put("fromVersion",9);put("mutationId",packet.text("mutationId"))
            put("patches",packet.getValue("patches"))
        }.toString())
    }

    @Test fun fallbackAndJournalKeepSeparateReceiptsAndShareTheEditorLock() = runTest {
        val backup=key.replaceFirst("journal:","local:")
        val rows=listOf(record(),prior(backup,record().value),prior(backup.replace(":7:",":72:"),record().value))
        val db=Memory()
        val service=Recovery(PriorStorage { rows },7,Transport { _,method,body ->
            if(method=="GET") sheet() else receipt(requireNotNull(body))
        },db)
        val items=service.list()
        assertEquals(listOf("Журнал","Резервная очередь"),items.map { it.sourceLabel })
        assertEquals(key,priorJournalKey(backup))
        service.synchronize(items.last())
        assertEquals(listOf(false,true),service.list().map { it.synchronized })
        assertNull(priorTarget(backup.replace(":7:",":72:"),7))
    }

    @Test fun onlyCurrentAccountAndKnownDocumentShapes() = runTest {
        val encoded = record().value
        val rows = listOf(prior(key,WireJson.encodeToString(encoded)),
            prior(priorPrefix + "character:70:hero","{}"),
            prior(priorPrefix + "7:map:../invalid","{}"),prior("identity","{}"),
            prior(priorPrefix + "encounter:7:room","invalid"))
        val reader = PriorStorage { rows }
        val service = Recovery(reader,7,Transport { path,method,_ ->
            assertEquals("GET",method)
            assertEquals("/api/sessions/room",path)
            Response(403)
        },Memory())
        val result = service.list()
        assertEquals(2,result.size)
        assertTrue(result.first().available)
        assertFalse(result.last().available)
        assertEquals(listOf("values / name"),result.first().fields)
        assertEquals("/sessions/room/global-maps/map",priorTarget(priorPrefix+"7:global-map:room:map",7)?.endpoint)
        assertNull(priorTarget(priorPrefix+"7:map:unsafe:queue:/path",7))
        assertFalse(Recovery(reader,null,Transport { _,_,_ -> error("not called") },Memory()).supported)
    }

    @Test fun pendingPacketIsReusedAfterRestartAndOldStorageIsUnchanged() = runTest {
        for (queue in listOf(unsent,PriorQueue(initial,9,emptyList(),flight))) {
            val row = record(queue)
            val db=Memory()
            val packets=mutableListOf<String>()
            val api=Transport { path,method,raw ->
                when (method) {
                    "GET" -> sheet()
                    "PATCH" -> {
                        assertEquals("/api/char/hero/data",path)
                        packets += requireNotNull(raw)
                        if (packets.size == 1) Response(0) else receipt(raw)
                    }
                    else -> error("wrong method")
                }
            }
            fun repo() = Recovery(PriorStorage { listOf(row) },7,api,db)
            val first = repo().list().single()
            assertFailsWith<Problem> { repo().synchronize(first) }
            repo().synchronize(repo().list().single())
            assertEquals(2,packets.size)
            assertEquals(packets.first(),packets.last())
            if (queue.flight != null) assertEquals("original",Json.parseToJsonElement(packets.first()).jsonObject.text("mutationId"))
            assertFalse(repo().list().single().available)
            assertEquals(record(queue),row)
        }
    }

    private fun historyEntry(id:Long=7,from:Long=9,actor:Long=7,mutation:String="original",
                             patches:List<SheetPatch> = listOf(patch),metadata:List<JsonObject> = listOf(group.metadata)) =
        buildJsonObject {
            put("id",id)
            put("fromVersion",from)
            put("version",from+1)
            put("authorUserId",actor)
            put("mutationId",mutation)
            put("patches",WireJson.encodeToJsonElement(patches))
            put("metadata",JsonArray(metadata))
        }

    private fun history(vararg entries:JsonObject)=Response(200,buildJsonObject {
        put("changes",JsonArray(entries.toList()))
    }.toString())

    @Test fun noDuplicateAfterLostConfirmationAndNoOverwriteOnConflict() = runTest {
        for (same in listOf(false,true)) {
            val reader = PriorStorage { listOf(record(PriorQueue(initial,9,emptyList(),flight))) }
            val repo = Recovery(reader,7,Transport { path,method,_ ->
                assertEquals("GET",method)
                if (path.endsWith("/history")) history(historyEntry())
                else sheet(10,if(same) after else buildJsonObject { put("name","Другой документ") })
            },Memory())
            val item = repo.list().single()
            if (same) { repo.synchronize(item); assertFalse(repo.list().single().available) }
            else assertEquals(409,assertFailsWith<Problem> { repo.synchronize(item) }.status)
        }
    }

    @Test fun laterEditsRequireAnExactHistoricalReceiptEvenForAnIdenticalVisibleResult()=runTest {
        val prior=record(PriorQueue(initial,9,emptyList(),flight))
        val remote=JsonObject(after+("other" to JsonPrimitive("Мастер")))
        for (invalid in listOf(history(), history(historyEntry(actor=8)),history(historyEntry(mutation="unrelated")),
                history(historyEntry(patches=emptyList())),history(historyEntry(metadata=emptyList())),
                history(historyEntry(from=8)),history(historyEntry(from=10)))) {
            for (document in listOf(remote,after)) {
                val reader=Recovery(PriorStorage { listOf(prior) },7,Transport { path,method,_ ->
                    assertEquals("GET",method)
                    if(path.endsWith("/history")) invalid else sheet(11,document)
                },Memory())
                assertEquals(409,assertFailsWith<Problem> { reader.synchronize(reader.list().single()) }.status)
                assertFalse(reader.list().single().synchronized)
            }
        }
    }

    @Test fun historyPaginationFindsOriginalReceiptWithoutOverwritingLaterValues()=runTest {
        val prior=record(PriorQueue(initial,9,emptyList(),flight))
        val reads=mutableListOf<String>()
        val reader=Recovery(PriorStorage { listOf(prior) },7,Transport { path,method,_ ->
            assertEquals("GET",method)
            reads.add(path)
            when(path) {
                "/api/char/hero" -> sheet(60,initial)
                "/api/char/hero/history" -> history(*(59L downTo 10L).map { historyEntry(it,it,8,"later-$it") }.toTypedArray())
                "/api/char/hero/history?before=10" -> history(historyEntry())
                else -> error(path)
            }
        },Memory())
        reader.synchronize(reader.list().single())
        assertTrue(reader.list().single().synchronized)
        assertEquals(3,reads.size)
    }

    @Test fun onlyIndependentUnsentFieldsCanFollowALostReceipt()=runTest {
        val revised=JsonObject(after+("other" to JsonPrimitive("Мастер")))
        val independent=PriorGroup(listOf(SheetPatch(path=sheetPath("values","notes"),value=JsonPrimitive("Заметка"))))
        val conflicting=PriorGroup(listOf(SheetPatch(path=sheetPath("other"),value=JsonPrimitive("Замена"))))
        val events=independent.copy(metadata=buildJsonObject { put("events",JsonArray(listOf(buildJsonObject {}))) })
        for(tail in listOf(independent,conflicting,events)) {
            val row=record(PriorQueue(initial,9,listOf(tail),flight))
            val writes=mutableListOf<SheetPacket>()
            val reader=Recovery(PriorStorage { listOf(row) },7,Transport { path,method,raw ->
                when {
                    path.endsWith("/history") -> history(historyEntry())
                    method=="GET" -> sheet(11,revised)
                    else -> {
                        val sent=WireJson.decodeFromString<SheetPacket>(requireNotNull(raw))
                        writes.add(sent)
                        Response(200,WireJson.encodeToString(SheetChange(11,12,sent.mutationId,sent.patches)))
                    }
                }
            },Memory())
            if(tail==independent) {
                reader.synchronize(reader.list().single())
                assertEquals(11L,writes.single().baseVersion)
                assertEquals(independent.patches,writes.single().patches)
                assertTrue(reader.list().single().synchronized)
            } else {
                assertEquals(409,assertFailsWith<Problem> { reader.synchronize(reader.list().single()) }.status)
                assertTrue(writes.isEmpty())
            }
        }
    }

    @Test fun receiptBelongsToExactSourceEvenWithSameKeyAndVersion() = runTest {
        val db=Memory()
        var row=record()
        val repo=Recovery(PriorStorage { listOf(row) },7,Transport { _,method,body ->
            if (method=="GET") sheet() else receipt(requireNotNull(body))
        },db)
        repo.synchronize(repo.list().single())
        assertFalse(repo.list().single().available)
        assertEquals("sha256:"+row.fingerprint,db.rows["recovery:completed:$key"])
        assertFalse(db.rows.values.any { it.contains("Алина") })
        row=record(unsent.copy(queue=listOf(group.copy(patches=listOf(patch.copy(value=JsonPrimitive("Море")))))))
        assertTrue(repo.list().single().available)
        db.rows["recovery:completed:$key"]="9"
        val older=repo.list().single()
        assertFalse(older.available)
        assertTrue(older.reason.orEmpty().contains("раньше"))
    }

    @Test fun activeRecordDoesNotBlockAnotherAndLockSurvivesUntilCancellation() = runTest {
        val row=record()
        val other=prior(key+"2",row.value).copy(active=true)
        var held=false
        val entered=CompletableDeferred<Unit>()
        val source=object: PriorStorage {
            override suspend fun read(account: Long) = listOf(row,other)
            override suspend fun reserve(key: String): () -> Unit {
                assertEquals(row.key,key)
                assertFalse(held)
                held=true
                return { held=false }
            }
        }
        val repo=Recovery(source,7,Transport { _,method,_ ->
            assertTrue(held)
            if (method=="GET") sheet() else { entered.complete(Unit);awaitCancellation() }
        },Memory())
        val list=repo.list()
        assertTrue(list.first().available)
        assertFalse(list.last().available)
        val job=launch { repo.synchronize(list.first()) }
        entered.await()
        assertTrue(held)
        job.cancelAndJoin()
        assertFalse(held)
    }

    @Test fun guardSourceAndLocalSheetAcrossNetworkRead() = runTest {
        for (case in listOf("prior","roll","sheet","completed")) {
            val db=Memory()
            var row=record()
            val repo=Recovery(PriorStorage { listOf(row) },7,Transport { _,method,_ ->
                assertEquals("GET",method)
                when (case) {
                    "prior" -> row=prior(key,row.value+" ")
                    "roll" -> db.rows["d20-roll:hero"]="unconfirmed"
                    "sheet" -> db.rows["sheet:hero"]="new draft"
                    "completed" -> db.rows["recovery:completed:$key"]="confirmed elsewhere"
                }
                sheet()
            },db)
            assertEquals(409,assertFailsWith<Problem> { repo.synchronize(repo.list().single()) }.status)
            assertFalse("recovery:attempt:$key" in db.rows)
            if (case=="completed") assertEquals("confirmed elsewhere",db.rows["recovery:completed:$key"])
        }
    }

    @Test fun sameBytesFromAnotherSourceNeedFreshConsent()=runTest {
        for (local in listOf(false,true)) {
            val original=record()
            var row=original.copy(key=if(local) key.replaceFirst("journal:","local:") else key,archived=true)
            val db=Memory()
            var writes=0
            val repo=Recovery(PriorStorage { listOf(row) },7,Transport { _,method,body ->
                if(method=="GET"){
                    row=row.copy(archived=false)
                    sheet()
                }else{
                    writes++
                    receipt(requireNotNull(body))
                }
            },db)
            val review=repo.list().single()
            assertEquals(if(local) "Копия резервной очереди" else "Копия журнала",review.sourceLabel)
            assertEquals(409,assertFailsWith<Problem> { repo.synchronize(review) }.status)
            assertEquals(0,writes)
            assertTrue(db.rows.isEmpty())
            val next=repo.list().single()
            assertFalse(next.archived)
            repo.synchronize(next)
            assertEquals(1,writes)
        }
    }

    @Test fun disappearingSourceAfterCommitDoesNotTurnSuccessIntoConflict()=runTest {
        val db=Memory()
        val source=record().copy(archived=true)
        var rows=listOf(source)
        val repo=Recovery(PriorStorage { rows },7,Transport { _,method,body ->
            if(method=="GET") sheet() else {
                rows=emptyList()
                receipt(requireNotNull(body))
            }
        },db)
        repo.synchronize(repo.list().single())
        assertEquals("sha256:"+source.fingerprint,db.rows["recovery:completed:$key"])
        assertNull(db.rows["recovery:attempt:$key"])
        assertTrue(repo.list().isEmpty())
    }

    @Test fun acceptedOldRecordCannotHideReplacementDuringFlight() = runTest {
        val db=Memory()
        var row=record()
        val previous=row.fingerprint
        val repo=Recovery(PriorStorage { listOf(row) },7,Transport { _,method,body ->
            if (method=="GET") sheet() else {
                row=record(unsent.copy(queue=listOf(group.copy(patches=listOf(patch.copy(value=JsonPrimitive("Море")))))))
                receipt(requireNotNull(body))
            }
        },db)
        assertEquals(409,assertFailsWith<Problem> { repo.synchronize(repo.list().single()) }.status)
        assertEquals("sha256:"+previous,db.rows["recovery:completed:$key"])
        assertFalse("recovery:attempt:$key" in db.rows)
        assertTrue(repo.list().single().available)
    }

    @Test fun checkpointFromPreviousVersionRetainsOriginalMutationId() = runTest {
        val db=Memory()
        val row=record()
        val pending=PriorQueue(initial,9,emptyList(),flight)
        db.rows["recovery:attempt:$key"]=buildJsonObject {
            put("source",row.value)
            put("queue",WireJson.encodeToJsonElement(pending))
        }.toString()
        val repo=Recovery(PriorStorage { listOf(row) },7,Transport { _,method,raw ->
            if (method=="GET") sheet() else {
                val packet=WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                assertEquals("original",packet.text("mutationId"))
                receipt(raw)
            }
        },db)
        repo.synchronize(repo.list().single())
        assertTrue(repo.list().single().synchronized)
    }

    @Test fun wrongFinalReceiptCannotMarkTheTransferComplete() = runTest {
        val db=Memory()
        val repo=Recovery(PriorStorage { listOf(record()) },7,Transport { _,method,raw ->
            if (method=="GET") sheet() else {
                val packet=WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                Response(200,buildJsonObject {
                    put("version",10);put("fromVersion",9);put("mutationId",packet.text("mutationId"))
                    put("patches",JsonArray(emptyList()))
                }.toString())
            }
        },db)
        assertEquals(409,assertFailsWith<Problem> { repo.synchronize(repo.list().single()) }.status)
        assertTrue(repo.list().single().available)
        assertTrue("recovery:attempt:$key" in db.rows)
        assertFalse("recovery:completed:$key" in db.rows)
    }

    @Test fun modifiedSourceAndInvalidPacketCannotBeReplayed() = runTest {
        var row = record()
        val repo = Recovery(PriorStorage { listOf(row) },7,Transport { _,_,_ -> error("no network") },Memory())
        val item = repo.list().single()
        row = record(unsent.copy(queue=listOf(group.copy(metadata=buildJsonObject {}))))
        assertFailsWith<Problem> { repo.synchronize(item) }
        row = record(PriorQueue(initial,9,emptyList(),flight.copy(packet=flight.packet.copy(baseVersion=8))))
        assertFalse(repo.list().single().available)
    }
}
