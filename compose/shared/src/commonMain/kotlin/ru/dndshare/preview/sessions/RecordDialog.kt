package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*
import ru.dndshare.preview.*

internal val chapterLabels = linkedMapOf(
    "none" to "Без статуса", "draft" to "Черновик", "planned" to "В планах", "ready" to "Готово",
    "available" to "Доступно", "in_progress" to "В работе", "paused" to "Пауза",
    "completed" to "Завершено", "failed" to "Провалено", "skipped" to "Пропущено", "cancelled" to "Отменено",
)
internal data class WorldText(val label:String,val hint:String,val icon:DrawableResource)

internal val questFields=linkedMapOf(
    "goal" to WorldText("Цель","Что нужно сделать героям",Res.drawable.lucide_target),
    "condition" to WorldText("Условие","Условия и сроки выполнения",Res.drawable.lucide_key_round),
    "reward" to WorldText("Награда","Что получат герои за выполнение",Res.drawable.lucide_gift),
    "consequences" to WorldText("Последствия","Что изменится после успеха или провала",Res.drawable.lucide_git_fork),
    "notes" to WorldText("Заметки","Заметки для мастера",Res.drawable.lucide_notebook_pen),
)

internal fun StoryKind.textField(key:String):WorldText? = when {
    this==StoryKind.Quest -> questFields[key]
    this==StoryKind.Npc && key=="description" ->
        WorldText("Характер, мотивация и заметки","Что важно знать об этом NPC",Res.drawable.lucide_notebook_pen)
    this==StoryKind.Location && key=="description" ->
        WorldText("Описание и атмосфера","Опишите место, атмосферу и важные детали",Res.drawable.lucide_notebook_pen)
    else -> null
}

internal val questLabels = linkedMapOf(
    "planned" to "Запланировано", "active" to "В процессе", "completed" to "Выполнено", "failed" to "Провалено",
)
internal val locationKinds = linkedMapOf(
    "settlement" to "Город или поселение", "region" to "Регион", "district" to "Район", "building" to "Здание",
    "room" to "Комната или зал", "wilderness" to "Природная местность", "dungeon" to "Подземелье или пещера", "other" to "Другое место",
)
internal fun StoryKind.title() = when (this) {
    StoryKind.Arc -> "Арка"
    StoryKind.Chapter -> "Глава"
    StoryKind.Scene -> "Сцена"
    StoryKind.Block -> "Блок"
    StoryKind.Location -> "Локация"
    StoryKind.Npc -> "Персонаж мира"
    StoryKind.Quest -> "Задание"
    StoryKind.Material -> "Материал"
}

internal data class Editing(val kind: StoryKind, val previous: JsonObject? = null, val parent: Long? = null, val order: Int = 0, val afterX:Float? = null, val relation:WorldRef?=null, val delete:Boolean=false)
private fun Editing.initial(): JsonObject {
    val existing = previous
    return buildJsonObject {
        put("name", existing?.text("name").orEmpty())
        when (kind) {
            StoryKind.Location -> put("kind", "other")
            StoryKind.Quest -> put("status", "planned")
            StoryKind.Npc -> put("color", "#7c5cff")
            StoryKind.Chapter -> {
                put("arcId", requireNotNull(parent))
                put("number", (order + 1).toString())
                put("status", "draft")
            }
            StoryKind.Scene -> put("status", "draft")
            StoryKind.Block -> put("type", "text")
            StoryKind.Material -> { put("kind", "text"); put("noteStyle", "parchment") }
            else -> Unit
        }
        if (existing == null) {
            if (kind==StoryKind.Location && parent!=null) put("parentLocationId",parent)
            if (relation!=null) put("relations",JsonArray(listOf(relation.relation())))
            put("imageFocalX", .5)
            put("imageFocalY", .5)
            if (afterX!=null) put("positionX",afterX+40) else put("positionX", 60 + (order % 3) * 295)
            put("positionY", 60 + (order / 3) * 196)
        }
        existing?.forEach { (key,value) -> put(key,value) }
    }
}

@Composable
internal fun RecordDialog(
    story: Story, edit: Editing, close: () -> Unit, refresh: (Long?) -> Unit,
) {
    val initial=remember(edit) { edit.initial() }
    var values by remember(edit) { mutableStateOf(initial) }
    val drafts=LocalSpace.current.formDrafts
    val slot=remember(drafts,story.session.uuid,edit) {
        if (edit.delete || edit.kind !in worldKinds) null
        else drafts.world(story.session.uuid,edit.kind,edit.previous?.recordId(),edit.parent)
    }
    val recovery=rememberRecovery(slot,initial,{ values },close) { values=it }
    if (!recovery.ready) return
    var removing by remember(edit) { mutableStateOf(edit.delete) }
    val action = rememberAction()
    val key = if (edit.kind == StoryKind.Block) "title" else "name"
    fun set(name: String, value: JsonElement) { values = JsonObject(values + (name to value)) }
    @Composable fun field(name: String, title: String, limit: Int = 160, long: Boolean = false) {
        val spec=edit.kind.textField(name)
        ShareField(values.text(name), { set(name, JsonPrimitive(it.take(limit))) },
            Modifier.fillMaxWidth(), enabled = !action.busy, singleLine = !long,
            minLines = if (long) 3 else 1, label = { Text(spec?.label ?: title) },
            placeholder = spec?.let { { Text(it.hint) } },
            leadingIcon = spec?.let { { Icon(painterResource(it.icon),null,Modifier.size(18.dp)) } })
    }
    @Composable fun select(name: String, label: String, options: Map<String,String>) {
        ChooseRow(label, options.toList(), listOf(values.text(name))) { set(name, JsonPrimitive(it)) }
    }
    val kind = edit.kind
    val current = edit.previous
    FormDialog(
        onDismissRequest = { if (!action.busy) close() },
        title = { ShareHeading(if (removing) "Удалить запись?" else kind.title()) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                recovery.Notice()
                if (removing) {
                    Text("После удаления «" + values.text(key) + "» восстановить запись из приложения не получится.")
                } else {
                    if (kind == StoryKind.Chapter) field("number", "Номер", 24)
                    if (kind==StoryKind.Npc) DndNameField(values.text(key),values.text("raceName"),"Имя",!action.busy) {
                        set(key,JsonPrimitive(it.take(160)))
                    } else field(key, "Название", if (kind==StoryKind.Block) 200 else 160)
                    when (kind) {
                        StoryKind.Chapter, StoryKind.Scene -> {
                            select("status", "Статус", chapterLabels)
                            if (kind == StoryKind.Chapter) field("description", "Описание", 2000, true)
                            if (kind == StoryKind.Scene) {
                                val world = rememberRequest(story) { story.world() }
                                Loaded(world) { result ->
                                    EntityPicker("Локация", result["locations"].arrayValue(), values["locationId"]) {
                                        set("locationId", it)
                                    }
                                }
                            }
                            AttachmentField(story,values,::set,action)
                        }
                        StoryKind.Arc -> field("description", "Описание", 1000, true)
                        StoryKind.Location -> {
                            select("kind", "Тип", locationKinds)
                            field("description","Описание",5000,true)
                            AttachmentField(story,values,::set,action,clearable=true)
                        }
                        StoryKind.Npc -> {
                            var link by remember { mutableStateOf<String?>(null) }
                            for ((attr,label) in listOf("raceItemId" to "Раса","bestiaryItemId" to "Бестиарий")) {
                                val name=values.text(if (attr=="raceItemId") "raceName" else "bestiaryItemName")
                                ShareTextButton({ link=attr },enabled=!action.busy) { Text(label+" · "+name.ifBlank { "Выбрать" }) }
                            }
                            link?.let { attr ->
                                WorldItemPicker(story.session,attr=="raceItemId",action,{ link=null }) { item ->
                                    set(attr,item?.let { JsonPrimitive(it.id) } ?: JsonNull)
                                    set(if (attr=="raceItemId") "raceName" else "bestiaryItemName",JsonPrimitive(item?.name.orEmpty()))
                                    link=null
                                }
                            }
                            field("role","Роль")
                            field("description","Описание",5000,true)
                            field("color","Цвет #RRGGBB",7)
                            Tint(values.text("color")) { set("color",JsonPrimitive(it)) }
                            AttachmentField(story,values,::set,action,npc=true,clearable=true)
                        }
                        StoryKind.Quest -> {
                            select("status","Статус",questLabels)
                            questFields.forEach { (name,spec) ->
                                field(name,spec.label,5000,true)
                            }
                        }
                        StoryKind.Material -> {
                            MaterialFields(story,values,::set,action)
                            if (current!=null) ShareHint("Если этот материал сейчас на экране игроков, после сохранения они увидят изменения.")
                        }
                        StoryKind.Block -> BlockFields(story, values, current == null, ::set)
                    }
                    if (kind in setOf(StoryKind.Location, StoryKind.Npc, StoryKind.Material, StoryKind.Quest)) {
                        EntityRelations(story, kind, current, values, ::set)
                    }
                    if (current != null) ShareTextButton({ removing = true }, enabled = !action.busy) {
                        Text("Удалить", color = Share.colors.danger)
                    }
                }
                Feedback(action)
            }
        },
        confirmButton = {
            ShareButton({
                action.run {
                    val saved=if (removing) {
                        if (kind in worldKinds) story.deleteRecord(kind,requireNotNull(current))
                        else story.remove(kind,edit.parent,requireNotNull(current).recordId())
                        null
                    } else {
                        if (kind == StoryKind.Chapter && current == null && values["imageId"].referenceId() == null)
                            throw Problem(400,"Выберите обложку главы.")
                        if (kind == StoryKind.Scene && current == null && values["locationId"].referenceId() == null &&
                            values["imageId"].referenceId() == null) throw Problem(400, "Выберите обложку или локацию.")
                        if (kind == StoryKind.Material && values.text("kind") in setOf("text", "note") && values.text("content").isBlank())
                            throw Problem(400, "Заполните содержание материала.")
                        if (kind == StoryKind.Block && values.text("type") == "text" && values["data"].objectValue().text("text").isBlank())
                            throw Problem(400, "Заполните текст блока.")
                        if (kind == StoryKind.Block && values.text("type") in setOf("material","image") &&
                            values["materialId"].referenceId() == null) throw Problem(400,"Выберите материал.")
                        if (kind == StoryKind.Block && values.text("type") in setOf("npc","location","quest") &&
                            values["data"].objectValue()["referenceId"].referenceId() == null)
                            throw Problem(400,"Выберите запись мира.")
                        val next = if (kind==StoryKind.Block) prepareBlock(values,current) else values
                        story.save(kind, edit.parent, current, next)
                    }
                    recovery.finish()
                    close()
                    refresh(saved)
                }
            }, enabled = removing || values.text(key).isNotBlank() || kind == StoryKind.Block,
                busy = action.busy, destructive = removing) {
                Text(if (removing) "Удалить" else "Сохранить")
            }
        },
        dismissButton = { ShareTextButton({ if (removing && !edit.delete) removing = false else action.run { recovery.finish();close() } }, enabled = !action.busy) {
            Text("Отмена")
        } },
    )
}
