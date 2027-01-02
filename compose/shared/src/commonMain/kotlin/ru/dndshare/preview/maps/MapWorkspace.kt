package ru.dndshare.preview.maps

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.SheetPatch
import ru.dndshare.client.maps.rows
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Null means the desk was just opened. Empty means the GM explicitly returned to the library. */
internal fun deskSelection(rows:List<JsonObject>,display:JsonObject,selection:String?):JsonObject? {
    if (selection!=null) return rows.find { it.text("id")==selection }
    return rows.find { it.text("id")==display.text("mapId") } ?: rows.firstOrNull()
}

internal class CampaignBook(
    val view: SessionView, val kind: MapBook, val service: CampaignMaps,
    val request: Request<MapSnapshot>, val action: Action,
    val chapterId:Long?,val openChapter:(JsonObject)->Unit,
) {
    val ready get() = !action.busy && !request.loading && request.failure == null

    fun save(map: JsonObject, change: () -> SheetPatch) = saveTogether(map) { listOf(change()) }

    fun saveTogether(map: JsonObject, change: () -> List<SheetPatch>) = saveAfter(map,change) {}

    fun saveAfter(map:JsonObject,change:()->List<SheetPatch>,committed:(List<SheetPatch>)->Unit) {
        if (ready) submit(map,change,committed)
    }

    val canFinishGeometry get() = !action.busy && request.failure==null &&
        request.value?.let { it.conflict==null }==true

    fun saveGeometry(map:JsonObject,change:()->SheetPatch,committed:(SheetPatch)->Unit={}) {
        if (canFinishGeometry) submit(map,{ listOf(change()) }) { committed(it.single()) }
    }

    private fun submit(map:JsonObject,change:()->List<SheetPatch>,committed:(List<SheetPatch>)->Unit) {
        val patch = try { change() } catch (e: IllegalArgumentException) {
            action.error = e.message ?: "Проверьте параметры."
            return
        }
        action.run {
            try {
                request.value = service.apply(view, kind, map, patch)
                if (request.value?.conflict == null) committed(patch)
            } catch (e: Problem) {
                if (e.status in setOf(401,403,404)) request.value = null
                request.retry()
                throw e
            }
        }
    }
}

@Composable
internal fun MapWorkspace(view: SessionView, kind: MapBook,chapterId:Long?,openChapter:(JsonObject)->Unit) {
    if (!view.master) return
    val repo = LocalSpace.current.campaignMaps
    val request = rememberRequest(view.session.uuid, kind) { repo.load(view, kind) }
    val action = rememberAction()
    ScreenUpdates(view.session.uuid,if (kind==MapBook.World) ScreenChannel.World else ScreenChannel.Map,
        request,30000L,action)
    val latestChapter by rememberUpdatedState(openChapter)
    val book = remember(view,request,kind,chapterId) { CampaignBook(view,kind,repo,request,action,chapterId) { latestChapter(it) } }
    var selected by rememberSaveable(view.session.uuid, kind.name) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (action.busy) ShareSpinner(Modifier.size(20.dp).align(Alignment.CenterHorizontally))
        if (action.error != null) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(action.error.orEmpty(), Modifier.weight(1f), color = Share.colors.danger)
            ShareTextButton({ action.error = null; request.retry() }) { Text("Обновить") }
        }
        Loaded(request) { snapshot ->
            val conflict = snapshot.conflict
            if (conflict != null) {
                MapConflictPanel(book,conflict)
                return@Loaded
            }
            val data = snapshot.data
            val rows = data.rows("maps")
            val map=deskSelection(rows,data["display"] as? JsonObject ?: JsonObject(emptyMap()),
                if (kind==MapBook.World) selected.orEmpty() else selected)
            if (kind==MapBook.Table && selected==null && map!=null) SideEffect { selected=map.text("id") }
            when {
                kind == MapBook.World -> {
                    val current = map ?: rows.firstOrNull { it["current"] == JsonPrimitive(true) } ?: rows.firstOrNull()
                    AtlasWorkspace(book, current, rows) { selected = it }
                }
                map == null -> Page { SessionMaps(book, data) { selected = it } }
                else -> key(map.text("id")) { TacticalWorkspace(book, map) { selected = "" } }
            }
        }
    }
}
