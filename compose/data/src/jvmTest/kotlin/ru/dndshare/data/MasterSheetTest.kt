package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class MasterSheetTest {
    private val db = Memory()
    private var sheet = CharacterSheet("DND5", 8, buildJsonObject {
        put("values", buildJsonObject { put("name", "Ада"); put("notes", "А") })
    }, 3, publicVisible = true)
    private var room = "table"
    private var role = "gm"
    private var member = "hero"
    private var canOpen = true
    private var status = 200
    private val writes = mutableListOf<String>()
    private val rolls = mutableListOf<String>()
    private val rename = listOf(SheetPatch(path = sheetPath("values", "name"), value = JsonPrimitive("Лина")))
    private suspend fun workspace() = login(Transport { path, method, raw ->
        when (path) {
            "/api/user/checkAuth" -> alice
            "/api/sessions/table" -> Response(status, WireJson.encodeToString(SessionView(
                Campaign(room, "Игра", "active"), role, participants = listOf(buildJsonObject {
                    put("charUuid", member); put("canOpenSheet", canOpen)
                }))))
            "/api/char/hero" -> Response(200, WireJson.encodeToString(sheet))
            "/api/char/hero/history?before=8" -> Response(200, """{"changes":[{"id":7}]}""")
            "/api/char/hero/red-roll" -> {
                assertEquals("POST",method)
                rolls += requireNotNull(raw)
                if (rolls.size == 1) {
                    sheet = sheet.copy(version = sheet.version + 1)
                    Response(0)
                } else Response(200,"""{"version":4,"roll":{"title":"Проверка","total":12}}""")
            }
            "/api/char/hero/data" -> {
                assertEquals("PATCH", method)
                val packet = WireJson.parseToJsonElement(requireNotNull(raw)).jsonObject
                writes += raw
                if (packet["baseVersion"] != JsonPrimitive(sheet.version)) Response(409)
                else {
                    val patches = WireJson.decodeFromJsonElement<List<SheetPatch>>(packet.getValue("patches"))
                    sheet = sheet.copy(data = applySheetPatches(sheet.data, patches), version = sheet.version + 1)
                    Response(200, WireJson.encodeToString(SheetChange(sheet.version - 1, sheet.version,
                        packet.text("mutationId"), patches)))
                }
            }
            else -> fail("Unexpected $method $path")
        }
    }, db).second

    @Test fun publicLinkAndMismatchedGrantsAreReadOnly() = runTest {
        val repo = workspace().characters
        val public = repo.open("hero")
        assertFailsWith<IllegalArgumentException> { repo.edit("hero", public, rename) }
        suspend fun denied() {
            val grant = repo.masterSheet("hero", "table")
            assertEquals(403, assertFailsWith<Problem> { grant.open() }.status)
            assertTrue(grant.revoked.value)
        }
        role = "player"; denied()
        role = "gm"; member = "different"; denied()
        member = "hero"; room = "other"; denied()
        room = "table"; canOpen = false; denied()
        assertTrue(writes.isEmpty())
        assertNull(repo.cached("hero"))
    }

    @Test fun rebaseUndoHistoryAndOwnerOnlyOperations() = runTest {
        val personal = workspace().characters
        val baseline = db.rows.toMap()
        val grant = personal.masterSheet("hero", "table")
        val before = grant.open()
        val repo = grant.repository(before.sheet)
        assertEquals("table", repo.masterSession)
        assertEquals(1, repo.history("hero", 8).size)
        assertEquals(403, assertFailsWith<Problem> { repo.visibility("hero", false) }.status)
        val other = listOf(SheetEvent("test","event",buildJsonObject {})).eventMetadata("other")
        assertEquals(403, assertFailsWith<Problem> { repo.edit("hero",before,rename,other) }.status)
        repo.edit("hero", before, rename)
        sheet = sheet.copy(version = 4, data = applySheetPatches(sheet.data,
            listOf(SheetPatch(path = sheetPath("values", "notes"), value = JsonPrimitive("Б")))))
        val saved = repo.flush("hero")
        assertEquals(2, writes.size)
        assertEquals("Лина", saved.displayed.values.text("name"))
        assertEquals("Б", saved.displayed.values.text("notes"))
        repo.undo("hero", saved, false)
        assertEquals("Ада", repo.flush("hero").displayed.values.text("name"))
        assertEquals(baseline, db.rows)
    }

    @Test fun sameFieldConflictDoesNotOverwritePlayer() = runTest {
        val grant = workspace().characters.masterSheet("hero", "table")
        val before = grant.open()
        val repo = grant.characters
        repo.edit("hero", before, rename)
        sheet = sheet.copy(version = 4, data = applySheetPatches(sheet.data,
            listOf(SheetPatch(path = sheetPath("values", "name"), value = JsonPrimitive("Игрок")))))
        val blocked = repo.flush("hero")
        assertTrue(assertNotNull(blocked.draft.blocked).contains("пока лист открыт"))
        assertEquals(1, writes.size)
        assertEquals("Игрок", repo.discardConflict("hero", blocked).sheet.values.text("name"))
        assertEquals(1, writes.size)
    }

    @Test fun revokedWhilePendingDoesNotRetryAsOwnerOrKeepForeignCopy() = runTest {
        val personal = workspace().characters
        val grant = personal.masterSheet("hero", "table")
        val before = grant.open()
        val repo = grant.characters
        repo.edit("hero", before, rename)
        status = 0
        assertEquals(0, assertFailsWith<Problem> { repo.flush("hero") }.status)
        assertTrue(repo.cached("hero")!!.pending)
        status = 200
        role = "player"
        assertEquals(403, assertFailsWith<Problem> { repo.flush("hero") }.status)
        assertTrue(grant.revoked.value)
        assertNull(repo.cached("hero"))
        assertNull(personal.cached("hero"))
        personal.retryPending()
        assertTrue(writes.isEmpty())
    }

    @Test fun rosterRemovalErasesUnsentForeignChangesWithoutWaitingForNextWrite() = runTest {
        val personal=workspace().characters
        val grant=personal.masterSheet("hero","table")
        val saved=grant.open()
        grant.characters.edit("hero",saved,rename)
        val frame=LiveSession(participants=listOf(buildJsonObject {
            put("charUuid","hero");put("canOpenSheet",true);put("version",4)
        }),connected=true)
        assertEquals(4L,grant.observe(frame))
        assertNull(grant.observe(LiveSession(reconnecting=true)))
        assertTrue(assertNotNull(grant.characters.cached("hero")).pending)
        assertFailsWith<Problem> { grant.observe(frame.copy(participants=emptyList())) }
        assertTrue(grant.revoked.value)
        assertNull(grant.characters.cached("hero"))
        assertNull(personal.cached("hero"))
        assertTrue(writes.isEmpty())
    }

    @Test fun roleLossDoesNotSignOutTheMaster() = runTest {
        val personal = workspace().characters
        val grant = personal.masterSheet("hero", "table")
        grant.open()
        status = 401
        assertEquals(403, assertFailsWith<Problem> { grant.verify() }.status)
        assertTrue(grant.revoked.value)
        assertEquals("Ада", personal.open("hero").sheet.values.text("name"))
    }

    @Test fun alternateSystemsUseAnEphemeralGrantAndCannotChangeTheirBinding() = runTest {
        val personal = workspace().characters
        val baseline = db.rows.toMap()
        for ((system,field) in listOf("VTM20" to "char_name", "CYBERPUNK_RED" to "identity")) {
            sheet = sheet.copy(templateName = system, data = buildJsonObject {
                putJsonObject("values") {
                    if (field == "identity") putJsonObject(field) { put("handle", "Ада") }
                    else put(field,"Ада")
                }
            })
            val grant = personal.masterSheet("hero","table")
            val before = grant.open()
            val repo = grant.repository(before.sheet)
            assertEquals("table",repo.masterSession)
            val path = if (field == "identity") sheetPath("values",field,"handle") else sheetPath("values",field)
            repo.edit("hero",before,listOf(SheetPatch(path = path,value = JsonPrimitive("Лина"))))
            assertEquals("Лина",repo.flush("hero").sheet.name)
            assertNull(personal.cached("hero"))
            sheet = sheet.copy(templateName = "DND5")
            assertEquals(403,assertFailsWith<Problem> { grant.open() }.status)
            assertTrue(grant.revoked.value)
            assertNull(repo.cached("hero"))
            assertEquals(baseline,db.rows)
        }
    }

    @Test fun redRollRetriesTheSamePacketInTheGrantedRoomOnly() = runTest {
        sheet = sheet.copy(templateName = "CYBERPUNK_RED")
        val personal = workspace().characters
        val baseline = db.rows.toMap()
        val grant = personal.masterSheet("hero","table")
        grant.open()
        assertEquals(403,assertFailsWith<Problem> {
            grant.performRedRoll(buildJsonObject { put("sessionUuid","other") })
        }.status)
        assertTrue(rolls.isEmpty())
        assertEquals(0,assertFailsWith<Problem> {
            grant.performRedRoll(buildJsonObject { put("title","Проверка") })
        }.status)
        assertTrue(grant.rollPending.value)
        assertEquals("table",assertNotNull(grant.pendingRedRoll()).text("sessionUuid"))
        val (result,updated) = grant.performRedRoll(null)
        assertEquals(4L,updated.sheet.version)
        assertEquals(JsonPrimitive(12),result["total"])
        assertEquals(2,rolls.size)
        assertEquals(rolls.first(),rolls.last())
        assertFalse(grant.rollPending.value)
        assertNull(grant.pendingRedRoll())
        assertEquals(baseline,db.rows)
    }

    @Test fun mismatchedLiveTemplateRevokesEvenBeforeTheNextEdit() = runTest {
        val grant = workspace().characters.masterSheet("hero","table")
        grant.open()
        val participant = buildJsonObject {
            put("charUuid","hero"); put("canOpenSheet",true); put("templateName","CYBERPUNK_RED")
        }
        assertFailsWith<Problem> { grant.observe(LiveSession(participants=listOf(participant),connected=true)) }
        assertTrue(grant.revoked.value)
        assertNull(grant.characters.cached("hero"))
    }

    @Test fun revocationDiscardsAnUnconfirmedRedRoll() = runTest {
        sheet = sheet.copy(templateName = "CYBERPUNK_RED")
        val personal = workspace().characters
        val grant = personal.masterSheet("hero","table")
        grant.open()
        assertFailsWith<Problem> { grant.performRedRoll(buildJsonObject { put("title","Проверка") }) }
        role = "player"
        assertFailsWith<Problem> { grant.performRedRoll(null) }
        assertEquals(1,rolls.size)
        assertTrue(grant.revoked.value)
        assertFalse(grant.rollPending.value)
        assertNull(grant.pendingRedRoll())
        assertNull(personal.cached("hero"))
    }

    @Test fun ownerKeepsDurableQueueEvenWithSessionLink() = runTest {
        sheet = sheet.copy(userId = 7)
        val personal = workspace().characters
        val grant = personal.masterSheet("hero", "table")
        val before = grant.open()
        assertSame(personal, grant.repository(before.sheet))
        personal.edit("hero", before, rename)
        assertTrue(personal.cached("hero")!!.pending)
    }
}
