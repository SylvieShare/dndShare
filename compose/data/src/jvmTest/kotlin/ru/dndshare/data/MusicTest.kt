package ru.dndshare.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class MusicTest {
    private class Channel : AudioChannel {
        override var phase = AudioPhase.Idle
        override var position = 0.0
        override val duration = 180.0
        var gain = 0f
        override fun open(url: String, start: Double, volume: Float) {
            position = start; gain = volume; phase = AudioPhase.Loading
        }
        override fun volume(level: Float) { gain = level }
        override fun resume() { phase = AudioPhase.Playing }
        override fun pause() { phase = AudioPhase.Paused }
        override fun seek(seconds: Double) { position = seconds }
        override fun close() { phase = AudioPhase.Idle }
    }

    @Test fun crossfadeStartsWhenIncomingChannelIsPlaying() {
        val channels = mutableListOf<Channel>()
        val deck = AudioMixer { Channel().also { channels += it } }
        deck.play("https://test/one",0.0,.8f,2f)
        val old = channels.single { it.phase == AudioPhase.Loading }
        old.resume()
        deck.play("https://test/two",0.0,.8f,2f)
        val incoming = channels.single { it.phase == AudioPhase.Loading }
        deck.tick()
        assertEquals(.8f,old.gain)
        assertEquals(0f,incoming.gain)
        incoming.resume(); incoming.seek(1.0); deck.tick()
        assertEquals(.4f,old.gain)
        assertEquals(.4f,incoming.gain)
        incoming.seek(2.0); deck.tick()
        assertEquals(.8f,incoming.gain)
        assertEquals(AudioPhase.Idle,old.phase)
        deck.pause(); deck.seek(200.0)
        assertEquals(180.0,incoming.position)
        deck.close()
        assertTrue(channels.all { it.phase == AudioPhase.Idle })
    }

    @Test fun respectsSystemRecordsPermissionAndExplicitOrder() = runTest {
        val routes = mutableListOf<Pair<String,String?>>()
        val repo = Music(Transport { path,_,body -> routes += path to body; Response(204) })
        val system = Album(7,"Таверна",true)
        val mine = Album(8,"Вечер")
        val first = Track(1,"Песня",true)
        val second = Track(3,"Танец")
        val trackList = listOf(first,second)
        assertFailsWith<IllegalArgumentException> { repo.updateAlbum(system,"Бой",null) }
        assertFailsWith<IllegalArgumentException> { repo.updateTrack(first,null) }
        assertFailsWith<IllegalArgumentException> { repo.link(first,system,true) }
        assertFailsWith<IllegalArgumentException> {
            repo.save(SessionView(Campaign("table","Путь","active"),"player"),SoundState())
        }
        assertTrue(routes.isEmpty())
        repo.link(first,mine,true)
        repo.tag(first,MusicTag(17,"Спокойное"),true)
        repo.order(mine,trackList,0,1)
        assertEquals("/api/music/albums/8/tracks",routes.first().first)
        assertEquals("/api/music/tracks/1/tags/17",routes[1].first)
        assertEquals("""{"trackIds":[3,1]}""",routes.last().second)
        assertEquals(1L, SoundState(trackId = 3).adjacent(trackList,1))
        assertEquals(3L, SoundState(trackId = 1).adjacent(trackList,-1))
    }

    @Test fun publicProjectionUsesOnlyApprovedTracksAndServerClock() = runTest {
        val paths = mutableListOf<String>()
        val repo = Music(Transport { path,_,_ ->
            paths += path
            Response(200,"""{"enabled":true,"playing":true,"trackId":3,"trackUrl":"https://example.test/3",
            "nextTrackUrl":"file:///bad","loopMode":"track","positionSec":9.5,"volume":3,"serverTime":2000,"syncedAt":500}""")
        })
        val remote = assertNotNull(repo.broadcast("DEMO"))
        assertNull(remote.next)
        assertEquals(1f,remote.state.volume)
        assertEquals(11.0,remote.state.positionSec)
        assertEquals(1.0,remote.state.offset(10.0))
        assertEquals(listOf("/api/public/sessions/DEMO/presentation/music"),paths)
    }
}
