package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class InvitationTest {
    private val hero = Character(27,"hero",buildJsonObject {},sourceVersionId=1)
    private val invite = Invitation("table","Маяк",sourceVersionId=2)
    private val old = CharacterSession("old","Караван")
    private val destination = CharacterSession("table","Маяк")

    private class Desk {
        var current: CharacterSession? = null
        var status = 204
        var contender: CharacterSession? = null
        val writes = mutableListOf<JsonObject>()
        val network = Transport { path,method,raw ->
            when {
                path.endsWith("checkAuth") -> alice
                path=="/api/char/hero/sessions" -> Response(200,WireJson.encodeToString(mapOf("sessions" to listOfNotNull(current))))
                path=="/api/sessions/table/join" && method=="POST" -> {
                    writes += Json.parseToJsonElement(requireNotNull(raw)).jsonObject
                    when (status) {
                        204,0 -> current = CharacterSession("table","Маяк")
                        409 -> current = contender
                    }
                    Response(status)
                }
                else -> Response(404)
            }
        }
        suspend fun client() = login(network,Memory()).second.invitations
    }

    @Test fun transferIsBoundToOneCharacterAndOnePriorMembership() = runTest {
        val desk=Desk()
        desk.current=old
        val repo=desk.client()
        val first=assertNotNull(repo.join(invite,hero))
        assertEquals(old,first.from)
        assertFailsWith<IllegalArgumentException> { repo.join(invite.copy(uuid="other"),hero,first) }
        assertFailsWith<IllegalArgumentException> { repo.join(invite,hero.copy(id=20),first) }
        desk.current=CharacterSession("other","Замок")
        val second=assertNotNull(repo.join(invite,hero,first))
        assertEquals(desk.current,second.from)
        assertTrue(desk.writes.isEmpty())
        assertNull(repo.join(invite,hero,second))
        assertNull(repo.join(invite,hero))
        assertEquals(JsonPrimitive(true),desk.writes.single()["replaceExisting"])
        assertEquals("other",desk.writes.single().text("expectedSessionUuid"))
        assertEquals(destination,desk.current)
    }

    @Test fun conflictRequiresASeparateApprovalAndDroppedResponseDoesNotMoveTwice() = runTest {
        val desk=Desk()
        desk.contender=old
        desk.status=409
        val repo=desk.client()
        val transfer=assertNotNull(repo.join(invite,hero))
        assertEquals(JsonPrimitive(false),desk.writes.single()["replaceExisting"])
        assertEquals(old,transfer.from)
        desk.status=0
        assertNull(repo.join(invite,hero,transfer))
        assertEquals(destination,desk.current)
        assertNull(repo.join(invite,hero))
        assertEquals(2,desk.writes.size)
    }

    @Test fun sameSourceAfterConflictDoesNotLoopTheApprovalDialog() = runTest {
        val desk=Desk()
        desk.current=old
        desk.status=409
        desk.contender=old
        val repo=desk.client()
        val first=assertNotNull(repo.join(invite,hero))
        val conflict=assertFailsWith<Problem> { repo.join(invite,hero,first) }
        assertEquals(409,conflict.status)
        assertContains(conflict.explanation(),old.name)
        assertContains(conflict.explanation(),"передачи предметов")
        assertEquals(1,desk.writes.size)
        desk.status=204
        val retry=assertNotNull(repo.join(invite,hero))
        assertEquals(1,desk.writes.size)
        assertNull(repo.join(invite,hero,retry))
        assertEquals(2,desk.writes.size)
    }

    @Test fun createdSheetCannotReplaceAnotherSession() = runTest {
        val desk=Desk()
        val repo=desk.client()
        desk.current=old
        val created=CreatedCharacter(hero.uuid,hero.id)
        assertFalse(repo.joinCreated(invite,created))
        assertTrue(desk.writes.isEmpty())
        desk.current=null
        assertTrue(repo.joinCreated(invite,created))
        assertEquals(JsonPrimitive(false),desk.writes.single()["replaceExisting"])
    }

    @Test fun noMembershipNeedsNoReplacementEvenAfterConfirmation() = runTest {
        val desk=Desk()
        val repo=desk.client()
        desk.status=403
        assertEquals(403,assertFailsWith<Problem> { repo.join(invite,hero,Transfer(hero,old,"table")) }.status)
        assertEquals(JsonPrimitive(false),desk.writes.single()["replaceExisting"])
        assertNull(desk.current)
        assertEquals(404,assertFailsWith<Problem> { repo.open("obsolete") }.status)
    }
}
