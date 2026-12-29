package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RedRollTest {
    @Test fun personalPromptCannotSpendAfterJoiningACampaign() = runTest {
        val db=Memory()
        val sheet=CharacterSheet("CYBERPUNK_RED",7,buildJsonObject {},5)
        val command=buildJsonObject { put("kind","check"); put("luck",1) }
        val (_,space)=login(Transport { path,method,_ ->
            when (path) {
                "/api/user/checkAuth" -> alice
                "/api/char/runner/sessions" -> {
                    assertEquals("GET",method)
                    Response(200,"""{"sessions":[{"uuid":"new","name":"Другая партия"}]}""")
                }
                else -> error(path)
            }
        },db)
        assertEquals(409,assertFailsWith<Problem> {
            space.redRolls.confirmRed("runner",command,sheet,null)
        }.status)
        assertNull(space.redRolls.pending("runner"))
    }

    @Test fun lostRollReceiptsCannotDoubleSpendLuck() = runTest {
        val db = Memory()
        var rolled = false
        val bodies = mutableListOf<String>()
        val command = buildJsonObject { put("kind", "check"); put("title", "Проверка"); put("luck", 1) }
        val server = Transport { path, _, body ->
            when {
                path.endsWith("checkAuth") -> alice
                path.endsWith("/red-roll") -> {
                    bodies.add(requireNotNull(body))
                    assertEquals(body, db.rows["account:7:red-roll:runner"])
                    if (!rolled) {
                        rolled = true
                        Response(0)
                    } else Response(200, """{"version":6,"roll":{"total":19,"luckSpent":1}}""")
                }
                else -> Response(200, WireJson.encodeToString(CharacterSheet("CYBERPUNK_RED", 7,
                    buildJsonObject { put("values",buildJsonObject { put("luck",buildJsonObject { put("current",if (rolled) 4 else 5) }) }) },
                    if (rolled) 6 else 5)))
            }
        }
        val (client, space) = login(server, db)
        space.characters.open("runner")
        assertFailsWith<Problem> { space.redRolls.perform("runner", command) }
        assertEquals(409, assertFailsWith<Problem> { client.account.logout() }.status)
        val restored = login(server, db).second
        assertNotNull(restored.redRolls.pending("runner"))
        assertEquals(409, assertFailsWith<Problem> { restored.redRolls.perform("runner", command) }.status)
        val (roll, updated) = restored.redRolls.perform("runner", null)
        assertEquals(19,roll["total"].number())
        assertEquals(4,updated.sheet.values["luck"].objectValue()["current"].number())
        assertEquals(2,bodies.size)
        assertEquals(bodies[0],bodies[1])
        assertNull(restored.redRolls.pending("runner"))
    }
}
