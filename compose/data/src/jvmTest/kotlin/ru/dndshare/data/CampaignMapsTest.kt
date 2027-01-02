package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.*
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
        assertFailsWith<IllegalArgumentException>{ world.visit("b",point) }
        change(world.stop("b",StopDraft(.5f,.5f,"Причал")))
        val dock = world.points.last().text("id")
        change(world.visit("b",point))
        change(world.bend("b",dock,.7f,.45f))
        val ref = world.route("b").rows("points").first()
        change(world.move(ref.text("id"),.4f,.55f))
        assertEquals(.4f,world.resolve(ref).decimal("x"))
        assertFailsWith<IllegalArgumentException> { world.reorder("b",2,3) }
        change(world.remove("a"))
        val first = world.points.first()
        assertTrue(first.text("refId").isBlank())
        assertEquals(point,first.text("id"))
        assertEquals(first,world.resolve(world.points.last()))
        assertEquals("Башня",first.text("name"))
        assertEquals(listOf(14L,20L),StopDraft.from(first).chapters)
        export("world",map,edits,world.source)
        change(world.clearBends(world.route("b").legs().first()))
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
        fun visible() = playerMap(scene.document,scene.state,emptyMap()).scene.rows("tokens")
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

    @Test fun imageAlignmentZonesTokensAndPublicBoundary() {
        val image = Json.parseToJsonElement("""{"id":11,"pixelWidth":500,"pixelHeight":400,"cellPixels":50,"url":"/api/sessions/demo/map-images/table"}""")
        val initial = JsonObject(table + ("document" to JsonObject(table.getValue("document").jsonObject +
            mapOf("kind" to JsonPrimitive("image"),"image" to image))))
        var scene = TacticalMap(initial)
        assertEquals(8,BattleImage.height(10,500,400))
        assertEquals(9,BattleImage.height(10,500,401))
        assertFailsWith<IllegalArgumentException> { BattleImage.height(100,400,900) }
        assertNotNull(BattleImage.from(scene.source,"demo",false))
        assertNull(BattleImage.from(scene.source,"demo",true))
        assertNull(BattleImage.from(scene.source,"other",false))
        assertNull(BattleFog.from(scene.document,JsonObject(emptyMap())))
        val edits = mutableListOf<SheetPatch>()
        fun change(patches: List<SheetPatch>) {
            scene = TacticalMap(applySheetPatches(scene.source,patches))
            edits += patches
        }
        fun fog() = requireNotNull(BattleFog.from(scene.document,scene.state))
        assertFalse(fog().hasContent)
        change(listOf(scene.alignImage(45.5f,-1f,.5f)))
        val config = BattleImage.from(scene.source,"demo",false)!!
        assertEquals(45.5f,config.cellPixels)
        assertEquals(-1f,config.offsetX)
        assertFailsWith<IllegalArgumentException> { scene.alignImage(Float.NaN,0f,0f) }
        change(scene.zone("Следы",GridCell(0,0),GridCell(4,4),"explored"))
        change(scene.zone("Лестница",GridCell(8,6),GridCell(3,3),"visible"))
        change(scene.zone("Стена",GridCell(2,2),GridCell(4,4),"hidden"))
        assertEquals(Sight.Explored,fog().sight(2.5f,2.5f))
        assertEquals(Sight.Visible,fog().sight(3.1f,3.8f))
        assertEquals(Sight.Hidden,fog().sight(9.8f,5.3f))
        change(listOf(scene.place("Герой","#25abab",4.5f,4.5f,1f,false)))
        change(scene.removeZone(scene.document.rows("zones").first().text("id")))
        assertEquals(Sight.Hidden,fog().sight(2.5f,2.5f))
        assertEquals(2,scene.zones.size)
        export("image",initial,edits,scene.source)
    }

    @Test fun cameraRoundtripAndRendererPickAreStableAcrossViewportSizes() {
        for (rotation in listOf(0f,30f,90f,150f,270f)) for (pitch in listOf(18f,42f,90f)) {
            val camera = MapCamera(36,28,834f,540f,1.4f,30f,-20f,rotation,pitch)
            val snapshot = camera.capture()!!
            val restored = SceneView.read(WireJson.parseToJsonElement(snapshot.json().toString()))
            assertEquals(snapshot,restored)
            val target = MapCamera(36,28,834f,540f,1f,0f,0f,0f,90f,restored)
            for (p in listOf(Vertex(0f,0f,0f),Vertex(14.5f,4f,10.5f),Vertex(33.7f,3.8f,26.2f))) {
                val point = camera.project(p.x,p.z,p.y)
                val image = target.project(p.x,p.z,p.y)
                assertEquals(point.x,image.x,.002f)
                assertEquals(point.y,image.y,.002f)
                val back = target.world(image.x,image.y,image.z)
                assertEquals(p.x,back.x,.001f)
                assertEquals(p.z,back.z,.001f)
                assertEquals(p.y,back.y,.001f)
                if (p.x>0) assertEquals(GridCell(p.x.toInt(),p.z.toInt()),target.cell(image.x,image.y,p.y))
            }
            val large = target.copy(viewWidth=1668f,viewHeight=1080f)
            assertEquals(target.side*2f,large.side,.001f)
        }
        val tilted = SceneView(Vertex(13f,8f,4f),Vertex(5f,0f,3f),Vertex(.4f,1f,.2f),11f,1.5f)
        val view = MapCamera(10,8,900f,600f,1f,0f,0f,0f,90f,tilted)
        val pick = view.project(4.5f,3.5f)
        assertEquals(GridCell(4,3),view.cell(pick.x,pick.y))
        assertNull(SceneView.read(JsonObject(tilted.json() + ("position" to tilted.json().getValue("target")))))
        assertNull(SceneView.read(JsonObject(tilted.json() + ("aspect" to JsonPrimitive(-1)))))
        assertFailsWith<IllegalArgumentException> { tilted.display("bad/id") }
        val patch = table.getValue("document").jsonObject.saveCamera("Ракурс",tilted)
        val next = table.next(patch)
        val id = next.getValue("document").jsonObject.rows("cameras").single().text("id")
        val replace = next.getValue("document").jsonObject.saveCamera("Сцена",view.capture()!!,id)
        val after = next.next(replace)
        assertEquals(1,after.getValue("document").jsonObject.rows("cameras").size)
        export("camera",table,listOf(patch,replace),after)
        val recorded = after.getValue("document").jsonObject.rows("cameras").single()
        val display = SceneView.read(recorded["view"])!!.display(id)
        Files.writeString(Path.of("build/test-maps/display.json"),display.toString())
        assertTrue(after.next(after.getValue("document").jsonObject.deleteCamera(id)).getValue("document").jsonObject.rows("cameras").isEmpty())
    }

    @Test fun publicRefreshUsesOnlyNotificationsAndDedicatedPaths() = runTest {
        val paths = mutableListOf<String>()
        val stream = EventStream { path ->
            paths += path
            flowOf("{}", " refresh ", "ignored")
        }
        val repo = Sessions(Transport { _,_,_ -> error("event payload is not a request") },stream)
        assertEquals(setOf(ScreenChannel.Players,ScreenChannel.PublicMap),
            ScreenChannel.entries.filter { it.canRefresh(accountOffline = true) }.toSet())
        assertTrue(ScreenChannel.entries.all { it.canRefresh(accountOffline = false) })
        for (channel in ScreenChannel.entries) repo.screenEvents("DEMO",channel).first()
        assertEquals(listOf("/api/sessions/DEMO/map-events","/api/sessions/DEMO/global-map-events",
            "/api/public/sessions/DEMO/presentation/events","/api/public/sessions/DEMO/map-events"),paths)
        assertFailsWith<IllegalArgumentException> { repo.screenEvents("../bad",ScreenChannel.Map).first() }
    }

    private fun export(name: String, start: JsonObject, patches: List<SheetPatch>, end: JsonObject) {
        Files.createDirectories(Path.of("build/test-maps"))
        Files.writeString(Path.of("build/test-maps/$name.json"),buildJsonObject {
            put("before",start)
            put("patches",SheetPacket(1,"scene",patches).payload().getValue("patches"))
            put("expected",end)
        }.toString())
    }

    private class Peer(var row: JsonObject) {
        val db = Memory()
        val packets = mutableListOf<JsonObject>()
        var failure = 0
        var deny = false
        val http = Transport { path,method,raw ->
            when {
                path.endsWith("checkAuth") -> alice
                deny -> Response(403)
                method=="GET" -> Response(200,buildJsonObject { put("maps",JsonArray(listOf(row))) }.toString())
                else -> {
                    val packet = Json.parseToJsonElement(requireNotNull(raw)).jsonObject
                    packets += packet
                    val base = packet.text("baseVersion").toInt()
                    when {
                        base!=row.text("revision").toInt() -> Response(409)
                        failure>0 -> { failure--; Response(0) }
                        else -> {
                            val patches = WireJson.decodeFromString<List<SheetPatch>>(packet.getValue("patches").toString())
                            row = JsonObject(applySheetPatches(row,patches) + ("revision" to JsonPrimitive(base+1)))
                            Response(200,buildJsonObject {
                                put("fromVersion",base);put("version",base+1)
                                put("mutationId",packet.text("mutationId"));put("patches",packet.getValue("patches"))
                            }.toString())
                        }
                    }
                }
            }
        }
        suspend fun open() = login(http,db).second.campaignMaps
    }

    @Test fun preserveOtherNoteButNeverMixTwoMoves() = runTest {
        val start=map.next(Atlas(map).stop("a",StopDraft(.2f,.4f,"Гавань")))
        val world=Atlas(start)
        val id=world.points.single().text("id")
        val note=world.stop("a",StopDraft(.2f,.4f,"Гавань","Туман"),id)
        val move=world.move(id,.7f,.4f)
        val peer=Peer(JsonObject(start.next(note) + ("revision" to JsonPrimitive(5))))
        val saved=peer.open().apply(master,MapBook.World,start,move)
        assertNull(saved.conflict)
        val point=Atlas(peer.row).points.single()
        assertEquals("Туман",point.text("note"))
        assertEquals(.7f,point.decimal("x"))
        val collision=peer.open().apply(master,MapBook.World,start,world.move(id,.2f,.8f))
        val review=assertNotNull(collision.conflict)
        assertTrue(review.canReplace)
        assertTrue(review.movesPoint(review.changes.single()))
        assertNull(peer.open().resolve(master,MapBook.World,review,true).conflict)
        val chosen=Atlas(peer.row).points.single()
        assertEquals(.2f,chosen.decimal("x"))
        assertEquals(.8f,chosen.decimal("y"))
        assertEquals("Туман",chosen.text("note"))
    }

    @Test fun aNoteEditKeepsExactCoordinatesAndCannotRestoreADeletedStop() = runTest {
        val route=Atlas(map)
        val start=map.next(route.stop("a",StopDraft(.2f,.4f,"Гавань")))
        val world=Atlas(start)
        val id=world.points.single().text("id")
        val coords=JsonPrimitive(.234567891234)
        val move=world.move(id,.2f,.4f)
        val precise=move.copy(value=JsonObject(move.value.jsonObject+("x" to coords)))
        val preciseMap=start.next(precise)
        val old=Atlas(preciseMap)
        val draft=StopDraft.from(old.points.single()).copy(note="После дождя")
        val edited=old.stop("a",draft,id)
        assertEquals(coords,edited.value.jsonObject["x"])

        val newer=Peer(JsonObject(preciseMap.next(old.move(id,.7f,.8f))+("revision" to JsonPrimitive(5))))
        assertNull(newer.open().apply(master,MapBook.World,preciseMap,edited).conflict)
        val saved=Atlas(newer.row).points.single()
        assertEquals(.7f,saved.decimal("x"))
        assertEquals("После дождя",saved.text("note"))
        val deleted=Peer(JsonObject(preciseMap.next(old.remove("a",id))+("revision" to JsonPrimitive(5))))
        val collision=assertNotNull(deleted.open().apply(master,MapBook.World,preciseMap,old.move(id,.2f,.8f)).conflict)
        assertFalse(collision.canReplace)
        assertFailsWith<IllegalArgumentException>{deleted.open().resolve(master,MapBook.World,collision,true)}
        assertTrue(Atlas(deleted.row).points.isEmpty())
    }

    @Test fun rebaseSurvivesLostReplyWithoutLosingOtherRoute() = runTest {
        val other = map.next(Atlas(map).stop("a",StopDraft(.2f,.4f,"Порт")))
        val peer = Peer(JsonObject(other + ("revision" to JsonPrimitive(5))))
        peer.failure=1
        assertFailsWith<Problem> { peer.open().apply(master,MapBook.World,map,Atlas(map).rename("Берег")) }
        val fresh=peer.open().load(master,MapBook.World)
        assertNull(fresh.conflict)
        assertEquals("Берег",peer.row.text("name"))
        assertEquals(other["routes"],peer.row["routes"])
        assertEquals(listOf("4","5","5"),peer.packets.map { it.text("baseVersion") })
        assertNotEquals(peer.packets[0]["mutationId"],peer.packets[1]["mutationId"])
        assertEquals(peer.packets[1],peer.packets[2])
    }

    @Test fun repeatedTableConflictRequiresFreshChoiceAndStaleWindowCannotDiscard() = runTest {
        val scene=TacticalMap(table)
        val other=table.next(scene.visibility(null,"explored"))
        val peer=Peer(JsonObject(other + ("revision" to JsonPrimitive(2))))
        val repo=peer.open()
        val kind=MapBook.Table
        val conflict=assertNotNull(repo.apply(master,kind,table,scene.visibility(null,"visible")).conflict)
        assertTrue(conflict.canReplace)
        val reopened=peer.open()
        val same=assertNotNull(reopened.load(master,kind).conflict)
        assertEquals(1,peer.packets.size)
        val client=login(peer.http,peer.db).first
        assertEquals(409,assertFailsWith<Problem> { client.account.logout() }.status)
        peer.row=JsonObject(table + ("revision" to JsonPrimitive(3)))
        val newer=assertNotNull(reopened.resolve(master,kind,same,true).conflict)
        assertEquals(409,assertFailsWith<Problem> { repo.resolve(master,kind,conflict,false) }.status)
        assertTrue(client.account.pendingTableCommands().isNotEmpty())
        assertNull(reopened.resolve(master,kind,newer,true).conflict)
        assertEquals("visible",TacticalMap(peer.row).state.text("defaultVisibility"))
        assertTrue(client.account.pendingTableCommands().isEmpty())
    }

    @Test fun appliedInsertDoesNotDuplicateAndRevocationDropsReview() = runTest {
        val insert=Atlas(map).stop("b",StopDraft(.4f,.3f,"Брод"))
        val peer=Peer(JsonObject(map.next(insert) + ("revision" to JsonPrimitive(5))))
        val repo=peer.open()
        assertNull(repo.apply(master,MapBook.World,map,insert).conflict)
        assertEquals(1,peer.packets.size)
        val remove=Atlas(map).remove("b")
        val review=assertNotNull(repo.apply(master,MapBook.World,map,remove).conflict)
        assertFalse(review.canReplace)
        assertFailsWith<IllegalArgumentException> { repo.resolve(master,MapBook.World,review,true) }
        val client=login(peer.http,peer.db).first
        peer.deny=true
        assertEquals(403,assertFailsWith<Problem> { repo.load(master,MapBook.World) }.status)
        assertTrue(client.account.pendingTableCommands().isEmpty())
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
