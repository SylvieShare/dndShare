package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*

class MapDeliveryTest {
    private val scene = newMapDocument(12, 9)
    private fun map(name: String = "Дом", revision: Int = 1, owned: Boolean = true, doc: JsonObject = scene) =
        Response(200, buildJsonObject {
            put("id", "room"); put("name", name); put("revision", revision); put("owned", owned); put("document", doc)
        }.toString())

    private fun receipt(body: String): Response {
        val p = WireJson.parseToJsonElement(body).jsonObject
        return Response(200, buildJsonObject {
            put("fromVersion", p.getValue("baseVersion"))
            put("version", p.getValue("baseVersion").jsonPrimitive.long + 1)
            put("mutationId", p.getValue("mutationId"))
            put("patches", p.getValue("patches"))
        }.toString())
    }

    private fun SavedMap.place(): SavedMap {
        val model = TileModel("a", "Мост", "floor", 1, 2)
        return copy(draft = draft.place(model, mapOf("a" to model), 1, 2, 90))
    }

    @Test fun offlineDraftIsNotSentWithoutConsentAndBlocksLogout() = runTest {
        val db = Memory()
        var online = true
        var sent = 0
        val api = Transport { path, method, _ -> when {
            !online -> Response(0)
            path.endsWith("checkAuth") -> alice
            method == "PATCH" -> { sent++; Response(500) }
            else -> map()
        } }
        val (client, workspace) = login(api, db)
        val before = workspace.maps.open("room")
        val edited = before.place().copy(title = "Река")
        workspace.maps.stage(before, edited)
        assertEquals(409, assertFailsWith<Problem> { client.account.logout() }.status)
        online = false
        val (restored,local) = login(api, db)
        val next=local.maps
        assertEquals(edited, next.open("room"))
        assertEquals(setOf("room"), next.pendingIds())
        online = true
        next.retryPending()
        assertEquals(0, sent)
        assertEquals(0,assertFailsWith<Problem> { next.discard(edited) }.status)
        restored.account.restore()
        val verified=restored.workspace(restored.account.state.value).maps
        verified.retryPending()
        assertEquals(0,sent)
        assertFalse(verified.discard(edited).dirty)
        assertTrue(verified.pendingIds().isEmpty())
    }

    @Test fun explicitlyQueuedMapNeedsFreshAuthenticationBeforeDelivery()=runTest {
        val db=Memory()
        val seed=login(Transport { path,_,_->if(path.endsWith("checkAuth")) alice else map() },db).second
        val base=seed.maps.open("room")
        val draft=base.place()
        seed.maps.stage(base,draft)
        val calls=mutableListOf<String>()
        var connected=false
        val (client,offline)=login(Transport { path,method,body ->
            calls.add(path)
            when {
                path.endsWith("checkAuth") -> if (connected) alice else Response(0)
                method=="PATCH" -> receipt(requireNotNull(body))
                else -> Response(503)
            }
        },db)
        connected=true
        offline.maps.retryPending()
        assertNull(offline.maps.cached("room")!!.sending)
        assertEquals(0,assertFailsWith<Problem> { offline.maps.save(draft) }.status)
        assertNotNull(offline.maps.cached("room")!!.sending)
        assertEquals(listOf("/api/user/checkAuth"),calls)
        client.account.restore()
        val live=client.workspace(client.account.state.value)
        live.maps.retryPending()
        live.maps.retryPending()
        assertEquals(listOf("/api/user/checkAuth","/api/user/checkAuth","/api/maps/room"),calls)
        assertNull(live.maps.cached("room")!!.sending)
        assertFalse(live.maps.cached("room")!!.dirty)
    }

    @Test fun interruptedSendSurvivesProcessRestartWithSameMutation() = runTest {
        val db = Memory()
        val packets = mutableListOf<String>()
        val api = Transport { path, method, body -> when {
            path.endsWith("checkAuth") -> alice
            method == "PATCH" -> {
                assertTrue(db.rows.getValue("account:7:map:room").contains("\"sending\":{"))
                packets.add(requireNotNull(body))
                if (packets.size == 1) Response(0) else receipt(body)
            }
            else -> map()
        } }
        val repo = login(api, db).second.maps
        val first = repo.open("room")
        val draft = first.place().copy(title = "Зал")
        repo.stage(first, draft)
        assertEquals(0, assertFailsWith<Problem> { repo.save(draft) }.status)
        val restored = login(api, db).second.maps
        restored.retryPending("room")
        assertEquals(1, packets.size)
        restored.retryPending()
        assertEquals(2, packets.size)
        assertEquals(packets.first(), packets.last())
        val result = restored.cached("room")!!
        assertFalse(result.dirty)
        assertEquals("Зал", result.title)
        assertEquals(1, result.draft.document.getValue("tiles").jsonArray.size)
        assertEquals("2", result.draft.remote.text("revision"))
        assertTrue(restored.pendingIds().isEmpty())
    }

    @Test fun simultaneousEditsAndRevokedAccess() = runTest {
        val db = Memory()
        var response = map()
        val api = Transport { path, _, _ -> if (path.endsWith("checkAuth")) alice else response }
        val repo = login(api, db).second.maps
        val first = repo.open("room")
        val second = first.place()
        repo.stage(first, second)
        assertEquals(409, assertFailsWith<Problem> { repo.stage(first, first.copy(title = "Конфликт")) }.status)
        response = Response(403)
        assertFailsWith<Problem> { repo.open("room") }
        assertNull(repo.cached("room"))
        response = map(owned = false)
        val foreign = repo.open("room")
        assertFalse(foreign.editable)
        assertNull(repo.cached("room"))
        assertFailsWith<IllegalArgumentException> { repo.stage(foreign, foreign.copy(title = "Чужая")) }
    }

    @Test fun conflictSeparatesIndependentRenameFromCompetingScenes() = runTest {
        for (different in listOf(false, true)) {
            var server = map()
            val api = Transport { path, method, _ -> when {
                path.endsWith("checkAuth") -> alice
                method == "PATCH" -> Response(409)
                else -> server
            } }
            val repo = login(api, Memory()).second.maps
            val before = repo.open("room")
            val local = before.place()
            repo.stage(before, local)
            server = map("Двор", 2, doc = if (different) newMapDocument(15, 15) else scene)
            val result = repo.save(local)
            assertEquals(different, result.conflict)
            assertNull(result.sending)
            assertEquals(if (different) "Дом" else "Двор", result.title)
            assertEquals(local.draft.document, result.draft.document)
            assertEquals(result, repo.cached("room"))
        }
    }

    @Test fun remoteGridAndLocalPlacementSurviveOneExplicitRetry()=runTest {
        var server=map()
        var writes=0
        val api=Transport { path,method,body -> when {
            path.endsWith("checkAuth") -> alice
            method=="PATCH" -> if (++writes==1) Response(409) else receipt(requireNotNull(body))
            else -> server
        } }
        val repo=login(api,Memory()).second.maps
        val before=repo.open("room")
        val edited=before.place()
        repo.stage(before,edited)
        server=map("Двор",2,doc=before.draft.grid(false).document)
        val merged=repo.save(edited)
        assertFalse(merged.conflict)
        assertTrue(merged.dirty)
        assertEquals(1,writes)
        assertEquals(2L,merged.packet().baseVersion)
        val sent=repo.save(merged)
        assertEquals("Двор",sent.title)
        assertEquals(edited.draft.document["tiles"],sent.draft.document["tiles"])
        assertEquals(JsonPrimitive(false),sent.draft.document["grid"]!!.jsonObject["visible"])
        assertFalse(sent.dirty)
        assertEquals(2,writes)
    }

    @Test fun reviewRequiresEveryChoiceAndRejectsAnotherChangeOrStaleWindow()=runTest {
        val db=Memory()
        var server=map()
        var writes=0
        val api=Transport { path,method,body -> when {
            path.endsWith("checkAuth") -> alice
            method=="PATCH" -> if (++writes==1) Response(409) else receipt(requireNotNull(body))
            else -> server
        } }
        val repo=login(api,db).second.maps
        val before=repo.open("room")
        val edited=before.place().copy(title="Берег")
        repo.stage(before,edited)
        val other=JsonObject(newMapDocument(15,15)+("tags" to JsonArray(listOf(JsonPrimitive("туман")))))
        server=map("Двор",2,doc=other)
        val pending=repo.save(edited)
        assertTrue(pending.conflict)
        val restarted=login(api,db).second.maps
        val pair=restarted.review(restarted.open("room"))
        val choices=mapOf(MapPart.Title to MapSource.Server,MapPart.Scene to MapSource.Device)
        assertEquals(choices.keys,pair.conflicts.toSet())
        assertFailsWith<IllegalArgumentException>{ restarted.resolve(pair,emptyMap()) }
        server=map("Порт",3,doc=other)
        assertEquals(409,assertFailsWith<Problem>{ restarted.resolve(pair,choices) }.status)
        assertEquals(pending,repo.cached("room"))
        val actual=repo.review(pending)
        val result=repo.resolve(actual,choices)
        assertEquals("Порт",result.title)
        assertEquals(edited.draft.document["tiles"],result.draft.document["tiles"])
        assertEquals(other["tags"],result.draft.document["tags"])
        assertEquals(JsonPrimitive(12),result.draft.document["width"])
        assertFalse(result.conflict)
        assertEquals(1,writes)
        assertEquals(409,assertFailsWith<Problem>{ restarted.resolve(actual,choices) }.status)
        assertEquals(3L,result.packet().baseVersion)
        assertFalse(repo.save(result).dirty)
        assertEquals(2,writes)
    }

    @Test fun cameraAndTagChoicesAreIndependentAndServerOnlyResolutionDoesNotQueueWrites()=runTest {
        val original=SavedMap(MapDraft(WireJson.parseToJsonElement(map().body).jsonObject))
        fun choice(label:String,position:Float):MapDraft {
            val view=SceneView(Vertex(position,5f,4f),Vertex(3f,0f,1f),Vertex(0f,1f,0f),4f,1f)
            return original.draft.tags(listOf(label)).change(scene.saveCamera("Обзор",view))
        }
        val my=original.copy(draft=choice("Маяк",2f),conflict=true)
        val serverDoc=choice("Берег",4f).document
        val remote=SavedMap(MapDraft(WireJson.parseToJsonElement(map(revision=2,doc=serverDoc).body).jsonObject))
        val review=MapReview(my,remote)
        assertEquals(setOf(MapPart.Tags,MapPart.Cameras),review.conflicts.toSet())
        val result=review.resolve(mapOf(MapPart.Tags to MapSource.Server,MapPart.Cameras to MapSource.Device))
        assertEquals(serverDoc["tags"],result.draft.document["tags"])
        assertEquals(my.draft.document["cameras"],result.draft.document["cameras"])
        val clean=review.resolve(review.conflicts.associateWith { MapSource.Server })
        assertFalse(clean.dirty)
        assertEquals(remote,clean)
    }

    @Test fun autoSaveNeedsConsentAndDoesNotConvertExistingDrafts() = runTest {
        val db=Memory()
        var writes=0
        val api=Transport { path,method,body -> when {
            path.endsWith("checkAuth") -> alice
            method=="PATCH" -> { writes++;receipt(requireNotNull(body)) }
            else -> map()
        } }
        val repo=login(api,db).second.maps
        val original=repo.open("room")
        val edited=original.place()
        repo.stage(original,edited)
        assertFalse(repo.autoSave("room"))
        assertFailsWith<IllegalArgumentException> { repo.setAutoSave(edited,true) }
        assertEquals(409,assertFailsWith<Problem> { repo.save(edited,automatic=true) }.status)
        assertEquals(edited,repo.cached("room"))
        val clean=repo.discard(edited)
        repo.setAutoSave(clean,true)
        assertTrue(repo.autoSave("room"))
        assertFalse(repo.autoSave("another"))
        val draft=clean.place()
        repo.stage(clean,draft)
        val concurrent=login(api,db).second.maps
        assertTrue(concurrent.autoSave("room"))
        concurrent.retryPending()
        concurrent.setAutoSave(draft,false)
        assertEquals(409,assertFailsWith<Problem> { repo.save(draft,automatic=true) }.status)
        assertEquals(0,writes)
        assertEquals(draft,repo.cached("room"))
        assertEquals(setOf("room"),repo.pendingIds())
        val saved=repo.save(draft)
        assertFalse(saved.dirty)
        repo.setAutoSave(saved,true)
        val renamed=saved.copy(title="Лагерь")
        repo.stage(saved,renamed)
        val result=repo.save(renamed,automatic=true)
        assertEquals(2,writes)
        assertEquals("Лагерь",result.title)
        assertEquals("3",result.draft.remote.text("revision"))
    }

    @Test fun oversizedAutoSaveReturnsToPrivateDraftWithoutRetry() = runTest {
        var writes=0
        val api=Transport { path,method,_ -> when {
            path.endsWith("checkAuth") -> alice
            method=="PATCH" -> { writes++;Response(413) }
            else -> map()
        } }
        val repo=login(api,Memory()).second.maps
        val first=repo.open("room")
        repo.setAutoSave(first,true)
        val changed=first.place()
        repo.stage(first,changed)
        assertEquals(413,assertFailsWith<Problem> { repo.save(changed,automatic=true) }.status)
        assertEquals(changed,repo.cached("room"))
        repo.retryPending()
        assertEquals(1,writes)
        assertEquals(setOf("room"),repo.pendingIds())
    }
}
