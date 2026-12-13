package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.shape.CircleShape
import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun Option(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        ShareSwitch(checked, change)
    }
}

@Composable
internal fun Tint(color: String, change: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (tint in listOf("#ffb05b", "#fff2cf", "#a38bfc", "#79bbff", "#49d89c", "#e47282")) {
            ShareChip(tint == color, { change(tint) }, Modifier.semantics { contentDescription = "Цвет $tint" }) {
                Box(Modifier.size(14.dp).background(Color(tint.drop(1).toInt(16) or 0xff000000.toInt()), CircleShape))
            }
        }
    }
}

@Composable
internal fun LightSettings(
    doc: JsonObject, edit: ((MapDraft) -> MapDraft) -> Unit, select: (BrushTool) -> Unit, close: () -> Unit,
) {
    val sun = doc["sun"] as? JsonObject ?: buildJsonObject {}
    var angle by remember { mutableIntStateOf(sun.decimal("angle", 225f).roundToInt()) }
    var height by remember { mutableIntStateOf(sun.decimal("elevation", 45f).roundToInt()) }
    var enabled by remember { mutableStateOf(sun.flag("enabled")) }
    var kind by remember { mutableStateOf("torch") }
    var color by remember { mutableStateOf("#ffb05b") }
    var radius by remember { mutableIntStateOf(4) }
    var power by remember { mutableIntStateOf(3) }
    ShareDialog(onDismissRequest = close, title = { ShareHeading("Свет") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Option("Освещение карты", doc.flag("lightingEnabled")) { value -> edit { it.lighting(value) } }
            Option("Солнце", enabled) { enabled = it }
            if (enabled) {
                ShareHint("Направление · $angle°")
                Slider(angle.toFloat(), { angle = it.roundToInt() }, valueRange = 0f..360f)
                ShareHint("Высота · $height°")
                Slider(height.toFloat(), { height = it.roundToInt() }, valueRange = 10f..85f)
            }
            ShareSecondaryButton({ edit { it.sun(angle, height, enabled) }; close() }) { Text("Применить солнце") }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Новый источник")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((key, title) in listOf("torch" to "Факел", "candle" to "Свеча", "magic" to "Магия")) {
                    ShareChip(kind == key, { kind = key }) { Text(title) }
                }
            }
            Tint(color) { color = it }
            Counter("Радиус", radius, 1..32) { radius = it }
            Counter("Яркость", power, 1..50) { power = it }
            if (!doc.flag("lightingEnabled")) ShareHint("Включите освещение карты для показа света.")
        }
    }, confirmButton = {
        ShareButton({ select(BrushTool.Light(kind, color, radius, power)) }) { Text("Разместить") }
    }, dismissButton = { ShareTextButton(close) { Text("Закрыть") } })
}

@Composable
internal fun AreaSettings(
    doc: JsonObject, edit: ((MapDraft) -> MapDraft) -> Unit, select: (BrushTool) -> Unit, close: () -> Unit,
) {
    val areas = doc.rows("areas")
    var id by remember { mutableStateOf<String?>(null) }
    val area = areas.firstOrNull { it.text("id") == id }
    var name by remember(id) { mutableStateOf(area?.text("name").orEmpty()) }
    var hidden by remember(id) { mutableStateOf(area?.flag("hidden") == true) }
    var fog by remember(id) { mutableStateOf(area?.flag("fog") == true) }
    var color by remember(id) { mutableStateOf(area?.text("color") ?: "#a38bfc") }
    var deleting by remember(id) { mutableStateOf(false) }
    ShareDialog(onDismissRequest = close, title = { ShareHeading("Области") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (areas.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ShareChip(id == null, { id = null }) { Text("Новая") }
                for (a in areas) ShareChip(id == a.text("id"), { id = a.text("id") }) { Text(a.text("name")) }
            }
            ShareField(name, { name = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Название") })
            Tint(color) { color = it }
            Option("Скрыть область", hidden) { hidden = it }
            Option("Туман", fog) { fog = it }
            if (area != null) {
                ShareSecondaryButton({ select(BrushTool.Area(area.text("id"))) }) { Text("Выбрать элементы") }
                ShareTextButton({
                    if (deleting) { edit { it.erase("areas", area.text("id"), emptyMap()) }; close() }
                    else deleting = true
                }) { Text(if (deleting) "Подтвердить удаление" else "Удалить область", color = Share.colors.danger) }
            }
        }
    }, confirmButton = {
        ShareButton({
            edit { before ->
                val after = before.area(name, hidden, fog, color, id)
                if (id == null) select(BrushTool.Area(after.document.rows("areas").last().text("id")))
                after
            }
            close()
        }, enabled = name.isNotBlank()) { Text(if (id == null) "Создать" else "Применить") }
    }, dismissButton = { ShareTextButton(close) { Text("Закрыть") } })
}
