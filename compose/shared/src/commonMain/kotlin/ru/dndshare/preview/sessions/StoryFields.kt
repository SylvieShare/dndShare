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
import ru.dndshare.client.session.sceneBlockWidths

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

internal val blockLabels = linkedMapOf("text" to "Описание","list" to "Диалог","combat" to "Бой",
    "reward" to "Награда","image" to "Изображение") + entityLabels

@Composable
internal fun BlockFields(story: Story, values: JsonObject, creating: Boolean, set: SetStoryField) {
    val type = values.text("type")
    val content = values["data"].objectValue()
    fun update(field:String,value:JsonElement) = set("data",JsonObject(content+(field to value)))
    if (creating) ChooseRow("Содержание",blockLabels.toList(),listOf(type)) {
        if (it != type) {
            set("type",JsonPrimitive(it))
            set("data",JsonObject(emptyMap()))
            set("materialId",JsonNull)
            set("width",JsonPrimitive(sceneBlockWidths.getValue(it)))
        }
    }
    when (type) {
        "text" -> DescriptionField(content.text("text"),"Описание",minLines=4) { update("text",JsonPrimitive(it)) }
        "list" -> DialogueFields(content["rows"].arrayValue().filterIsInstance<JsonObject>()) {
            update("rows",JsonArray(it))
        }
        "combat","reward" -> {
            val field = if (type=="combat") "creatures" else "items"
            SceneEntries(story.session,type=="combat",content[field].arrayValue().filterIsInstance<JsonObject>()) {
                update(field,JsonArray(it))
            }
        }
        else -> {
            val material=type in setOf("image","material")
            val request=rememberRequest(story,type) { if (material) story.materials() else story.world() }
            Loaded(request) { source ->
                val id=if (material) values["materialId"] else content["referenceId"]
                val field=if (material) "materials" else entities[type].orEmpty()
                val records=source[field].arrayValue().filterIsInstance<JsonObject>().filter {
                    type!="image" || it.text("kind") in setOf("image","map")
                }
                val record=records.firstOrNull { it["id"].referenceId()==id.referenceId() }
                val url=record?.text("assetUrl")?.takeIf { record.text("kind") in setOf("image","map") && it.isNotBlank() }
                if (url!=null) Artwork(url,record.recordTitle(),Modifier.fillMaxWidth().height(132.dp))
                if (records.isEmpty()) ShareHint(if(type=="image") "Добавьте изображение или карту в материалы." else "Нет доступных записей.")
                else EntityPicker(blockLabels[type].orEmpty(),records,id) { next ->
                    if (material) set("materialId",next) else update("referenceId",next)
                    val selected=records.firstOrNull { it["id"].referenceId()==next.referenceId() }
                    if (selected!=null && (type!="image" || values.text("title").isBlank()))
                        set("title",JsonPrimitive(selected.recordTitle()))
                }
            }
            if (type in entities) ShareField(content.text("note"), { update("note",JsonPrimitive(it.take(20000))) },
                Modifier.fillMaxWidth(),minLines=3,label={ Text("Заметка") })
        }
    }
    val width=values.text("width").toDoubleOrNull()?.toInt() ?: sceneBlockWidths[type] ?: 300
    ChooseRow("Ширина блока", (listOf(220,260,300,320,360,380,400,480,560,640)+width).distinct().sorted()
        .map { it.toString() to it.toString() },listOf(width.toString())) { set("width",JsonPrimitive(it.toInt())) }
}
