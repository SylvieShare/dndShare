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
    val nav = LocalNav.current
    val request = book.request
    val action = rememberAction()
    var background by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<JsonObject?>(null) }
    ShareHeading("Карты приключения")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareButton({ adding = true }, enabled = !action.busy) { Text("Добавить карту") }
        ShareSecondaryButton({ nav.go("/map-screen/" + view.session.displayCode) }) { Text("Экран карты") }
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
        val library = rememberRequest(space) { space.maps.list(MapGroup.Mine) }
        var selected by remember { mutableStateOf<String?>(null) }
        ShareDialog(onDismissRequest = { adding = false },
            title = { ShareHeading("Добавить карту") },
            text = { Column {
                if (LocalPhotos.current != null) ShareSecondaryButton({
                    adding=false; background=true
                },enabled=!action.busy) { Text("Из изображения") }
                Loaded(library) { rows ->
                    if (rows.isEmpty()) ShareHint("Библиотека пуста.")
                    else ChooseRow("Карта", rows.map { it.id to it.name }, listOfNotNull(selected)) { selected = it }
                }
                Feedback(action)
            } },
            confirmButton = { ShareButton({ action.run {
                repo.addMap(view, requireNotNull(selected))
                adding = false
                request.retry()
            } }, enabled = selected != null, busy = action.busy) { Text("Добавить") } },
            dismissButton = { ShareTextButton({ adding = false }) { Text("Отмена") } })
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
