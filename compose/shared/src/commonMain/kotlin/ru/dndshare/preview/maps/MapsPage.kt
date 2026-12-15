package ru.dndshare.preview.maps

import ru.dndshare.preview.*

import androidx.compose.foundation.background
import ru.dndshare.client.maps.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

@Composable
internal fun MapPage(id: String, public: Boolean = false) {
    val repo = LocalSpace.current.maps
    val nav = LocalNav.current
    val action = rememberAction()
    val request = rememberRequest(id, public) {
        if (public) {
            val result = repo.display(id)
            val shown = result["display"].objectValue()
            val active = result["map"].objectValue()
            val visible = active.isNotEmpty() && shown.flag("visible") && (shown.text("mapId").isBlank() || shown.text("mapId")==active.text("id"))
            val camera = shown["camera"].objectValue()
            SavedMap(MapDraft(if (visible) JsonObject(active + ("displayCamera" to camera)) else JsonObject(emptyMap())))
        } else repo.open(id)
    }
    if (public) ScreenUpdates(id,ScreenChannel.PublicMap,request,5000L)
    if (public && (request.failure != null || request.value?.draft?.remote?.isEmpty() != false)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (request.failure != null) ShareTextButton(request::retry) { Text("Подключиться снова") }
            else if (request.value == null) ShareSpinner(Modifier.size(24.dp))
        }
        return
    }
    val open=request.value?.draft?.remote
    val editing=!public && open!=null && open["document"].objectValue().text("kind")=="tiles" &&
        open["owned"]==JsonPrimitive(true) && open["publishedAt"] in listOf(null,JsonNull)
    Column(Modifier.fillMaxSize().padding(if (editing) 0.dp else 12.dp),
        verticalArrangement=Arrangement.spacedBy(if (editing) 0.dp else 10.dp)) {
        if (!public && !editing) EditorBack()
        Loaded(request) { saved ->
            val map = saved.draft.remote
            if (map.isEmpty()) { ShareHint("Мастер пока не показывает карту."); return@Loaded }
            val document = map["document"].objectValue()
            val name = map.text("name")
            if (editing) {
                MapEditor(saved, request, repo)
                return@Loaded
            }
            ShareHeading(name)
            Feedback(action)
            if (!public) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShareHint("План карты", Modifier.weight(1f))
                    if (map.flag("owned") || map.flag("subscribed")) ShareTextButton({
                        action.run { nav.go("/maps/editor/" + repo.copy(id).text("id")) }
                    }, enabled = !action.busy) { Text("Создать копию") }
                    if (!map.flag("owned")) ShareTextButton({
                        action.run { repo.subscribe(id,!map.flag("subscribed")); request.retry() }
                    },enabled = !action.busy) { Text(if (map.flag("subscribed")) "Отписаться" else "Подписаться") }
                }
            }
            if (document.text("kind") == "image") {
                if (public) MapImage(map,id,true,Modifier.weight(1f).fillMaxWidth())
                else ShareHint("Карту на изображении можно открыть внутри сессии.")
                return@Loaded
            }
            val catalogue = rememberRequest(id, public, map["id"], map["revision"], cache = if (public) null else repo::cachedModels) {
                if (public) repo.publicModels(id) else repo.models()
            }
            if (public && catalogue.failure != null) {
                ShareTextButton(catalogue::retry) { Text("Переподключиться") }
            } else Loaded(catalogue) { list ->
                val models = remember(list) { list.associateBy { it.id } }
                val projection = remember(map,public,models) {
                    if (public) playerMap(document,map["state"].objectValue(),models) else PlayerMap(document,null)
                }
                val visible = projection.scene
                if (visible.isEmpty()) ShareHint("Ожидаем данные карты.")
                else key(map.text("id")) {
                    val view = SceneView.read(map["displayCamera"].objectValue()["view"])
                    MapPlan(visible,Modifier.weight(1f).fillMaxWidth(),models,broadcast=view,fog=projection.mask,
                        public=public,ground=projection.ground)
                }
            }
        }
    }
}
