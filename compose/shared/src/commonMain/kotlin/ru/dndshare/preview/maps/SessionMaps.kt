package ru.dndshare.preview.maps

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun SessionMaps(book: CampaignBook, data: JsonObject, open: (String) -> Unit) {
    val view = book.view
    val space = LocalSpace.current
    val repo = space.sessions
    val screen = publicScreenLink(view.session.displayCode,map=true)
    val request = book.request
    val action = rememberAction()
    var background by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<JsonObject?>(null) }
    ShareHeading("Карты приключения")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareButton({ adding = true }, enabled = !action.busy) { Text("Добавить карту") }
        PublicScreenActions(screen, "Экран карты", "Копировать ссылку на экран карты")
        ShareTextButton(request::retry) { Text("Обновить") }
    }
    Feedback(action)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val display = data["display"].objectValue()
        val maps = data["maps"].arrayValue().filterIsInstance<JsonObject>()
        if (maps.isEmpty()) ShareHint("Можно добавить независимую копию из личной библиотеки.")
        for (map in maps) {
            val id = map.text("id")
            val active = display["visible"] == JsonPrimitive(true) && display.text("mapId") == id
            ShareTile(Modifier.fillMaxWidth(), selected = active) {
                val document = map["document"].objectValue()
                ShareHeading(map.text("name"))
                ShareHint(document.text("width") + " × " + document.text("height"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShareSecondaryButton({ open(id) }, enabled = !action.busy) { Text("Открыть") }
                    ShareButton({
                        action.run { repo.showMap(view, display, id, !active); request.retry() }
                    }, enabled = !action.busy) { Text(if (active) "Скрыть" else "Показать игрокам") }
                    ShareTextButton({ removing = map }, enabled = !action.busy) { Text("Удалить") }
                }
            }
        }
    }
    if (background) CreateImageMap(book,{ background=false },open)
    if (adding) {
        val picker=rememberAction()
        fun cancel() { if (!picker.busy) adding=false }
        FormDialog(onDismissRequest=::cancel,width=980.dp,title={ ShareHeading("Добавить карту") },
            text={
                MapLibrary(action=picker,choose={ row ->
                    val id=repo.addMap(view,row)
                    adding=false
                    request.retry()
                    open(id)
                })
            },
            dismissButton={
                if (LocalPhotos.current!=null) ShareSecondaryButton({
                    adding=false; background=true
                },enabled=!picker.busy) { Text("Из изображения") }
            },
            confirmButton={ ShareTextButton(::cancel,enabled=!picker.busy) { Text("Отмена") } })
    }
    removing?.let { row ->
        ShareDialog(onDismissRequest = { removing = null }, title = { ShareHeading("Удалить карту из сессии?") },
            text = { Text("Копия «" + row.text("name") + "» будет удалена. Исходная карта останется в библиотеке.") },
            confirmButton = { ShareButton({ action.run {
                repo.removeMap(view,row.text("id")); removing = null; request.retry()
            } }, busy = action.busy, destructive = true) { Text("Удалить") } },
            dismissButton = { ShareTextButton({ removing = null }) { Text("Отмена") } })
    }
}
