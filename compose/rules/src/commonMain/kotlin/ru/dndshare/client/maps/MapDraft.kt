package ru.dndshare.client.maps

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

@Serializable
data class TileModel(
    val id: String, val name: String, val tileType: String, val width: Int, val height: Int,
    val collectionName: String = "", val hidden: Boolean = false, val previewUrl: String? = null,
)

fun newMapDocument(width: Int, height: Int): JsonObject {
    require(width in 2..160 && height in 2..160 && width * height <= 16000)
    return buildJsonObject {
        put("version", 2)
        put("kind", "tiles")
        put("width", width)
        put("height", height)
        put("grid", buildJsonObject { put("visible", true) })
        listOf("tags", "tiles", "objects", "zones", "areas", "lights").forEach { put(it, JsonArray(emptyList())) }
        put("lightingEnabled", false)
        put("sun", buildJsonObject { put("enabled", true); put("angle", 225); put("elevation", 45) })
    }
}

data class TileView(val id: String, val model: TileModel, val x: Int, val y: Int, val rotation: Int, val level: Int) {
    val width get() = if (rotation % 180 == 0) model.width else model.height
    val height get() = if (rotation % 180 == 0) model.height else model.width
    fun overlaps(other: TileView) = level == other.level && other.x < x + width && other.x + other.width > x &&
        other.y < y + height && other.y + other.height > y
}

fun JsonObject.tileViews(models: Map<String, TileModel>): List<TileView> =
    this["tiles"].arrayValue().mapNotNull { raw ->
        val tile = raw.jsonObject
        TileView(tile.text("id"), models[tile.text("modelId")] ?: return@mapNotNull null,
            tile["x"].number(), tile["y"].number(), tile["rotation"].number(), tile["level"].number())
    }

@Serializable
data class MapDraft(
    val remote: JsonObject,
    val edits: List<SheetPatch> = emptyList(),
    val mutation: String = Uuid.random().toString(),
) {
    val current by lazy { applySheetPatches(remote, edits) }
    val document get() = current.getValue("document").jsonObject
    val packet get() = SheetPacket(remote.text("revision").toLong(), mutation, edits)

    fun undo() = copy(edits = edits.dropLast(1), mutation = Uuid.random().toString())
    fun change(patch: SheetPatch): MapDraft {
        require(remote["owned"] == JsonPrimitive(true) && remote["publishedAt"] in listOf(null, JsonNull))
        require(document.text("kind") == "tiles" && document["version"].number() == 2)
        return copy(edits = edits + patch, mutation = Uuid.random().toString())
    }

    fun place(model: TileModel, models: Map<String, TileModel>, x: Int, y: Int, rotation: Int): MapDraft {
        require(model.tileType != "object" && !model.hidden && rotation in listOf(0, 90, 180, 270))
        val tile = TileView(Uuid.random().toString(), model, x, y, rotation, 0)
        require(x >= 0 && y >= 0 && x + tile.width <= document["width"].number() &&
            y + tile.height <= document["height"].number()) { "Плитка выходит за границу карты." }
        val existing = document.tileViews(models)
        require(existing.size == document["tiles"].arrayValue().size) { "Не все модели найдены в каталоге." }
        require(existing.size < 4096 && existing.none { it.overlaps(tile) }) { "Это место уже занято." }
        val row = buildJsonObject {
            put("id", tile.id); put("modelId", model.id)
            put("x", x); put("y", y); put("rotation", rotation); put("level", 0)
        }
        return change(SheetPatch("insert", sheetPath("document", "tiles") +
            sheetSelector("id", JsonPrimitive(tile.id)), row))
    }
}
