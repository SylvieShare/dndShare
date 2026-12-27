package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal class Memory : LocalStore {
    val rows = mutableMapOf<String, String>()
    override suspend fun read(key: String) = rows[key]
    override suspend fun replace(key: String, expected: String?, value: String?): Boolean {
        if (rows[key] != expected) return false
        if (value == null) rows.remove(key) else rows[key] = value
        return true
    }
    override suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String,String?>): Boolean {
        require(first.key != second.key)
        if (checks.any { rows[it.key]!=it.value }) return false
        if (rows[first.key] != first.expected || rows[second.key] != second.expected) return false
        for (change in listOf(first,second)) {
            if (change.value == null) rows.remove(change.key) else rows[change.key] = requireNotNull(change.value)
        }
        return true
    }
    override suspend fun clear(prefix: String) { rows.keys.removeAll { it.startsWith(prefix) } }
}

internal val alice = Response(200, """{"auth":true,"user":{"id":7,"login":"alice","roles":["ADMIN"]}}""")
private val guest = Response(200, """{"auth":false}""")
private val initial = CharacterSheet("DND5", 7, buildJsonObject {
    put("values", buildJsonObject { put("name", "Ада"); put("notes", "А") })
}, 8)
private val rename = listOf(SheetPatch(path = sheetPath("values", "name"), value = JsonPrimitive("Лина")))
private val note = listOf(SheetPatch(path = sheetPath("values", "notes"), value = JsonPrimitive("Б")))

internal suspend fun login(transport: Transport, memory: Memory): Pair<Client, Workspace> {
    val client = Client(transport, memory)
    client.account.restore()
    return client to client.workspace(client.account.state.value)
}

class ClientContractsTest {
    @Test fun registrationUsesCheckAuthAndDoesNotPersistPassword() = runTest {
        val db = Memory()
        val calls = mutableListOf<String>()
        val client = Client(Transport { path, method, _ ->
            calls.add("$method $path")
            if (method == "POST") Response(200, """{"id":7}""") else alice
        }, db)
        client.account.authenticate("alice", "local-test-value", true)
        assertEquals(listOf("POST /api/user/registration", "GET /api/user/checkAuth"), calls)
        assertTrue(client.account.state.value.admin)
        assertFalse(db.rows.values.any { it.contains("local-test-value") })
    }

    @Test fun missingCredentialsAreNotAccepted() = runTest {
        val db = Memory()
        val client = Client(Transport { _, _, _ -> guest }, db)
        val problem = assertFailsWith<Problem> { client.account.authenticate("test", "bad", false) }
        assertEquals(401, problem.status)
        assertNull(client.account.state.value.user)
        assertTrue(db.rows.isEmpty())
    }

    @Test fun expiryAndRevocationClearOnlyThisAccount() = runTest {
        val db = Memory()
        var now = 100L
        var online = true
        val network = Transport { _, _, _ -> if (online) alice else Response(0) }
        val account = Account(network, db) { now }
        account.restore()
        db.rows["account:7:chars"] = "[]"
        db.rows["account:9:chars"] = "[]"
        online = false
        val offline = Account(network, db) { now }
        offline.restore()
        assertTrue(offline.state.value.offline)
        assertEquals(7, offline.state.value.user?.id)
        now += 31L * 86400000
        val expired = Account(network, db) { now }
        expired.restore()
        assertNull(expired.state.value.user)
        assertEquals(setOf("account:9:chars"), db.rows.keys)
    }

    @Test fun logoutInvalidatesLateResponse() = runTest {
        val db = Memory()
        val started = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Response>()
        val (client, workspace) = login(Transport { path, _, _ ->
            when (path) {
                "/api/user/checkAuth" -> alice
                "/api/user/logout" -> Response(204)
                else -> { started.complete(Unit); reply.await() }
            }
        }, db)
        val operation = async { workspace.characters.list() }
        started.await()
        client.account.logout()
        reply.complete(Response(200, """{"chars":[]}"""))
        assertFailsWith<CancellationException> { operation.await() }
        assertTrue(db.rows.isEmpty())
    }

    @Test fun unauthorizedDoesNotLeaveCachedPrivateState() = runTest {
        val db = Memory()
        val (client, workspace) = login(Transport { path, _, _ ->
            if (path.endsWith("checkAuth")) alice else Response(401)
        }, db)
        db.rows["account:7:chars"] = "[]"
        assertFailsWith<Problem> { workspace.characters.list() }
        assertNull(client.account.state.value.user)
        assertTrue(db.rows.isEmpty())
    }

    @Test fun rejectedWriteRequiresConfirmedLossBeforeDeletingPendingSheet() = runTest {
        val db=Memory()
        var read=Response(200,WireJson.encodeToString(initial))
        val repo=login(Transport { path,method,_ ->
            when {
                path.endsWith("checkAuth") -> alice
                method=="PATCH" -> Response(403)
                else -> read
            }
        },db).second.characters
        repo.edit("sheet",repo.open("sheet"),rename)
        for (result in listOf(read,Response(0),Response(503))) {
            read=result
            assertFailsWith<Problem> { repo.flush("sheet") }
            assertTrue(requireNotNull(repo.cached("sheet")).pending)
            assertNotNull(db.rows["account:7:pending"])
        }
        read=Response(403)
        assertFailsWith<Problem> { repo.flush("sheet") }
        assertNull(repo.cached("sheet"))
        assertNull(db.rows["account:7:pending"])
        assertNotNull(db.rows["profile"])
    }

    @Test fun healthEventAndPatchSurviveRestartAsOnePacket() = runTest {
        val memory=Memory()
        val sheet=initial.copy(data=WireJson.parseToJsonElement("""{"values":{"hp":{"current":10,"temp":3,"max":12}}}""").jsonObject)
        val change=assertNotNull(sheet.healthChange(HealthOperation.Damage,8,12))
        val metadata=change.metadata("session")
        val sent=mutableListOf<JsonObject>()
        val network=Transport { path,method,body ->
            when {
                path.endsWith("checkAuth") -> alice
                method=="PATCH" -> {
                    val request=WireJson.parseToJsonElement(requireNotNull(body)).jsonObject
                    sent.add(request)
                    if (sent.size==1) Response(0) else
                        Response(200,WireJson.encodeToString(SheetChange(8,9,request.text("mutationId"),change.patches)))
                }
                else -> Response(200,WireJson.encodeToString(sheet))
            }
        }
        val repo=login(network,memory).second.characters
        repo.edit("hp",repo.open("hp"),change.patches,metadata)
        assertFailsWith<Problem> { repo.flush("hp") }
        val restored=login(network,memory).second.characters
        val saved=restored.flush("hp")
        assertFalse(saved.pending)
        assertEquals(2,sent.size)
        assertEquals(sent[0],sent[1])
        assertEquals(JsonArray(metadata),sent[0]["metadata"])
        assertEquals(2,sent[0]["patches"].arrayValue().size)
        val undo=restored.undo("hp",saved,false)
        assertEquals(listOf(buildJsonObject { put("action","undo") }),undo.draft.edits.single().metadata)
        val redo=restored.undo("hp",undo,true)
        assertEquals(listOf(buildJsonObject { put("action","redo") }),redo.draft.edits.last().metadata)
        assertEquals(saved.displayed.values,redo.displayed.values)
        assertEquals(sheet.values,undo.displayed.values)
    }

    @Test fun lostResponseReusesPacketAfterRestart() = runTest {
        val memory = Memory()
        val attempts = mutableListOf<String>()
        val api = Transport { path, method, body ->
            when {
                path.endsWith("checkAuth") -> alice
                method == "PATCH" -> {
                    assertTrue(memory.rows.getValue("account:7:sheet:test").contains("\"sending\":{"))
                    attempts.add(requireNotNull(body))
                    val id = WireJson.parseToJsonElement(body).jsonObject.text("mutationId")
                    if (attempts.size == 1) Response(0) else
                        Response(200, WireJson.encodeToString(SheetChange(8, 9, id, rename)))
                }
                else -> Response(200, WireJson.encodeToString(initial))
            }
        }
        val repo = login(api, memory).second.characters
        val before = repo.open("test")
        val edited = repo.edit("test", before, rename)
        assertEquals("Лина", edited.displayed.name)
        assertFailsWith<Problem> { repo.flush("test") }
        val recovered = login(api, memory).second.characters
        assertTrue(recovered.open("test").pending)
        val sent = recovered.flush("test")
        assertFalse(sent.pending)
        assertEquals("Лина", sent.displayed.name)
        assertEquals(attempts[0], attempts[1])
        assertEquals("Ада", recovered.undo("test", sent, false).displayed.name)
    }

    @Test fun staleEditorCannotOverwriteAnotherTab() = runTest {
        val db = Memory()
        val repo = login(Transport { path, _, _ -> if (path.endsWith("checkAuth")) alice else
            Response(200, WireJson.encodeToString(initial)) }, db).second.characters
        val before = repo.open("test")
        repo.edit("test", before, rename)
        assertFailsWith<Problem> { repo.edit("test", before, note) }
        assertEquals("Лина", repo.cached("test")?.displayed?.name)
    }

    @Test fun conflictKeepsDraftAndIndependentChangesRebase() = runTest {
        for (independent in listOf(false, true)) {
            var changed = false
            val remote = initial.copy(data = applySheetPatches(initial.data, if (independent) note else listOf(
                SheetPatch(path = sheetPath("values", "name"), value = JsonPrimitive("Ира")))), version = 9)
            val repo = login(Transport { path, method, body ->
                when {
                    path.endsWith("checkAuth") -> alice
                    method == "GET" -> Response(200, WireJson.encodeToString(if (changed) remote else initial))
                    !changed -> { changed = true; Response(409) }
                    else -> {
                        val packet = WireJson.parseToJsonElement(body!!).jsonObject
                        assertEquals("9", packet.text("baseVersion"))
                        Response(200, WireJson.encodeToString(SheetChange(9, 10, packet.text("mutationId"), rename)))
                    }
                }
            }, Memory()).second.characters
            repo.edit("test", repo.open("test"), rename)
            val out = repo.flush("test")
            assertEquals("Лина", out.displayed.name)
            if (independent) {
                assertEquals("Б", out.displayed.values.text("notes"))
                assertFalse(out.pending)
            } else {
                assertNotNull(out.draft.blocked)
                assertEquals("Ира", repo.discardConflict("test", out).displayed.name)
            }
        }
    }

    @Test fun resolvingConflictKeepsIndependentFieldsAndRechecksBothVersions() = runTest {
        for (keep in listOf(false, true)) {
            var server = initial
            val repo = login(Transport { path, method, _ -> when {
                path.endsWith("checkAuth") -> alice
                method == "PATCH" -> Response(409)
                else -> Response(200, WireJson.encodeToString(server))
            } }, Memory()).second.characters
            val renamed = repo.edit("id", repo.open("id"), rename)
            repo.edit("id", renamed, note)
            server = initial.copy(data = applySheetPatches(initial.data, listOf(
                SheetPatch(path = sheetPath("values", "name"), value = JsonPrimitive("Ира")))), version = 9)
            val blocked = repo.flush("id")
            val conflict = repo.review("id", blocked)
            assertFalse(conflict.finished)
            assertTrue(conflict.canKeep)
            assertEquals(JsonPrimitive("Ира"), conflict.differences.single().server)
            val result = conflict.choose(keep)
            assertTrue(result.finished)
            server = server.copy(version = 10)
            assertEquals(409, assertFailsWith<Problem> { repo.resolve("id", result) }.status)
            assertEquals(blocked, repo.cached("id"))
            val final = repo.resolve("id", repo.review("id", blocked).choose(keep))
            assertEquals(if (keep) "Лина" else "Ира", final.displayed.name)
            assertEquals("Б", final.displayed.values.text("notes"))
            assertTrue(final.pending)
            assertNull(final.draft.blocked)
            assertEquals(10, final.sheet.version)
        }
    }

    @Test fun resumeCatalogueThenApplyTombstonesAndVisibility() = runTest {
        val db = Memory()
        val seen = mutableListOf<String>()
        val first = SyncPage(1, listOf(SyncEntry(12, 1, "x", false, CatalogueItem(12, 2, "Ёж", "Hedgehog",
            compatibility = listOf(Compatibility(1, "native"))))), HandbookMetadata(), true, true, "next+", serverTime = "x")
        val last = SyncPage(1, emptyList(), full = true, hasMore = false, cursor = "delta", visibleIds = listOf(12), serverTime = "x")
        val api = Transport { path, _, _ ->
            seen.add(path)
            when {
                seen.size == 2 -> Response(0)
                path.contains("cursor=next%2B") -> Response(200, WireJson.encodeToString(last))
                path.contains("cursor=delta") -> Response(200, WireJson.encodeToString(last.copy(full = false,
                    visibleIds = emptyList(), entries = listOf(SyncEntry(12, 2, "x", true)))))
                else -> Response(200, WireJson.encodeToString(first))
            }
        }
        val catalogue = Catalogue(api, db)
        assertFailsWith<Problem> { catalogue.sync(1) }
        assertNull(catalogue.offline(1))
        val snapshot = Catalogue(api, db).sync(1)
        assertEquals(seen[1], seen[2])
        assertEquals(12L, snapshot.filter(1, null, "еж").single().id)
        assertEquals(12L, snapshot.filter(1, 2, "hedge").single().id)
        assertTrue(snapshot.filter(2, null, "").isEmpty())
        assertTrue(catalogue.sync(1).entries.isEmpty())
        assertTrue(catalogue.offline(1)!!.entries.isEmpty())
    }

    @Test fun pendingSheetBlocksLogoutAndResumesWithoutOpeningEditor() = runTest {
        val db = Memory()
        var loggedOut = false
        val network = Transport { path, method, raw ->
            when {
                path.endsWith("checkAuth") -> alice
                path.endsWith("logout") -> { loggedOut = true; Response(204) }
                method == "PATCH" -> {
                    val packet = WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                    Response(200, WireJson.encodeToString(SheetChange(8, 9, packet.text("mutationId"), note)))
                }
                else -> Response(200, WireJson.encodeToString(initial))
            }
        }
        val (client, workspace) = login(network, db)
        val repo = workspace.characters
        repo.edit("sheet", repo.open("sheet"), note)
        assertFailsWith<Problem> { client.account.logout() }
        assertFalse(loggedOut)
        val (restored, again) = login(network, db)
        again.characters.retryPending(except = "sheet")
        assertTrue(again.characters.cached("sheet")!!.pending)
        again.characters.retryPending()
        val saved = again.characters.cached("sheet")!!
        assertFalse(saved.pending)
        assertEquals("Б", saved.sheet.values.text("notes"))
        restored.account.logout()
        assertTrue(loggedOut)
        assertTrue(db.rows.isEmpty())
    }

    @Test fun unavailableDictionaryDoesNotHideCollections() = runTest {
        val db = Memory()
        var online = true
        val api = Catalogue(Transport { path, _, _ ->
            when {
                path.contains("item-types") -> Response(200, """{"types":[{"id":8,"name":"Расы"}]}""")
                online -> Response(200, """{"sources":[],"items":[{"id":1,"name":"Примеры"}]}""")
                else -> Response(0)
            }
        }, db)
        val context = GameContext(1, "DND5e", 1, "2014")
        assertEquals(1, api.index(context).dictionaries.size)
        online = false
        val cached = api.index(context)
        assertEquals("Расы", cached.types.single().name)
        assertEquals("Примеры", cached.dictionaries.single().name)
    }

    @Test fun repeatCheckKeepsTheWorkspaceUntilExpiry() = runTest {
        val db = Memory()
        var now = 0L
        var online = true
        val account = Account(Transport { _, _, _ -> if (online) alice else Response(0) }, db) { now }
        account.restore()
        val revision = account.state.value.revision
        account.restore()
        assertEquals(revision, account.state.value.revision)
        online = false
        now += 31L * 86400000
        account.restore()
        assertNull(account.state.value.user)
        assertTrue(account.state.value.offline)
        assertNotEquals(revision, account.state.value.revision)
    }

    @Test fun selectorPatchOmitsRemovedValue() {
        val packet = SheetPacket(7, "mutation", listOf(SheetPatch("remove", sheetPath("values", "x"))))
        assertFalse(packet.payload()["patches"]!!.jsonArray.first().jsonObject.containsKey("value"))
    }
}
