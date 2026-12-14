package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal sealed interface BrushTool {
    val title: String
    data class Tile(val model: TileModel) : BrushTool { override val title get() = model.name }
    data class Prop(val kind: String, val model: TileModel? = null) : BrushTool {
        override val title get() = model?.name ?: props.getValue(kind)
    }
    data class Light(val kind: String, val color: String, val radius: Int, val power: Int) : BrushTool {
        override val title = "Источник света"
    }
    data class Area(val id: String) : BrushTool { override val title = "Состав области" }
}

private data class Entry(val key: String, val id: String, val label: String, val interactive: Boolean = false)

private fun MapDraft.cellItems(models: Map<String, TileModel>, cell: GridCell): List<Entry> {
    fun contains(row: JsonObject) = floor(row.decimal("x")).toInt() == cell.x && floor(row.decimal("y")).toInt() == cell.y
    return buildList {
        for (row in document.rows("objects").filter(::contains)) {
            val kind = row.text("kind")
            val title = models[row.text("modelId")]?.name ?: props[kind] ?: "Объект"
            add(Entry("objects", row.text("id"), title, kind in interactiveProps))
        }
        for (row in document.rows("lights").filter(::contains)) add(Entry("lights", row.text("id"), row.text("name")))
        for (tile in document.tileViews(models).filter { it.covers(cell.x, cell.y) }.sortedByDescending { it.level })
            add(Entry("tiles", tile.id, tile.model.name + " · уровень " + tile.level))
    }
}

@Composable
internal fun ColumnScope.EditorTools(
    draft: MapDraft, models: Map<String, TileModel>, unlocked: Boolean, action: Action,
    edit: ((MapDraft) -> MapDraft) -> Unit,
) {
    var dialog by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<BrushTool?>(null) }
    var rotation by remember { mutableIntStateOf(0) }
    var mirrored by remember { mutableStateOf(false) }
    var scale by remember { mutableIntStateOf(4) }
    var level by remember { mutableIntStateOf(0) }
    var inspect by remember { mutableStateOf<GridCell?>(null) }
    val redo = remember(draft.remote) { mutableStateListOf<SheetPatch>() }
    val tool = selected
    val area = (tool as? BrushTool.Area)?.id
    val region = draft.document.rows("areas").firstOrNull { it.text("id") == area }
    LaunchedEffect(area, region) { if (area != null && region == null) selected = null }
    fun apply(change: (MapDraft) -> MapDraft) {
        if (!unlocked) return
        edit { current -> change(current).also { redo.clear() } }
    }
    fun activate(brush: BrushTool) {
        dialog = ""
        selected = brush
        inspect = null
        action.error = null
        rotation = 0
        scale = 4
        mirrored = false
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        ShareChip(tool is BrushTool.Tile, { dialog = "tiles" }, enabled = models.isNotEmpty() && unlocked) { Text("Плитки") }
        ShareChip(tool is BrushTool.Prop, { dialog = "props" }, enabled = unlocked) { Text("Объекты") }
        ShareChip(tool is BrushTool.Light, { dialog = "lights" }, enabled = unlocked) { Text("Свет") }
        ShareChip(tool is BrushTool.Area, { dialog = "areas" }, enabled = unlocked) { Text("Области") }
        val visible = draft.document["grid"].objectValue()["visible"] != JsonPrimitive(false)
        ShareChip(visible, { apply { it.grid(!visible) } }, enabled = unlocked) { Text("Сетка") }
        ShareChip(false, { dialog = "tags" }, enabled = unlocked) { Text("Теги") }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (tool != null) ShareTextButton({ selected = null; action.error = null }) { Text("Готово") }
        if (tool is BrushTool.Tile || tool is BrushTool.Prop) {
            ShareChip(false, { rotation = (rotation + (if (tool is BrushTool.Tile) 90 else 45)) % 360 }) { Text("$rotation°") }
            if (tool is BrushTool.Tile) ShareChip(mirrored, { mirrored = !mirrored }) { Text("Зеркало") }
            ShareChip(level > 0, { dialog = "level" }) { Text("Ярус $level") }
            if (tool is BrushTool.Prop) ShareChip(scale != 4, { dialog = "level" }) { Text("×" + (scale / 4f)) }
        }
        ShareTextButton({ edit { current -> redo += current.edits.last(); current.undo() } },
            enabled = draft.edits.isNotEmpty() && unlocked) { Text("Отменить") }
        ShareTextButton({ edit { it.change(redo.removeAt(redo.lastIndex)) } },
            enabled = redo.isNotEmpty() && unlocked) { Text("Вернуть") }
    }
    when (dialog) {
        "tiles", "models" -> TilePicker(models.values.toList(), dialog == "models") { model ->
            if (model != null) activate(if (model.tileType == "object") BrushTool.Prop("crate", model) else BrushTool.Tile(model))
            dialog = ""
        }
        "props" -> ShareDialog(onDismissRequest = { dialog = "" }, title = { ShareHeading("Объекты") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (models.values.any { it.tileType == "object" && !it.hidden })
                        ShareSecondaryButton({ dialog = "models" }) { Text("Из каталога моделей") }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((kind, title) in props) ShareChip(false, { activate(BrushTool.Prop(kind)) }) { Text(title) }
                    }
                }
            }, confirmButton = { ShareTextButton({ dialog = "" }) { Text("Закрыть") } })
        "level" -> ShareDialog(onDismissRequest = { dialog = "" }, title = { ShareHeading("Размещение") },
            text = { Column {
                Counter("Ярус", level, 0..15) { level = it }
                if (tool is BrushTool.Prop) Counter("Масштаб · " + scale * 25 + "%", scale, 1..32) { scale = it }
                if (level > 0) ShareHint("Нужна опора на нижнем ярусе.")
            } }, confirmButton = { ShareTextButton({ dialog = "" }) { Text("Готово") } })
        "tags" -> TagsDialog(draft.document,::apply) { dialog = "" }
        "lights" -> LightSettings(draft.document, ::apply, ::activate) { dialog = "" }
        "areas" -> AreaSettings(draft.document, ::apply, ::activate) { dialog = "" }
    }
    Feedback(action)
    ShareHint(when {
        tool == null -> "${draft.document.rows("tiles").size} плиток · ${draft.document.rows("objects").size} объектов · выберите клетку"
        region != null -> region.text("name") + " · выберите элемент для добавления или исключения"
        else -> tool.title + " · выберите клетку"
    })
    val decoration = remember(draft.remote) { DecalTool() }
    val cameras = CameraControls(unlocked,write={ patch -> apply { it.change(patch) } })
    MapPlan(draft.document, Modifier.weight(1f).fillMaxWidth(), models, area,cameras,editingTool=decoration) { x, y ->
        if (unlocked) when (tool) {
            is BrushTool.Tile -> apply { it.place(tool.model, models, x, y, rotation, level, mirrored) }
            is BrushTool.Prop -> apply { it.placeObject(tool.kind, x, y, rotation, scale / 4f, false, models, tool.model, level) }
            is BrushTool.Light -> apply { it.light(x, y, tool.kind, tool.color, tool.radius.toFloat(), tool.power.toFloat()) }
            else -> {
                val cell = GridCell(x, y)
                if (draft.cellItems(models, cell).isEmpty()) action.error = "В этой клетке нет элементов."
                else { action.error = null; inspect = cell }
            }
        }
    }
    inspect?.let { cell ->
        ShareDialog(onDismissRequest = { inspect = null }, title = { ShareHeading("Клетка ${cell.x+1} × ${cell.y+1}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (entry in draft.cellItems(models, cell)) {
                        Text(entry.label)
                        val decals = draft.document.rows("decals").mapNotNull(Decal::read).filter {
                            it.hit.anchor.kind==entry.key.dropLast(1) && it.hit.anchor.id==entry.id
                        }
                        if (decals.isNotEmpty()) {
                            SectionHeading("Декали",decals.size)
                            for (decal in decals) ShareValueRow(decal.name,"Настроить",filled=true,onClick={
                                inspect=null
                                decoration.editing=decal
                            })
                        }
                        Row {
                            if (area != null && entry.key != "lights") {
                                val field = if (entry.key == "tiles") "tileIds" else "objectIds"
                                val assigned = JsonPrimitive(entry.id) in region?.get(field).arrayValue()
                                ShareTextButton({
                                    apply { it.assign(area, entry.key, entry.id) }
                                    inspect = null
                                }) { Text(if (assigned) "Исключить" else "Добавить") }
                            } else if (area == null) {
                                if (entry.interactive) ShareTextButton({
                                    apply { it.toggleObject(entry.id) }; inspect = null
                                }) { Text("Переключить") }
                                ShareTextButton({
                                    apply { it.erase(entry.key, entry.id, models) }; inspect = null
                                }) { Text("Убрать", color = Share.colors.danger) }
                            }
                        }
                    }
                }
            }, confirmButton = { ShareTextButton({ inspect = null }) { Text("Закрыть") } })
    }
}
