package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal typealias SetStoryField = (String, JsonElement) -> Unit

@Composable
internal fun SessionImagePicker(story: Story, npc: Boolean, values: JsonObject, set: SetStoryField) {
    val request = rememberRequest(story, npc) { story.images(npc) }
    val image = values.text("imageId")
    Loaded(request) { rows ->
        val selected = rows.find { it.text("id") == image }
        val url = selected?.text("url") ?: values.text("imageUrl").takeIf { it.isNotBlank() && image.isNotEmpty() }
        if (url != null) Artwork(url, "Обложка", Modifier.fillMaxWidth().height(130.dp))
        ChooseRow("Обложка", rows.map { it.text("id") to listOf(it.text("categoryLabel"), it.text("label"))
            .filter { s -> s.isNotBlank() }.joinToString(" · ") }, listOf(image)) { value ->
            set("imageId", JsonPrimitive(value.toLong()))
            set("imageFocalX", JsonPrimitive(.5))
            set("imageFocalY", JsonPrimitive(.5))
        }
    }
}

@Composable
internal fun EntityPicker(title: String, rows: List<JsonElement>, current: JsonElement?, select: (JsonElement) -> Unit) {
    val options = rows.filterIsInstance<JsonObject>().map { it.text("id") to it.recordTitle() }
    ChooseRow(title, listOf("" to "Без привязки") + options, listOf(current.referenceId()?.toString().orEmpty())) { next ->
        select(next.toLongOrNull()?.let(::JsonPrimitive) ?: JsonNull)
    }
}

private val entities = mapOf("location" to "locations", "npc" to "npcs", "quest" to "quests", "material" to "materials")
private val entityLabels = mapOf("location" to "Локация", "npc" to "Персонаж", "quest" to "Задание", "material" to "Материал")

@Composable
internal fun EntityRelations(story: Story, kind: StoryKind, previous: JsonObject?, values: JsonObject, set: SetStoryField) {
    val request = rememberRequest(story) { story.world() to story.materials() }
    Loaded(request) { (world, library) ->
        if (kind == StoryKind.Location) {
            EntityPicker("Родительская локация",
                JsonArray(world["locations"].arrayValue().filterNot { it.objectValue().text("id") == previous?.text("id") }),
                values["parentLocationId"]) { set("parentLocationId", it) }
        }
        val targets = remember(world, library, kind, previous) {
            buildMap {
                for ((type, key) in entities) {
                    val source = if (type == "material") library else world
                    for (row in source[key].arrayValue().filterIsInstance<JsonObject>()) {
                        if (kind.endpoint == key && row.text("id") == previous?.text("id")) continue
                        put(type + "/" + row.text("id"), entityLabels.getValue(type) + " · " + row.recordTitle())
                    }
                }
            }
        }
        val active = values["relations"].arrayValue().filterIsInstance<JsonObject>()
        fun code(row: JsonObject) = row.text("type") + "/" + row.text("id")
        ShareHeading("Связи")
        for (row in active) {
            val label = targets[code(row)] ?: "Связь №" + row.text("id")
            ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised) {
                Text(label)
                ShareField(row.text("note"), { note ->
                    set("relations", JsonArray(active.map { if (it === row) JsonObject(it + ("note" to JsonPrimitive(note.take(500)))) else it }))
                }, Modifier.fillMaxWidth(), label = { Text("Заметка о связи") })
                ShareTextButton({ set("relations", JsonArray(active - row)) }) { Text("Убрать связь") }
            }
        }
        val options = targets.filterKeys { key -> active.none { code(it) == key } }
        if (options.isNotEmpty()) ChooseRow("Связать с записью", options.toList(), emptyList()) { value ->
            val linked = buildJsonObject {
                put("type", value.substringBefore('/')); put("id", value.substringAfter('/').toLong()); put("note", JsonNull)
            }
            set("relations", JsonArray(active + linked))
        }
    }
}

@Composable
internal fun BlockFields(story: Story, values: JsonObject, creating: Boolean, set: SetStoryField) {
    val type = values.text("type")
    if (creating) ChooseRow("Содержание", listOf("text" to "Текст") + entityLabels.toList(), listOf(type)) {
        if (it != type) {
            set("type", JsonPrimitive(it))
            set("data", JsonObject(emptyMap()))
            set("materialId", JsonNull)
        }
    }
    val content = values["data"].objectValue()
    if (type in entities) {
        val request = rememberRequest(story, type) { if (type == "material") story.materials() else story.world() }
        Loaded(request) { source ->
            val id = if (type == "material") values["materialId"] else content["referenceId"]
            EntityPicker(entityLabels.getValue(type), source[entities.getValue(type)].arrayValue(), id) {
                if (type == "material") set("materialId", it)
                else set("data", JsonObject(content + ("referenceId" to it)))
            }
        }
    }
    if (type == "text" || type in entities) {
        val name = if (type == "text") "text" else "note"
        ShareField(content.text(name), {
            set("data", JsonObject(content + (name to JsonPrimitive(it.take(20000)))))
        }, Modifier.fillMaxWidth(), minLines = 4, label = { Text(if (name == "text") "Текст" else "Заметка") })
    }
}
