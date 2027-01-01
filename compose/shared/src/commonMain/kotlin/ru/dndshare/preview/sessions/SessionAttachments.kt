package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Stage files in the current draft. Mutating the entity or the public
 * display always requires a separate, explicit action by the GM. */
@Composable
internal fun MaterialFields(story:Story,values:JsonObject,set:SetStoryField,action:Action) {
    val kind=values.text("kind")
    val text=kind=="text" || kind=="note"
    var savedImage by remember { mutableStateOf(values.takeIf { kind=="image" || kind=="map" }) }
    var savedVideo by remember { mutableStateOf(values.takeIf { kind=="video" }) }
    if (!action.busy) ChooseRow("Тип",materialTypes.toList(),listOf(kind)) { next ->
        if (next!=kind) {
            when (kind) {
                "image","map" -> savedImage=values
                "video" -> savedVideo=values
            }
            val old=when(next) {
                "image","map" -> savedImage
                "video" -> savedVideo
                else -> null
            }
            set("kind",JsonPrimitive(next))
            if (next=="note" && values.text("noteStyle") !in noteTypes)
                set("noteStyle",JsonPrimitive("parchment"))
            set("assetId",old?.get("assetId") ?: JsonNull)
            set("assetUrl",old?.get("assetUrl") ?: JsonNull)
        }
    } else ShareHint(materialTypes[kind].orEmpty())
    if (text) {
        if (kind=="note") ChooseRow("Стиль",noteTypes.toList(),listOf(values.text("noteStyle"))) {
            set("noteStyle",JsonPrimitive(it))
        }
        ShareField(values.text("content"),{ set("content",JsonPrimitive(it.take(20000))) },Modifier.fillMaxWidth(),
            minLines=4,enabled=!action.busy,label={ Text(if (kind=="note") "Текст записки" else "Содержание") })
        if (values.text("caption").isNotBlank()) ShareHint("Подпись сохранена · "+values.text("caption"))
    } else {
        AttachmentField(story,values,set,action,material=true,video=kind=="video")
        ShareField(values.text("caption"),{ set("caption",JsonPrimitive(it.take(2000))) },Modifier.fillMaxWidth(),
            minLines=2,enabled=!action.busy,label={ Text("Подпись") })
    }
}

@Composable
internal fun AttachmentField(
    story:Story,values:JsonObject,set:SetStoryField,action:Action,material:Boolean=false,
    npc:Boolean=false,video:Boolean=false,clearable:Boolean=false,
) {
    val picker=LocalUploads.current
    val kind=if (video) UploadKind.Video else UploadKind.Image
    val idKey=if (material) "assetId" else "imageId"
    val urlKey=if (material) "assetUrl" else "imageUrl"
    val current=values[idKey].referenceId()?.takeIf { it>0 }
    val link=values.text(urlKey)
    var choosing by remember(npc,kind) { mutableStateOf(false) }
    fun select(id:Long?,url:String?) {
        if (id==current) return
        if (npc) worldImageChange(StoryKind.Npc,id).forEach { (key,value) -> set(key,value) }
        else {
            set(idKey,id?.let(::JsonPrimitive) ?: JsonNull)
            if (!material) {
                set("imageFocalX",JsonPrimitive(.5))
                set("imageFocalY",JsonPrimitive(.5))
            }
        }
        set(urlKey,url?.let(::JsonPrimitive) ?: JsonNull)
    }

    if (current!=null) {
        if (video) ShareHint("Видеофайл выбран")
        else if (link.isNotBlank()) Artwork(link,values.text("name"),Modifier.fillMaxWidth().height(150.dp),fit=true)
        else ShareHint("Изображение выбрано")
    }
    if (!video) ShareSecondaryButton({ choosing=true },enabled=!action.busy) {
        Text(if (current==null) "Из каталога" else "Сменить изображение")
    }
    if (picker!=null) {
        ShareTextButton({ action.run {
            val file=picker.attachment(kind)
            if (file!=null) select(file.id,file.url)
        } },enabled=!action.busy) {
            Text(if (video) "Загрузить видео" else "Загрузить изображение")
        }
        ShareHint("До "+kind.limitMb+" МБ. Файл загружается сразу. Нажмите «Сохранить», чтобы прикрепить его к записи.")
    }
    if (clearable && current!=null) ShareTextButton({ select(null,null) },enabled=!action.busy) { Text("Убрать изображение") }
    if (choosing) ImageCatalogue(story,npc,current,{ choosing=false }) { id,url ->
        select(id,url)
        choosing=false
    }
}

@Composable
internal fun ImageCatalogue(
    story:Story,npc:Boolean,current:Long?,close:()->Unit,
    action:Action?=null,upload:(()->Unit)?=null,pick:(Long,String)->Unit,
) {
    val busy=action?.busy==true
    val request=rememberRequest(story,npc) { story.images(npc) }
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    ShareDialog(onDismissRequest={ if(!busy)close() },title={ ShareHeading(if (npc) "Портреты" else "Изображения") },text={
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if (action!=null) Feedback(action)
            if (upload!=null) ShareSecondaryButton(upload,enabled=!busy) { Text("Загрузить изображение") }
            SearchField(search,"Найти изображение") { search=it }
            Loaded(request) { library ->
                val categories=library.map { it.text("categoryLabel") }.filter { it.isNotBlank() }.distinct()
                if (categories.size>1) ScrollTabs(listOf("Все")+categories,categories.indexOf(category)+1) {
                    category=categories.getOrNull(it-1).orEmpty()
                }
                val rows=remember(library,search,category) { library.filter {
                    (category.isBlank() || it.text("categoryLabel")==category) &&
                        listOf("label","categoryLabel").any { key -> it.text(key).contains(search.trim(),true) } &&
                        it["id"].referenceId()?.let { id -> id>0 }==true && it.text("url").isNotBlank()
                } }
                if (rows.isEmpty()) ShareHint(if (library.isEmpty()) "Каталог пока пуст." else "Нет совпадений.")
                val list=androidx.compose.foundation.lazy.rememberLazyListState()
                LaunchedEffect(rows) {
                    val index=rows.indexOfFirst { it["id"].referenceId()==current }
                    if (rows.isNotEmpty()) list.scrollToItem(index.coerceAtLeast(0))
                }
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max=410.dp),
                    state=list,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    items(rows.size) { i ->
                        val entry=rows[i]
                        val id=requireNotNull(entry["id"].referenceId())
                        val label=entry.text("label")
                        val url=entry.text("url")
                        ShareTile(Modifier.fillMaxWidth(),selected=id==current,enabled=!busy,onClick={ pick(id,url) },
                            padding=PaddingValues(8.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Artwork(url,label,Modifier.size(108.dp,78.dp),fit=true)
                                Column(Modifier.weight(1f)) {
                                    ShareHint(entry.text("categoryLabel"))
                                    Text(label)
                                }
                            }
                        }
                    }
                }
            }
        }
    },confirmButton={ ShareTextButton(close,enabled=!busy) { Text("Закрыть") } })
}

@Composable
internal fun BroadcastMaterial(row:JsonObject,enabled:Boolean) {
    val display=LocalSessionDisplay.current ?: return
    val current=display.state.value
    val active=current?.takeIf { it.text("mode")=="material" && it["materialId"]==row["id"] }
    var confirmation by remember(row["id"]) { mutableStateOf<Pair<JsonObject,JsonObject>?>(null) }
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if (active!=null) {
            ShareHint(if (active.isShowing()) "Материал на экране" else "Экран затемнён")
            DisplayCommands(display,active,enabled)
        } else ShareTextButton({
            if (current!=null) {
                confirmation=current to row
                display.action.error=null
            }
        },enabled=enabled && display.ready) { Text("Показать игрокам") }
        if (display.state.failure!=null) {
            ShareHint(display.state.failure.orEmpty())
            ShareTextButton(display::refresh,enabled=!display.action.busy) { Text("Обновить экран") }
        }
        if (confirmation==null) Feedback(display.action)
    }
    confirmation?.let { (before,item) ->
        val fresh=before["revision"]==current?.get("revision") && item==row
        ShareDialog(onDismissRequest={ if (!display.action.busy) confirmation=null },
            title={ ShareHeading("Показать материал игрокам?") },
            text={ Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(item.text("name"))
                ShareHint(if (fresh) "Материал появится на подключённых экранах игроков."
                    else "Экран или материал изменился. Откройте показ заново.")
                Feedback(display.action)
            } },
            confirmButton={ ShareButton({
                display.show(before,item) { confirmation=null }
            },enabled=enabled && display.ready && fresh,busy=display.action.busy) { Text("Показать") } },
            dismissButton={ ShareTextButton({ confirmation=null },enabled=!display.action.busy) { Text("Отмена") } })
    }
}

// Keep the platform video surface out of the scrolling card. An explicit
// preview avoids starting sound in a session when a GM just selects a record.
@Composable
internal fun VideoPreview(item:JsonObject,enabled:Boolean) {
    var playing by remember(item) { mutableStateOf(false) }
    ShareSecondaryButton({ playing=true },enabled=enabled) { Text("Посмотреть видео") }
    if (playing) ShareDialog(onDismissRequest={ playing=false },title={ ShareHeading("Предпросмотр видео") },
        text={
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ShareHint("Только на этом устройстве")
                Box(Modifier.fillMaxWidth().aspectRatio(16f/9f)) {
                    MaterialVideo(item.text("assetUrl"),Modifier.fillMaxSize())
                }
            }
        },
        confirmButton={ ShareTextButton({ playing=false }) { Text("Закрыть") } })
}
