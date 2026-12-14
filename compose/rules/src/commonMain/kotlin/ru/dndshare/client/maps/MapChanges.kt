package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

val props = linkedMapOf(
    "door" to "Дверь", "double-door" to "Двойная дверь", "portcullis" to "Решётка",
    "barrel" to "Бочка", "crate" to "Ящик", "chest" to "Сундук", "table" to "Стол",
    "torch" to "Факел", "stairs" to "Лестница", "column" to "Колонна", "rubble" to "Обломки", "bridge" to "Мост",
)
val interactiveProps = setOf("door", "double-door", "portcullis", "torch", "chest")

fun JsonObject.rows(key: String) = this[key].arrayValue().filterIsInstance<JsonObject>()
fun JsonObject.flag(key: String) = this[key] == JsonPrimitive(true)
fun JsonObject.decimal(key: String, default: Float = 0f) = text(key).toFloatOrNull()?.takeIf { it.isFinite() } ?: default

private fun rowPath(key: String, id: String) = sheetPath("document", key) + sheetSelector("id", JsonPrimitive(id))
private fun MapDraft.addRow(key: String, row: JsonObject): MapDraft {
    return if (document[key] is JsonArray) change(SheetPatch("insert", rowPath(key, row.text("id")), row))
    else change(SheetPatch(path = sheetPath("document", key), value = JsonArray(listOf(row))))
}

fun MapDraft.grid(visible: Boolean) = change(SheetPatch(path = sheetPath("document", "grid"),
    value = JsonObject(document["grid"].objectValue() + ("visible" to JsonPrimitive(visible)))))

fun MapDraft.lighting(enabled: Boolean) =
    change(SheetPatch(path = sheetPath("document", "lightingEnabled"), value = JsonPrimitive(enabled)))

fun MapDraft.sun(angle: Int, elevation: Int, enabled: Boolean): MapDraft {
    require(angle in 0..360 && elevation in 10..85)
    return change(SheetPatch(path = sheetPath("document", "sun"), value = buildJsonObject {
        put("angle", angle); put("elevation", elevation); put("enabled", enabled)
    }))
}

private fun MapDraft.checkCell(x: Int, y: Int) {
    require(x in 0 until document["width"].number() && y in 0 until document["height"].number()) {
        "Выберите клетку внутри карты."
    }
}

fun MapDraft.light(x: Int, y: Int, kind: String, color: String, radius: Float, intensity: Float): MapDraft {
    checkCell(x, y)
    require(document.rows("lights").count { it.text("builtinKey").isBlank() } < 32) { "Достигнут предел в 32 источника." }
    require(color.matches(Regex("#[0-9a-fA-F]{6}")) && intensity in 0f..50f && radius in .25f..32f)
    val title = when (kind) { "torch" -> "Факел"; "candle" -> "Свеча"; "magic" -> "Магия"; else -> error("Нет такого света") }
    return addRow("lights", buildJsonObject {
        put("id", Uuid.random().toString()); put("name", title); put("kind", kind); put("color", color)
        put("x", x + .5f); put("y", y + .5f); put("elevation", 0); put("height", 1)
        put("intensity", intensity); put("radius", radius); put("enabled", true); put("showMarker", true)
        put("shadows", true); put("flicker", kind != "magic"); put("offset", buildJsonArray { add(0); add(0) })
    })
}

fun MapDraft.placeObject(
    kind: String, x: Int, y: Int, rotation: Int, scale: Float, open: Boolean,
    models: Map<String, TileModel>, model: TileModel? = null, level: Int = 0,
): MapDraft {
    checkCell(x, y)
    require(kind in props && scale in .25f..8f && rotation in -360..360)
    require(model == null || (!model.hidden && model.tileType == "object" && model == models[model.id]))
    val existing = document.rows("objects")
    require(existing.size < 1000) { "Достигнут предел в 1 000 объектов." }
    val base = document.tileViews(models).firstOrNull { it.level == level && it.covers(x, y) }
    val occupied = existing.mapNotNull { item ->
        val anchor = item["placement"].objectValue()
        anchor["point"]?.number()?.takeIf { anchor.text("tileId") == base?.id }
    }.toSet()
    val index = base?.pointIndices(x, y)?.firstOrNull { it !in occupied }
    require(index != null || (model == null && level == 0)) { "Нет свободной точки размещения на этом уровне." }
    val point = if (index == null) null else base.surface(index, 0f)
    return addRow("objects", buildJsonObject {
        put("id", Uuid.random().toString()); put("kind", kind); put("rotation", rotation)
        put("scale", scale); put("open", open && kind in interactiveProps)
        put("x", point?.x ?: x + .5f); put("y", point?.y ?: y + .5f)
        if (model != null) put("modelId", model.id)
        if (index != null) put("placement", buildJsonObject { put("tileId", base.id); put("point", index) })
    })
}

fun MapDraft.toggleObject(id: String): MapDraft {
    val obj = document.rows("objects").single { it.text("id") == id }
    require(obj.text("kind") in interactiveProps)
    return change(SheetPatch(path = rowPath("objects", id) + JsonPrimitive("open"), value = JsonPrimitive(!obj.flag("open"))))
}

fun MapDraft.area(name: String, hidden: Boolean, fog: Boolean, color: String, id: String? = null): MapDraft {
    require(name.trim().length in 1..100 && color.matches(Regex("#[0-9a-fA-F]{6}")))
    val areas = document.rows("areas")
    require(id != null || areas.size < 200) { "Достигнут предел в 200 областей." }
    val area = buildJsonObject {
        if (id == null) {
            put("id", Uuid.random().toString()); put("tileIds", JsonArray(emptyList())); put("objectIds", JsonArray(emptyList()))
        } else areas.single { it.text("id") == id }.forEach { (k, v) -> put(k, v) }
        put("name", name.trim()); put("hidden", hidden); put("fog", fog); put("color", color)
    }
    return if (id == null) addRow("areas", area) else change(SheetPatch(path = rowPath("areas", id), value = area))
}

fun MapDraft.assign(areaId: String, key: String, id: String): MapDraft {
    require(key == "tiles" || key == "objects")
    require(document.rows(key).any { it.text("id") == id })
    val field = if (key == "tiles") "tileIds" else "objectIds"
    val areas = document.rows("areas")
    val ref = JsonPrimitive(id)
    val area = areas.single { it.text("id") == areaId }
    val members = area[field].arrayValue()
    val next = if (ref in members) members - ref else {
        require(areas.none { ref in it[field].arrayValue() }) { "Сначала исключите элемент из другой области." }
        members + ref
    }
    return change(SheetPatch(path = rowPath("areas", areaId) + JsonPrimitive(field), value = JsonArray(next)))
}

fun MapDraft.erase(key: String, id: String, models: Map<String, TileModel>): MapDraft {
    require(key in setOf("tiles", "objects", "lights", "areas"))
    val row = document.rows(key).singleOrNull { it.text("id") == id }
    require(row != null && id.isNotBlank()) { "Элемент не найден." }
    if (key == "tiles" || key == "objects") {
        val member = if (key == "tiles") "tileIds" else "objectIds"
        require(document.rows("areas").none { JsonPrimitive(id) in it[member].arrayValue() }) {
            "Сначала исключите элемент из области."
        }
        require(document.rows("lights").none {
            val a = it["anchor"].objectValue()
            a.text("kind") == key.dropLast(1) && a.text("id") == id
        }) { "К элементу привязан свет." }
    }
    if (key == "tiles") {
        require(document.rows("objects").none { it["placement"].objectValue().text("tileId") == id }) {
            "На плитке есть закреплённые предметы."
        }
        val tiles = document.tileViews(models)
        require(tiles.size == document.rows("tiles").size) { "Дождитесь загрузки каталога." }
        require(tiles.placements().values.none { id in it.supports }) { "На этой плитке держится верхний уровень." }
    }
    if (key == "lights") require(row.text("builtinKey").isBlank()) { "Это свет модели." }
    if (key == "areas") require(document.rows("lights").none { it.text("areaId") == id }) { "Область связана со светом." }
    val remove=SheetPatch("remove",rowPath(key,id))
    if (key=="tiles" || key=="objects") {
        val stamps=document.rows("decals")
        val kept=stamps.filterNot {
            val a=it["anchor"].objectValue()
            a.text("kind")==key.dropLast(1) && a.text("id")==id
        }
        // Keep removal and owner cleanup one undo step even when multiple decals overlap.
        if (kept.size!=stamps.size) {
            val next=applySheetPatches(current,listOf(remove))["document"].objectValue()
            val document=if (kept.isEmpty()) JsonObject(next-"decals") else JsonObject(next+("decals" to JsonArray(kept)))
            return change(SheetPatch(path=sheetPath("document"),value=document))
        }
    }
    return change(remove)
}

fun MapDraft.tags(names: List<String>): MapDraft {
    val clean = names.map { it.trim().replace(Regex("\\s+")," ") }.filter(String::isNotEmpty).distinctBy { it.lowercase() }
    require(clean.size <= 32 && clean.all { it.length <= 64 }) { "До 32 тегов длиной не более 64 символов." }
    return change(SheetPatch(path = sheetPath("document","tags"),value = JsonArray(clean.map(::JsonPrimitive))))
}
