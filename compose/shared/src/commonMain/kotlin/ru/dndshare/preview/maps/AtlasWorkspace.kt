package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class StopEditor(val base: Atlas, val route: String, val id: String, val draft: StopDraft)

internal fun Atlas.editStop(route:String,id:String):StopEditor? {
    val point=points.firstOrNull { it.text("id")==id } ?: return null
    return StopEditor(this,route,id,StopDraft.from(resolve(point)))
}

@Composable
internal fun AtlasWorkspace(book: CampaignBook, map: JsonObject?, rows: List<JsonObject>, select: (String) -> Unit) {
    var library by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val space = LocalSpace.current
    val photos = LocalPhotos.current
    val canAdd = book.ready && photos != null && rows.size < 32
    if (map == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            ShareHeading("Карты мира")
            ShareHint("Загрузите изображение, чтобы проложить маршрут приключения.")
            ShareButton({ creating = true }, enabled = canAdd) { Text("Загрузить карту") }
        }
    } else key(map.text("id")) {
        AtlasDetail(book,map) { library = true }
    }
    if (library) {
        var deleting by remember { mutableStateOf<String?>(null) }
        var renaming by remember { mutableStateOf<String?>(null) }
        var name by remember { mutableStateOf("") }
        ShareDialog(onDismissRequest = { library = false }, title = { ShareHeading("Карты мира") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareSecondaryButton({ library = false; creating = true },enabled = canAdd) { Text("Загрузить карту") }
                for (row in rows) {
                    val id = row.text("id")
                    ShareTile(Modifier.fillMaxWidth(),selected = id == map?.text("id"),
                        onClick = { select(id); library = false }) {
                        Text(row.text("name"))
                        if (row.flag("current")) ShareHint("Текущая")
                        if (renaming == id) {
                            ShareLabeledField(name,{ name = it.take(160) },"Название")
                            ShareTextButton({
                                book.save(row) { Atlas(row).rename(name) }
                                renaming = null
                            },enabled = book.ready && name.isNotBlank()) { Text("Сохранить") }
                        } else FlowRow {
                            if (!row.flag("current")) ShareTextButton({
                                book.action.run {
                                    book.service.activate(book.view,id)
                                    select(id); library = false; book.request.retry()
                                }
                            },enabled = book.ready) { Text("Сделать текущей") }
                            ShareTextButton({ renaming = id; name = row.text("name"); deleting = null }) { Text("Изменить") }
                            ShareTextButton({
                                if (deleting != id) deleting = id else book.action.run {
                                    book.service.remove(book.view,id)
                                    deleting = null; library = false; book.request.retry()
                                }
                            },enabled = book.ready) {
                                Text(if (deleting == id) "Удалить с маршрутами?" else "Удалить",color = Share.colors.danger)
                            }
                        }
                    }
                }
                Feedback(book.action)
            }
        },confirmButton = { ShareTextButton({ library = false }) { Text("Закрыть") } })
    }
    if (creating) {
        var name by remember { mutableStateOf("") }
        var imageId by remember { mutableStateOf<Long?>(null) }
        ShareDialog(onDismissRequest = { if (!book.action.busy) creating = false },
            title = { ShareHeading("Новая карта мира") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShareLabeledField(name,{ name = it.take(160) },"Название карты")
                    ShareHint(if (imageId != null) "Изображение загружено." else
                        "До 30 МБ. В Preview изображение уменьшается до 2048 пикселей и сохраняется в PNG до 8 МБ.")
                    Feedback(book.action)
                }
            },confirmButton = {
                ShareButton({
                    book.action.run {
                        if (imageId == null) {
                            val raw = photos?.pick(30*1024*1024) ?: return@run
                            imageId = space.photos.map(raw)
                        }
                        val id = book.service.create(book.view,name,requireNotNull(imageId))
                        creating = false
                        select(id)
                        book.request.retry()
                    }
                },enabled = name.isNotBlank() && canAdd,busy = book.action.busy) {
                    Text(if (imageId == null) "Выбрать файл" else "Создать")
                }
            },dismissButton = { ShareTextButton({ creating = false },enabled = !book.action.busy) { Text("Отмена") } })
    }
}

@Composable
private fun AtlasDetail(book: CampaignBook, map: JsonObject, library: () -> Unit) {
    val atlas = remember(map) { Atlas(map) }
    var chosen by remember { mutableStateOf<String?>(null) }
    val active = atlas.routes.firstOrNull { it.text("id") == chosen } ?: atlas.routes.firstOrNull()
    val route = active?.text("id")
    var actions by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StopEditor?>(null) }
    var inserting by remember { mutableStateOf(false) }
    var bendBefore by remember { mutableStateOf<String?>(null) }
    fun reset() { bendBefore = null; inserting = false }
    fun tapped(p:Offset,hit:AtlasMarker?,continueRoute:Boolean) {
        val bend=bendBefore
        when {
            route!=null && bend!=null -> book.saveAfter(map,{listOf(atlas.bend(route,bend,p.x,p.y))}) { reset() }
            route!=null && (inserting || continueRoute) -> {
                val source=hit?.point?.text("id")
                if (source!=null && !atlas.canVisit(route,source)) return
                val draft=if (hit!=null) StopDraft.from(hit.point) else StopDraft(p.x,p.y,chapters=listOfNotNull(book.chapterId))
                book.saveAfter(map,{
                    listOf(if(source!=null) atlas.visit(route,source) else atlas.stop(route,draft))
                }) { changes ->
                    val patch=changes.single()
                    val point=if (patch.op=="insert") patch.value.jsonObject else patch.value.jsonObject.rows("points").last()
                    reset()
                    val saved=book.request.value?.data?.rows("maps")?.find { it.text("id")==map.text("id") }
                    editing=saved?.let { Atlas(it).editStop(route,point.text("id")) }
                }
            }
            hit!=null -> {
                val owner=hit.route.text("id")
                chosen=owner
                editing=atlas.editStop(owner,hit.visit.text("id"))
            }
        }
    }
    Column(Modifier.fillMaxSize(),verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp),verticalAlignment = Alignment.CenterVertically) {
            ShareTextButton({ reset(); library() }) { Text("Карты мира") }
            ShareTitle(map.text("name"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            ShareTextButton(book.request::retry, enabled = !book.action.busy) { Text("Обновить") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),verticalAlignment = Alignment.CenterVertically) {
            ShareSecondaryButton({ reset(); actions = true },enabled = book.ready) { Text("Маршруты") }
            if (inserting || bendBefore != null) ShareTextButton(::reset) { Text("Готово") }
            else {
                if (route != null) ShareTextButton({ inserting = true },enabled = book.ready) { Text("+ Точка") }
                for (r in atlas.routes) ShareChip(route == r.text("id"), { chosen = r.text("id") }) {
                    Text(r.text("name"),color = r.tint())
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AtlasCanvas(atlas,route,Modifier.fillMaxSize(),book,inserting || bendBefore!=null,
                { reset() },{ chosen=it },editing,{ editing=null }) { pos,hit,quick -> tapped(pos,hit,quick) }
            if (inserting || bendBefore!=null) ShareHint(if (inserting) "Отметьте остановку или выберите существующую."
                else "Укажите место изгиба маршрута.",Modifier.align(Alignment.TopCenter).padding(6.dp)
                    .background(Share.colors.popup,MaterialTheme.shapes.small).padding(8.dp))
        }
    }
    if (actions) RoutePanel(book,atlas,active,
        select = { chosen = it }, stop = { editing = it; actions = false },
        add = { inserting = true; actions = false },
        bend = { bendBefore = it; actions = false },
        close = { actions = false })
}
