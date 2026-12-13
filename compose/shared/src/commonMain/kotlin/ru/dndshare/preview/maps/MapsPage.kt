package ru.dndshare.preview.maps

import ru.dndshare.preview.*

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clipToBounds
import ru.dndshare.client.maps.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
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
            if (!public && map["owned"] == JsonPrimitive(true) && map["publishedAt"] in listOf(null, JsonNull)) {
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
            if (public && (map["state"].objectValue()["fog"] != JsonPrimitive(false) ||
                    document["areas"].arrayValue().isNotEmpty() || document["zones"].arrayValue().isNotEmpty())) {
                ShareHint("Для карты с областями видимости нужен полный экран трансляции.")
            } else MapPlan(document, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

private data class Cell(val x: Float, val y: Float, val level: Int, val model: String, val width: Int, val height: Int, val angle: Int)

@Composable
internal fun MapPlan(
    document: JsonObject, modifier: Modifier, models: Map<String, TileModel> = emptyMap(),
    place: ((Int, Int) -> Unit)? = null,
) {
    val tap by rememberUpdatedState(place)
    val columns = document["width"].number(1).coerceIn(1, 2000)
    val rows = document["height"].number(1).coerceIn(1, 2000)
    val tiles = remember(document, models) {
        document["tiles"].arrayValue().map {
            val tile = it.objectValue()
            val model = models[tile.text("modelId")]
            val angle = tile["rotation"].number()
            val turned = angle % 180 != 0
            Cell(tile["x"].number().toFloat(), tile["y"].number().toFloat(), tile["level"].number(), tile.text("modelId"),
                (if (turned) model?.height else model?.width) ?: 1,
                (if (turned) model?.width else model?.height) ?: 1, angle)
        }.sortedBy { it.level }
    }
    val markers = remember(document) {
        document["objects"].arrayValue().mapNotNull { raw ->
            val row = raw.objectValue()
            val x = row.text("x").toFloatOrNull() ?: return@mapNotNull null
            val y = row.text("y").toFloatOrNull() ?: return@mapNotNull null
            Offset(x, y)
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var translation by remember { mutableStateOf(Offset.Zero) }
    val colors = Share.colors
    Box(modifier.background(colors.surface, MaterialTheme.shapes.medium)) {
        Canvas(Modifier.fillMaxSize().clipToBounds().pointerInput(columns, rows) {
            detectTapGestures { point ->
                val side = minOf(size.width.toFloat() / columns, size.height.toFloat() / rows) * .9f * scale
                val x = kotlin.math.floor((point.x - size.width / 2f - translation.x) / side + columns / 2f).toInt()
                val y = kotlin.math.floor((point.y - size.height / 2f - translation.y) / side + rows / 2f).toInt()
                if (x in 0 until columns && y in 0 until rows) tap?.invoke(x, y)
            }
        }.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(.35f, 16f)
                translation += pan
            }
        }) {
            val side = minOf(size.width / columns, size.height / rows) * .9f * scale
            val origin = center + translation - Offset(columns * side / 2, rows * side / 2)
            for (tile in tiles) {
                val start = origin + Offset(tile.x * side, tile.y * side)
                val color = lerp(colors.active, colors.accent, ((tile.model.hashCode() and 15) / 30f + .12f))
                val w = tile.width * side
                val h = tile.height * side
                drawRect(color, start, Size(w, h))
                if (side > 10f) {
                    val middle = start + Offset(w / 2, h / 2)
                    val mark = when (tile.angle) {
                        90 -> Offset(w / 2, 0f)
                        180 -> Offset(0f, h / 2)
                        270 -> Offset(-w / 2, 0f)
                        else -> Offset(0f, -h / 2)
                    }
                    drawLine(colors.highlight, middle + mark * .6f, middle + mark * .9f, 2f)
                }
            }
            if (side > 5f) {
                for (x in 0..columns) {
                    val top = origin + Offset(x * side, 0f)
                    drawLine(colors.muted.copy(alpha = .25f), top, top + Offset(0f, rows * side))
                }
                for (y in 0..rows) {
                    val start = origin + Offset(0f, y * side)
                    drawLine(colors.muted.copy(alpha = .25f), start, start + Offset(columns * side, 0f))
                }
            }
            markers.forEach { drawCircle(colors.highlight, side * .24f, origin + it * side) }
            drawRect(colors.outline, origin, Size(columns * side, rows * side), style = Stroke(1f))
        }
        Row(Modifier.align(Alignment.BottomCenter).background(colors.header, MaterialTheme.shapes.medium)) {
            ShareTextButton({ scale = (scale / 1.4f).coerceAtLeast(.35f) }) { Text("−") }
            ShareTextButton({ scale = 1f; translation = Offset.Zero }) { Text("Вписать") }
            ShareTextButton({ scale = (scale * 1.4f).coerceAtMost(16f) }) { Text("+") }
        }
    }
}
