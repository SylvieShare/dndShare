package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class StoryResumeTest {
    private val dm=SessionView(Campaign("table","Порт","active"),"gm")
    private val db=Memory()
    private var workspace="""{"mode":"scenes","chapterId":1,"sceneId":11,"level":"blocks"}"""
    private var camera="""{"zoom":1.5,"x":64,"y":32}"""
    private val prior=PriorSession(object:PriorSessionStorage {
        override suspend fun preference(owner:Long,session:String,field:SessionPreference):String? {
            assertEquals(7L,owner)
            assertEquals("table",session)
            return when(field) {
                SessionPreference.Workspace -> workspace
                SessionPreference.Arc -> "9"
                else -> null
            }
        }
        override suspend fun camera(owner:Long,session:String,kind:StoryKind,parent:Long):String {
            assertEquals(StoryKind.Block,kind)
            assertEquals(11L,parent)
            return camera
        }
    },7)
    private val boards=StoryBoards(db,prior)
    private var child=1
    private var sceneStatus=200
    private val calls=mutableListOf<String>()
    private val story=Story(Transport { path,method,_ ->
        assertEquals("GET",method)
        calls+=path
        if (path.endsWith("/scene-graph") && sceneStatus!=200) return@Transport Response(sceneStatus)
        Response(200,when(path) {
            "/api/sessions/table/chapter-graph" -> """{"chapters":[{"id":1,"arcId":5,"name":"private"}]}"""
            "/api/sessions/table/chapters/1/scene-graph" -> """{"scenes":[{"id":11,"chapterId":$child}]}"""
            else -> error(path)
        })
    },dm)

    @Test fun resolvesEveryParentAndSavesOnlyIdentifiers() = runTest {
        val result=boards.restore(dm,story)
        assertEquals(5L,result.arc)
        assertNotNull(result.chapter)
        assertNotNull(result.scene)
        child=2
        assertNull(boards.restore(dm,story).scene)
        boards.save(dm,StoryPosition(5,99,11))
        calls.clear()
        assertEquals(StoryOpening(5),boards.restore(dm,story))
        assertEquals(listOf("/api/sessions/table/chapter-graph"),calls)
        assertFalse(db.rows.values.single().contains("private"))
        assertFailsWith<IllegalArgumentException> { boards.restore(dm.copy(myRole="player"),story) }
    }

    @Test fun invalidWorkspaceCannotTriggerANestedReadAndCombatKeepsTheReturnPath() = runTest {
        workspace="""{"mode":"scenes","chapterId":-2,"sceneId":11}"""
        assertEquals(StoryOpening(9),boards.restore(dm,story))
        assertTrue(calls.isEmpty())
        workspace="""{"mode":"combat","level":"blocks","chapterId":1,"sceneId":11}"""
        assertEquals("combat",prior.position(dm).primary)
        assertNotNull(boards.restore(dm,story).scene)
    }

    @Test fun combatAtChapterGraphUsesLiveArcButDoesNotOpenSceneList() = runTest {
        for (level in listOf("chapters","unsupported","")) {
            workspace="""{"mode":"combat","level":"$level","chapterId":1,"sceneId":11}"""
            calls.clear()
            assertEquals(StoryOpening(5),boards.restore(dm,story))
            assertEquals(listOf("/api/sessions/table/chapter-graph"),calls)
        }
    }

    @Test fun nestedCombatKeepsTheParentAndUsesCurrentChapterIfTheOldOneIsGone() = runTest {
        val current=dm.copy(currentChapter=Json.parseToJsonElement(
            """{"id":1,"arcId":9}""").jsonObject)
        workspace="""{"mode":"combat","level":"scenes","chapterId":99,"sceneId":11}"""
        val opening=boards.restore(current,story)
        assertEquals(5L,opening.arc)
        assertNotNull(opening.chapter)
        assertNull(opening.scene)
        assertEquals(listOf("/api/sessions/table/chapter-graph"),calls)
        workspace="""{"mode":"combat","level":"blocks","chapterId":99,"sceneId":11}"""
        calls.clear()
        assertEquals(opening,boards.restore(current,story))
        assertEquals(listOf("/api/sessions/table/chapter-graph"),calls)
        workspace="""{"mode":"scenes","level":"chapters","chapterId":1}"""
        assertNotNull(boards.restore(dm,story).chapter)
    }

    @Test fun disappearingParentOnlyFallsBackOnNotFound() = runTest {
        boards.save(dm,StoryPosition(9,1,11))
        sceneStatus=404
        assertEquals(StoryOpening(5),boards.restore(dm,story))
        for(status in listOf(0,401,403,500)){
            sceneStatus=status
            assertEquals(status,assertFailsWith<Problem> { boards.restore(dm,story) }.status)
        }
        sceneStatus=200
        assertNotNull(boards.restore(dm,story).scene)
    }

    @Test fun positionsOnlyContainLiveTimerIdsAndNeverTimerValues() = runTest {
        val storage=PriorSession(PriorSessionStorage { _,_,field ->
            assertEquals(SessionPreference.Timers,field)
            """{"81":{"x":330,"y":240,"description":"private"},"82":{"x":22,"y":32},"83":{"x":"Infinity","y":0}}"""
        },7)
        val windows=TimerPositions(db,storage)
        val ids=setOf("81","83")
        assertFailsWith<IllegalArgumentException> { windows.read(dm.copy(myRole="player"),ids) }
        assertEquals(mapOf("81" to BoardPoint(330f,240f)),windows.read(dm,ids))
        windows.move(dm,ids,"81",BoardPoint(11f,12f))
        assertEquals(mapOf("81" to BoardPoint(11f,12f)),windows.read(dm,ids))
        assertFalse(db.rows.values.single().contains("private"))
        assertFailsWith<IllegalArgumentException> { windows.move(dm,ids,"82",BoardPoint(0f,0f)) }
    }

    @Test fun cameraIsOptionalAndTheNewClientWinsAfterConversion() = runTest {
        val board=boards.board(dm,StoryKind.Block,11)
        assertEquals(PriorCamera(1.5f,BoardPoint(64f,32f)),board.state().inherited)
        camera="""{"zoom":1,"x":"NaN","y":32}"""
        assertNull(board.state().inherited)
        val current=BoardCamera(1f,BoardPoint(30f,22f))
        board.saveCamera(current)
        camera="""{"zoom":2,"x":0,"y":0}"""
        assertEquals(BoardState(current,null),board.state())
    }
}
