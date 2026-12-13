package ru.dndshare.preview.maps

import ru.dndshare.preview.*

import androidx.compose.foundation.background
import ru.dndshare.client.maps.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

@Composable
internal fun MapList(startNew: Boolean = false) {
    val repo = LocalSpace.current.maps
    val nav = LocalNav.current
    var scope by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(startNew) }
    if (creating) CreateMap(repo) { creating = false }
    val group = MapGroup.entries[scope]
    val request = rememberRequest(group, cache = { repo.cachedList(group) }) { repo.list(group) }
    val drafts = rememberRequest(repo, request.revision) { repo.pendingIds() }
    val action = rememberAction()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScrollTabs(listOf("Мои карты", "Подписки", "Каталог"), scope) { scope = it }
        Box(Modifier.padding(horizontal = 16.dp)) { SearchField(query, "Название, автор или тег") { query = it } }
        if (scope == 0) ShareButton({ creating = true }, Modifier.padding(horizontal = 16.dp)) { Text("Создать карту") }
        Feedback(action)
        Loaded(request) { result ->
            val rows = result.filter { m -> (m.name + " " + m.author + " " + m.tags.joinToString()).contains(query, true) }
            LazyVerticalGrid(GridCells.Adaptive(280.dp), contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (rows.isEmpty()) item { ShareHint("Здесь пока нет карт.") }
                items(rows, key = { it.id }) { row ->
                    ShareTile(Modifier.fillMaxWidth(), onClick = { nav.go("/maps/editor/" + row.id) }) {
                        if (row.previewUrl != null) Artwork(row.previewUrl, row.name, Modifier.fillMaxWidth().height(148.dp))
                        Display(row.name, 24f)
                        if (row.id in drafts.value.orEmpty()) ShareHint("Черновик на устройстве")
                        ShareHint("${row.width.toInt()} × ${row.height.toInt()} · ${row.tileCount} плиток · ${row.objectCount} объектов")
                        if (row.author.isNotBlank()) Text(row.author)
                        if (!row.owned) ShareTextButton({
                            action.run { repo.subscribe(row.id, !row.subscribed); request.retry() }
                        }, enabled = !action.busy) { Text(if (row.subscribed) "Отписаться" else "Подписаться") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MapPage(id: String, public: Boolean = false) {
    val repo = LocalSpace.current.maps
    val nav = LocalNav.current
    val action = rememberAction()
    val request = rememberRequest(id, public) {
        if (public) SavedMap(MapDraft(repo.display(id)["map"].objectValue())) else repo.open(id)
    }
    LaunchedEffect(public) {
        if (public) while (true) { delay(5000); if (!request.loading) request.retry() }
    }
    if (public && (request.failure != null || request.value?.draft?.remote?.isEmpty() != false)) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (request.failure != null) ShareTextButton(request::retry) { Text("Подключиться снова") }
            else if (request.value == null) ShareSpinner(Modifier.size(24.dp))
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Loaded(request) { saved ->
            val map = saved.draft.remote
            if (map.isEmpty()) { ShareHint("Мастер пока не показывает карту."); return@Loaded }
            val document = map["document"].objectValue()
            val name = map.text("name")
            if (!public && document.text("kind") == "tiles" && map["owned"] == JsonPrimitive(true) && map["publishedAt"] in listOf(null, JsonNull)) {
                MapEditor(saved, request, repo)
                return@Loaded
            }
            ShareHeading(name)
            Feedback(action)
            if (!public) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShareHint("План карты", Modifier.weight(1f))
                    ShareTextButton({
                        action.run { nav.go("/maps/editor/" + repo.copy(id).text("id")) }
                    }, enabled = !action.busy) { Text("Создать копию") }
                }
            }
            if (!public && document.text("kind") == "image") {
                MapImage(document, Modifier.weight(1f).fillMaxWidth())
                return@Loaded
            }
            val catalogue = rememberRequest(id, public, map["id"], map["revision"], cache = if (public) null else repo::cachedModels) {
                if (public) repo.publicModels(id) else repo.models()
            }
            if (public && catalogue.failure != null) {
                ShareTextButton(catalogue::retry) { Text("Переподключиться") }
            } else Loaded(catalogue) { list ->
                val models = remember(list) { list.associateBy { it.id } }
                val visible = remember(map, public, models) {
                    if (public) playerScene(document, map["state"].objectValue(), models) else document
                }
                if (visible.isEmpty()) ShareHint("Ожидаем данные карты.")
                else MapPlan(visible, Modifier.weight(1f).fillMaxWidth(), models)
            }
        }
    }
}
