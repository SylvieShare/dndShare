package ru.dndshare.data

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
    private fun record(queue: PriorQueue = unsent) = PriorRecord(key,WireJson.encodeToString(queue))
    private fun sheet(version: Long = 9,data: JsonObject = initial,owner: Long = 7) =
        Response(200,WireJson.encodeToString(CharacterSheet("DND5",owner,data,version)))
    private fun receipt(raw: String): Response {
        val packet = WireJson.parseToJsonElement(raw).jsonObject
        return Response(200,buildJsonObject {
            put("version",10);put("fromVersion",9);put("mutationId",packet.text("mutationId"))
            put("patches",packet.getValue("patches"))
        }.toString())
    }

    @Test fun onlyCurrentAccountAndKnownDocumentShapes() = runTest {
        val encoded = record().value
        val rows = listOf(record().copy(value=WireJson.encodeToString(encoded)),
            PriorRecord(priorPrefix + "character:70:hero","{}"),
            PriorRecord(priorPrefix + "7:map:../invalid","{}"),PriorRecord("identity","{}"),
            PriorRecord(priorPrefix + "encounter:7:room","invalid"))
        val reader = PriorStorage { rows }
        val service = Recovery(reader,7,Transport { _,_,_ -> error("Should not send while inspecting") },Memory())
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

    @Test fun noDuplicateAfterLostConfirmationAndNoOverwriteOnConflict() = runTest {
        for (same in listOf(false,true)) {
            val reader = PriorStorage { listOf(record(PriorQueue(initial,9,emptyList(),flight))) }
            val repo = Recovery(reader,7,Transport { _,method,_ ->
                assertEquals("GET",method)
                sheet(10,if(same) after else buildJsonObject { put("name","Другой документ") })
            },Memory())
            val item = repo.list().single()
            if (same) { repo.synchronize(item); assertFalse(repo.list().single().available) }
            else assertEquals(409,assertFailsWith<Problem> { repo.synchronize(item) }.status)
        }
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
