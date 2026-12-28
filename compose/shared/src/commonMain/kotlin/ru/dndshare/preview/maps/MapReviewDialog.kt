package ru.dndshare.preview.maps

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

private val MapPart.label get()=when(this) {
    MapPart.Title -> "Название"
    MapPart.Grid -> "Сетка"
    MapPart.Tags -> "Теги"
    MapPart.Cameras -> "Ракурсы"
    MapPart.Scene -> "Сцена и связанные объекты"
}

private fun SavedMap.summary(part:MapPart):String {
    val doc=draft.document
    return when(part) {
        MapPart.Title -> title
        MapPart.Grid -> if (doc["grid"].objectValue()["visible"]!=JsonPrimitive(false)) "Включена" else "Выключена"
        MapPart.Tags -> doc["tags"].arrayValue().joinToString(" · ") { it.jsonPrimitive.content }.ifBlank { "Без тегов" }
        MapPart.Cameras -> doc.rows("cameras").joinToString("\n") { row ->
            val view=SceneView.read(row["view"])
            val name=row.text("name")
            if (view==null) name else {
                fun point(v:Vertex)=listOf(v.x,v.z,v.y).joinToString(", ") { (kotlin.math.round(it*100)/100).toString() }
                name+" · "+point(view.position)+" → "+point(view.target)+" · ширина "+view.width
            }
        }.ifBlank { "Нет ракурсов" }
        MapPart.Scene -> listOf(doc.text("width")+" × "+doc.text("height"),
            "Плиток "+doc.rows("tiles").size,"Объектов "+doc.rows("objects").size,
            "Источников света "+doc.rows("lights").size,
            "Областей "+doc.rows("areas").size,"Декалей "+doc.rows("decals").size).joinToString(" · ")
    }
}

@Composable
internal fun MapReviewDialog(repo:Maps,saved:SavedMap,models:Map<String,TileModel>,close:()->Unit,
                            lost:()->Unit,accept:(SavedMap)->Unit) {
    val task=rememberAction()
    val request=rememberRequest(repo,saved,retainOnFailure=false) { repo.review(saved) }
    val review=request.value
    var choices by remember(review) { mutableStateOf(emptyMap<MapPart,MapSource>()) }
    var preview by remember(review) { mutableStateOf<MapSource?>(null) }
    LaunchedEffect(request.failure,task.error) {
        if ((request.failure!=null || task.error!=null) && repo.cached(saved.id)==null) lost()
    }
    FormDialog(onDismissRequest={ if (!task.busy) close() },scrollable=true,
        title={ ShareHeading("Две версии карты") },text={
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Loaded(request) { pair ->
                    ShareHint(if (pair.conflicts.isEmpty()) "Спорных изменений больше нет. Можно объединить версии."
                        else "Выберите вариант для каждого отличия. Независимые правки сохранятся вместе.")
                    for (part in pair.conflicts) {
                        ShareTitle(part.label)
                        for (source in MapSource.entries) {
                            val local=source==MapSource.Device
                            val map=if (local) saved else pair.server
                            ShareTile(Modifier.fillMaxWidth(),selected=choices[part]==source,enabled=!task.busy,
                                onClick={ choices=choices+(part to source) },color=Share.colors.raised) {
                                ShareHint(if (local) "На устройстве" else "На сервере · версия "+map.draft.remote.text("revision"))
                                Text(map.summary(part))
                                if (part==MapPart.Scene && map.draft.document.rows("tiles").isNotEmpty()) {
                                    ShareTextButton({ preview=if (preview==source) null else source }) {
                                        Text(if (preview==source) "Скрыть превью" else "Посмотреть сцену")
                                    }
                                    if (preview==source) key(source) {
                                        SnapshotScene(PreviewScene(map.draft.document,models,"","")) {}
                                    }
                                }
                            }
                        }
                    }
                    ShareHint("Выбор заменит текущий черновик на устройстве. Для отправки на сервер нажмите «Сохранить карту» в редакторе.")
                    ShareTextButton({ task.error=null;request.retry() },enabled=!task.busy && !request.loading) { Text("Обновить сравнение") }
                }
                Feedback(task)
            }
        },confirmButton={
            ShareButton({
                if (review!=null) task.run { accept(repo.resolve(review,choices)) }
            },enabled=review!=null && !request.loading && review.conflicts.all { it in choices },busy=task.busy) {
                Text("Применить выбор")
            }
        },dismissButton={ ShareTextButton(close,enabled=!task.busy) { Text("Позже") } })
}
