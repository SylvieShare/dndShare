package ru.dndshare.data

import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import kotlin.math.*

@Serializable
data class Track(
    val id: Long, val name: String, val isSystem: Boolean = false, val durationSec: Int? = null,
    val albumIds: List<Long> = emptyList(), val tags: List<MusicTag> = emptyList(),
)

@Serializable
data class MusicTag(val id: Long, val name: String)

@Serializable
data class Album(
    val id: Long, val name: String, val isSystem: Boolean = false, val color: String? = null,
    val author: String? = null, val licenseName: String? = null, val trackCount: Int = 0,
)

data class MusicShelf(val tracks: List<Track>, val albums: List<Album>, val tags: List<MusicTag>)

@Serializable
data class SoundState(
    val playing: Boolean = false, val trackId: Long? = null, val albumId: Long? = null,
    val positionSec: Double = 0.0, val volume: Float = .8f, val crossfadeDurSec: Float = 2.5f,
    val nextTrackId: Long? = null, val loopMode: String = "album",
) {
    fun clean() = copy(
        playing = playing && trackId != null,
        positionSec = if (positionSec.isFinite()) max(0.0, positionSec) else 0.0,
        volume = if (volume.isFinite()) volume.coerceIn(0f,1f) else .8f,
        crossfadeDurSec = if (crossfadeDurSec.isFinite()) crossfadeDurSec.coerceIn(0f,15f) else 0f,
        loopMode = if (loopMode == "track") "track" else "album",
    )

    fun offset(duration: Double): Double = when {
        duration <= 0.0 -> positionSec
        loopMode == "track" -> positionSec % duration
        else -> min(positionSec,max(0.0,duration - 0.05))
    }

    fun adjacent(tracks: List<Track>, direction: Int): Long? {
        if (tracks.isEmpty()) return null
        val index = tracks.indexOfFirst { it.id == trackId }
        if (index < 0) return tracks.first().id
        return tracks[(index + direction + tracks.size) % tracks.size].id
    }
}

@Serializable
data class Broadcast(val state: SoundState, val url: String?, val next: String?, val stamp: Long, val ageSec: Double = 0.0)

private fun signed(url: String) = url.takeIf {
    it.startsWith("https://") && it.length > 10 && !it.substringAfter("://").substringBefore("/").contains('@')
}

internal fun musicSnapshot(data: JsonObject): SoundState {
    val state = WireJson.decodeFromJsonElement<SoundState>(data).clean()
    val syncedAt = data.text("syncedAt").toLongOrNull() ?: return state
    val current = data.text("serverTime").toLongOrNull() ?: return state
    val elapsed = if (state.playing) max(0L,current - syncedAt) / 1000.0 else 0.0
    return state.copy(positionSec = state.positionSec + elapsed)
}

class Music internal constructor(private val http: Transport, private val screens:PublicScreens=PublicScreens(http)) {
    private fun id(value: Long) = value.also { require(it > 0) }
    private fun albumPath(value: Long) = "/music/albums/" + id(value)
    private fun trackPath(value: Long) = "/music/tracks/" + id(value)
    private fun owner(view: SessionView): String {
        require(view.master)
        return "/sessions/" + segment(view.session.uuid) + "/music"
    }
    private fun name(text: String): JsonObject {
        require(text.trim().length in 1..100)
        return buildJsonObject { put("name", text.trim()) }
    }
    private suspend inline fun <reified T> list(route: String, key: String): List<T> =
        WireJson.decodeFromJsonElement(http.json("/music/$route")[key] as? JsonArray ?: JsonArray(emptyList()))

    suspend fun library(): MusicShelf = coroutineScope {
        val tracks = async { list<Track>("tracks","tracks") }
        val albums = async { list<Album>("albums","albums") }
        val tags = async { list<MusicTag>("tags","tags") }
        MusicShelf(tracks.await(), albums.await(), tags.await())
    }

    suspend fun tracks(albumId: Long) = list<Track>("albums/${id(albumId)}/tracks", "tracks")
    suspend fun link(track: Track, album: Album, add: Boolean) {
        require(!album.isSystem)
        val path = albumPath(album.id) + "/tracks"
        if (add) http.call(path,"POST",buildJsonObject { put("trackId",id(track.id)) })
        else http.call(path + "/" + id(track.id),"DELETE")
    }

    suspend fun tag(track: Track, tag: MusicTag, add: Boolean) {
        http.call(trackPath(track.id) + "/tags/" + id(tag.id),if (add) "POST" else "DELETE")
    }

    suspend fun updateTrack(track: Track, value: String?) {
        require(!track.isSystem)
        if (value == null) http.call(trackPath(track.id),"DELETE")
        else http.call(trackPath(track.id),"PATCH",name(value))
    }
    suspend fun updateTag(tag: MusicTag?, value: String?) {
        if (tag == null) http.call("/music/tags","POST",name(requireNotNull(value)))
        else if (value == null) http.call("/music/tags/" + id(tag.id),"DELETE")
        else http.call("/music/tags/" + id(tag.id),"PATCH",name(value))
    }
    suspend fun updateAlbum(row: Album?, value: String?, color: String?) {
        require(row?.isSystem != true)
        if (value == null) {
            http.call(albumPath(requireNotNull(row).id),"DELETE")
            return
        }
        require(color == null || color.matches(Regex("#[0-9a-fA-F]{6}")))
        val body = buildJsonObject {
            put("name",name(value).getValue("name"))
            put("color",color)
            if (row != null) put("colorChanged",row.color != color)
        }
        if (row == null) http.call("/music/albums","POST",body) else http.call(albumPath(row.id),"PATCH",body)
    }
    suspend fun order(row: Album, tracks: List<Track>, from: Int, to: Int) {
        require(!row.isSystem && from in tracks.indices && to in tracks.indices && from != to)
        val ids = tracks.map { id(it.id) }.toMutableList()
        require(ids.distinct().size == ids.size)
        ids.add(to,ids.removeAt(from))
        http.call(albumPath(row.id) + "/order","PUT",buildJsonObject { put("trackIds",JsonArray(ids.map(::JsonPrimitive))) })
    }

    suspend fun url(trackId: Long, view: SessionView?): String {
        val path = if (view == null) trackPath(trackId) else owner(view) + "/tracks/" + id(trackId)
        return signed(http.json(path + "/url").text("url")) ?: throw Problem(502, "Не удалось получить ссылку на трек.")
    }
    suspend fun state(view: SessionView) = musicSnapshot(http.json(owner(view)))
    suspend fun save(view: SessionView, state: SoundState) {
        http.call(owner(view),"PUT",WireJson.encodeToJsonElement(state.clean()))
    }
    suspend fun broadcast(code: String): Broadcast? {
        val raw = screens.music(code)
        if (raw["enabled"] != JsonPrimitive(true)) return null
        val stamp = raw.text("syncedAt").toLongOrNull() ?: 0L
        val now = raw.text("serverTime").toLongOrNull() ?: stamp
        return Broadcast(musicSnapshot(raw),signed(raw.text("trackUrl")),signed(raw.text("nextTrackUrl")),
            stamp,if (stamp > 0) max(0L,now-stamp)/1000.0 else 0.0)
    }
}
