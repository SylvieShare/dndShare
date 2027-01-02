package ru.dndshare.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PublicScreensTest {
    @Test fun failedAccountCheckAllowsOnlyPublicReadsAndPublicRefreshStreams() = runTest {
        for (cached in listOf(false,true)) {
            val db=Memory()
            if (cached) login(Transport { _,_,_ -> alice },db)
            val root="/api/public/sessions/DEMO/"
            val calls=mutableListOf<String>()
            val streams=mutableListOf<String>()
            val api=Transport { path,method,body ->
                calls+=path
                assertEquals("GET",method)
                assertNull(body)
                when(path){
                    "/api/user/checkAuth" -> Response(0)
                    root+"map-models" -> Response(200,"[]")
                    root+"presentation",root+"presentation/music",root+"encounter",root+"map" -> Response(200,"{}")
                    else -> error("Unexpected network request $path")
                }
            }
            val stream=EventStream { path -> streams+=path;flowOf("refresh") }
            val client=Client(api,db,stream)
            client.account.restore()
            val state=client.account.state.value
            assertTrue(state.offline)
            assertEquals(cached,state.user!=null)
            val space=client.workspace(state)
            val before=db.rows.toMap()
            space.sessions.publicDisplay("DEMO")
            space.sessions.display("DEMO")
            client.publicScreens.map("DEMO")
            assertTrue(client.publicScreens.mapModels("DEMO").isEmpty())
            assertNull(space.music.broadcast("DEMO"))
            assertFailsWith<IllegalArgumentException>{ client.publicScreens.map("../secret") }
            assertFailsWith<IllegalArgumentException>{ space.sessions.publicDisplay("DEMO/materials") }
            assertEquals(0,assertFailsWith<Problem>{ space.sessions.list() }.status)
            assertEquals(0,assertFailsWith<Problem>{ space.sessions.status("table","active") }.status)
            assertEquals(0,assertFailsWith<Problem>{ space.sessions.get("table") }.status)
            assertEquals(0,assertFailsWith<Problem>{ space.characters.open("hero") }.status)
            assertEquals(listOf("/api/user/checkAuth",root+"presentation",root+"encounter",root+"map",
                root+"map-models",root+"presentation/music"),calls)
            assertEquals(before,db.rows)
            space.sessions.screenEvents("DEMO",ScreenChannel.Players).first()
            client.publicScreens.updates("DEMO",ScreenChannel.PublicMap).first()
            assertFailsWith<NoSuchElementException>{ space.sessions.screenEvents("table",ScreenChannel.World).first() }
            assertFailsWith<IllegalArgumentException>{ PublicScreens(api,stream).updates("table",ScreenChannel.Map) }
            assertEquals(listOf(root+"presentation/events",root+"map-events"),streams)
        }
    }
}
