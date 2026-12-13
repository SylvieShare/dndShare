package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.maps.*

class Maps internal constructor(private val http: Transport) {
    suspend fun list(group: MapGroup) = http.get<List<MapSummary>>("/maps?scope=" + group.key)
    suspend fun get(id: String) = http.json("/maps/" + segment(id))
    suspend fun models() = http.get<List<TileModel>>("/maps/models").filter { it.tileType != "object" }
    suspend fun create(name: String, width: Int, height: Int) =
        http.json("/maps", "POST", buildJsonObject {
            put("name", name.trim())
            put("document", newMapDocument(width, height))
        })
    suspend fun subscribe(id: String, follow: Boolean) {
        http.call("/maps/subscriptions/" + segment(id), if (follow) "PUT" else "DELETE")
    }
    suspend fun copy(id: String) = http.json("/maps/" + segment(id) + "/copy", "POST")
    suspend fun display(code: String) = http.json("/public/sessions/" + segment(code) + "/map")
    suspend fun save(id: String, draft: MapDraft) {
        require(draft.edits.isNotEmpty())
        http.call("/maps/" + segment(id), "PATCH", draft.packet.payload())
    }
}
