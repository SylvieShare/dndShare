package ru.dndshare.preview.maps

import ru.dndshare.preview.*

import ru.dndshare.client.maps.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    if (public) {
        TableScreen(id)
        return
    }
    val request = rememberRequest(repo,id) { repo.open(id) }
    val open=request.value?.draft?.remote
    val editing=open!=null && open["document"].objectValue().text("kind")=="tiles" &&
        open["owned"]==JsonPrimitive(true) && open["publishedAt"] in listOf(null,JsonNull)
    Column(Modifier.fillMaxSize().padding(if (editing) 0.dp else 12.dp),
        verticalArrangement=Arrangement.spacedBy(if (editing) 0.dp else 10.dp)) {
        if (!editing) EditorBack()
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShareHint("План карты", Modifier.weight(1f))
                if (map.flag("owned") || map.flag("subscribed")) ShareTextButton({
                    action.run { nav.go("/maps/editor/" + repo.copy(id).text("id")) }
                }, enabled = !action.busy) { Text("Создать копию") }
                if (!map.flag("owned")) ShareTextButton({
                    action.run { repo.subscribe(id,!map.flag("subscribed")); request.retry() }
                },enabled = !action.busy) { Text(if (map.flag("subscribed")) "Отписаться" else "Подписаться") }
            }
            if (document.text("kind") == "image") {
                ShareHint("Карту на изображении можно открыть внутри сессии.")
                return@Loaded
            }
            LibraryScene(map)
        }
    }
}

@Composable
internal fun ColumnScope.LibraryScene(map:JsonObject) {
    val repo=LocalSpace.current.maps
    val catalogue=rememberRequest(repo,map["id"],map["revision"],cache=repo::cachedModels) { repo.models() }
    ShareTextButton(catalogue::retry,enabled=!catalogue.loading) { Text("Обновить модели") }
    Loaded(catalogue) { list ->
        val models=remember(list) { list.associateBy { it.id } }
        MapPlan(map["document"].objectValue(),Modifier.weight(1f).fillMaxWidth(),models,
            initial3D=true,modelRefresh=catalogue.revision)
    }
}
