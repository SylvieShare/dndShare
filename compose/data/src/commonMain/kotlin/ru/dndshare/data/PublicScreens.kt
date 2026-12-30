package ru.dndshare.data

import kotlinx.serialization.json.JsonArray

/** Public display codes remain usable while checkAuth is offline. Keep this
 * surface read-only and separate from account-bound requests and caches. */
internal class PublicScreens(private val http: Transport, private val stream: EventStream? = null) {
    private fun root(code: String) = "/public/sessions/" + segment(code)
    suspend fun presentation(code: String) = http.json(root(code) + "/presentation")
    suspend fun encounter(code: String) = http.json(root(code) + "/encounter")
    suspend fun music(code: String) = http.json(root(code) + "/presentation/music")
    suspend fun map(code: String) = http.json(root(code) + "/map")
    suspend fun models(code: String): Pair<String,JsonArray> {
        val path = root(code) + "/map-models"
        return path to http.get<JsonArray>(path)
    }

    fun updates(code: String, channel: ScreenChannel) = when (channel) {
        ScreenChannel.Players, ScreenChannel.PublicMap -> refreshEvents(stream,code,channel)
        else -> throw IllegalArgumentException("Expected a public display channel")
    }
}
