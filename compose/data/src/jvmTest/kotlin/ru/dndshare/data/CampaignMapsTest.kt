package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import java.nio.file.Files
import java.nio.file.Path
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*

class CampaignMapsTest {
    private val master = SessionView(Campaign("table","Путь","active"), "gm")
    private val map = Json.parseToJsonElement("""
        {"id":"road","revision":4,"name":"Путь","routes":[{"id":"a","name":"Начало","color":"#ba325c",
        "playerIds":[4],"points":[]},{"id":"b","name":"Финал","color":"#be317d","playerIds":[],"points":[]}]}
    """).jsonObject
    private val table = buildJsonObject {
        put("id","table"); put("revision",1)
        put("document",newMapDocument(10,8))
        put("state", Json.parseToJsonElement("""{"tokens":[],"zones":{},"objects":{},"defaultVisibility":"hidden","fog":true}"""))
    }

    private fun JsonObject.next(patch: SheetPatch) = applySheetPatches(this, listOf(patch))

    @Test fun visitsSurviveDeletionOfOriginalLocation() {
        var world = Atlas(map)
        val edits = mutableListOf<SheetPatch>()
        fun change(patch: SheetPatch) {
            world = Atlas(world.source.next(patch))
            edits += patch
        }
        change(world.stop("a", StopDraft(.3f,.6f,"Башня","На рассвете",listOf(14,20),listOf(11))))
        val point = world.points.single().text("id")
        change(world.visit("b",point))
        change(world.visit("b",point))
        change(world.stop("b",StopDraft(.5f,.5f,"Причал")))
        val dock = world.points.last().text("id")
        change(world.bend("b",dock,.7f,.45f))
        val ref = world.route("b").rows("points").first()
        change(world.move(ref.text("id"),.4f,.55f))
        assertEquals(.4f,world.resolve(ref).decimal("x"))
        assertFailsWith<IllegalArgumentException> { world.reorder("b",2,3) }
        change(world.remove("a"))
        val first = world.points.first()
        assertTrue(first.text("refId").isBlank())
        assertEquals(first,world.resolve(world.points[1]))
        assertEquals("Башня",first.text("name"))
        assertEquals(listOf(14L,20L),StopDraft.from(first).chapters)
        export("world",map,edits,world.source)
        change(world.remove("b",dock))
        assertEquals(2,world.points.size)
        assertTrue(world.points.none { it.flag("control") })
        assertFailsWith<IllegalArgumentException> { world.stop("b", StopDraft(-1f,.5f)) }
    }

    @Test fun tokensFollowTheSamePublicMask() {
        var scene = TacticalMap(table)
        val edits = mutableListOf<SheetPatch>()
        fun change(patch: SheetPatch) {
            scene = TacticalMap(scene.source.next(patch))
            edits += patch
        }
        change(scene.place("Колонна", "#76c534", 3.5f, 4.5f, 1f, false))
        val id = scene.tokens.single().text("id")
        fun visible() = playerScene(scene.document,scene.state,emptyMap()).rows("tokens")
        assertTrue(visible().isEmpty())
        change(scene.visibility(null,"visible"))
        assertEquals(id,visible().single().text("id"))
        change(scene.hide(id,true))
        assertTrue(visible().isEmpty())
        change(scene.move(id,6.5f,2.5f))
        assertEquals(6.5f,scene.tokens.single().decimal("x"))
        assertFailsWith<IllegalArgumentException> { scene.move(id,11f,0f) }
        export("tactical",table,edits,scene.source)
        change(scene.remove(id))
        assertTrue(scene.tokens.isEmpty())
    }

    private fun export(name: String, start: JsonObject, patches: List<SheetPatch>, end: JsonObject) {
        Files.createDirectories(Path.of("build/test-maps"))
        Files.writeString(Path.of("build/test-maps/$name.json"),buildJsonObject {
            put("before",start)
            put("patches",SheetPacket(1,"scene",patches).payload().getValue("patches"))
            put("expected",end)
        }.toString())
    }

    @Test fun permissionsAndLostResponseAcrossReopen() = runTest {
        val db = Memory()
        val calls = mutableListOf<String>()
        val http = Transport { path, method, raw ->
            if (path.endsWith("checkAuth")) return@Transport alice
            assertTrue(path.startsWith("/api/sessions/table/global-maps"))
            if (method == "GET") Response(200,"{}")
            else {
                val packet = Json.parseToJsonElement(requireNotNull(raw)).jsonObject
                calls += raw
                if (calls.size == 1) Response(0)
                else Response(200,buildJsonObject {
                    put("version",5); put("fromVersion",4); put("mutationId",packet.text("mutationId"))
                    put("patches",packet.getValue("patches"))
                }.toString())
            }
        }
        val (client,workspace) = login(http,db)
        val repo = workspace.campaignMaps
        val change = Atlas(map).rename("Море")
        val player = master.copy(myRole = "player")
        assertFailsWith<IllegalArgumentException> { repo.load(player, MapBook.World) }
        assertFailsWith<IllegalArgumentException> { repo.apply(player, MapBook.World,map,change) }
        assertTrue(calls.isEmpty())
        assertFailsWith<Problem> { repo.apply(master,MapBook.World,map,change) }
        assertEquals(409,assertFailsWith<Problem> { client.account.logout() }.status)
        login(http,db).second.campaignMaps.load(master,MapBook.World)
        assertTrue(client.account.pendingTableCommands().isEmpty())
        assertEquals(2,calls.size)
        assertEquals(calls[0],calls[1])
        repo.load(master,MapBook.World)
        assertEquals(2,calls.size)
    }
}
