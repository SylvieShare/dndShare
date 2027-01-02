package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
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

/** A version update keeps the chosen UUID and takes placement rules from its current definition. */
internal fun BrushTool.currentModel(models:Map<String,TileModel>):BrushTool?=when(this) {
    is BrushTool.Tile -> models[model.id]?.takeUnless { it.hidden || it.tileType=="object" }?.let { BrushTool.Tile(it) }
    is BrushTool.Prop -> if (model==null) this else models[model.id]
        ?.takeIf { !it.hidden && it.tileType=="object" }?.let { copy(model=it) }
    else -> this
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
    studio:EditorCanvasState,automatic:SaveChoice,reference:Boolean,closeReference:()->Unit,
    catalogue:Request<List<TileModel>>,edit: ((MapDraft) -> MapDraft) -> Unit,
) {
    var dialog by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<BrushTool?>(null) }
    var rotation by remember { mutableIntStateOf(0) }
    var mirrored by remember { mutableStateOf(false) }
    var scale by remember { mutableIntStateOf(4) }
    var level by remember { mutableIntStateOf(0) }
    var inspect by remember { mutableStateOf<GridCell?>(null) }
    SideEffect { studio.toolDialog=dialog.isNotBlank() || inspect!=null }
    val group=studio.selection
    LaunchedEffect(draft.document) {
        val retained=group.chosen.visible(draft.document)
        if (group.chosen!=retained) {
            group.operation=""
            group.dialog=""
            group.chosen=retained
        }
    }
    val tool=selected?.currentModel(models)
    LaunchedEffect(selected,tool) {
        if (selected!=null && tool==null) selected=null
    }
    val area = (tool as? BrushTool.Area)?.id
    val region = draft.document.rows("areas").firstOrNull { it.text("id") == area }
    LaunchedEffect(area, region) { if (area != null && region == null) selected = null }
    fun apply(change: (MapDraft) -> MapDraft) {
        if (!unlocked) return
        edit { current ->
            val next=change(current)
            studio.history=studio.history.record(current,next)
            next
        }
    }
    fun activate(brush: BrushTool) {
        dialog = ""
        group.reset()
        selected = brush
        inspect = null
        action.error = null
        rotation = 0
        scale = 4
        mirrored = false
    }
    val decoration=remember(studio) { DecalTool() }
    var shelf by remember { mutableStateOf("tiles") }
    val options=remember(models) { models.values.toList() }
    val id=when(tool) { is BrushTool.Tile -> tool.model.id;is BrushTool.Prop -> tool.model?.id;else -> null }
    fun chooseModel(model:TileModel) {
        if (!unlocked) return
        decoration.cancel()
        activate(if (model.tileType=="object") BrushTool.Prop("crate",model) else BrushTool.Tile(model))
    }
    if (reference) TilePicker(options,null,unlocked,id,catalogue) { model ->
        if (model!=null) chooseModel(model)
        closeReference()
    }
    fun restore(forward:Boolean) {
        if (!unlocked) return
        edit { current ->
            val (next,history)=if (forward) studio.history.redo(current) else studio.history.undo(current)
            studio.history=history
            next
        }
    }
    fun finish() { selected=null;group.reset();action.error=null }
    val selectedGroup=group.active && group.chosen.size>0 && unlocked && !group.modal
    fun transform(mirror:Boolean) { apply { group.transform.apply(it,group.chosen,models,mirror) } }
    fun turn() {
        if (selectedGroup) transform(false)
        else rotation=(rotation+if (tool is BrushTool.Tile) 90 else 45)%360
    }
    fun mirror() { if (selectedGroup) transform(true) else mirrored=!mirrored }
    val commands=EditorActions(studio,
        if (unlocked && studio.history.canUndo(draft)) ({ restore(false) }) else null,
        if (unlocked && studio.history.canRedo(draft)) ({ restore(true) }) else null,
        if (selectedGroup || tool is BrushTool.Tile || tool is BrushTool.Prop) ::turn else null,
        if (selectedGroup && group.chosen.tiles.isNotEmpty() || tool is BrushTool.Tile) ::mirror else null,
        when {
            group.active -> ({ group.cancel();action.error=null })
            tool!=null -> ::finish
            else -> null
        },unlocked,{ target -> apply { group.place(it,models,target) } }) { move,delta -> apply { move.apply(it,delta) } }
    when (dialog) {
        "tiles", "models" -> TilePicker(options,dialog=="models",unlocked,id,catalogue) { model ->
            if (model!=null) chooseModel(model)
            dialog = ""
        }
        "props" -> ActionMenu(onDismissRequest = { dialog = "" }, title = { ShareHeading("Объекты") },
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
        "settings" -> EditorChoices(draft.document,unlocked,automatic,::apply,{ dialog="tags" }) { dialog="" }
        "tags" -> TagsDialog(draft.document,::apply) { dialog = "" }
        "lights" -> LightSettings(draft.document, ::apply, ::activate) { dialog = "" }
        "areas" -> AreaSettings(draft.document, ::apply, ::activate) { dialog = "" }
    }
    val cameras=CameraControls(unlocked,write={ patch -> apply { it.change(patch) } })
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).pointerInput(studio) {
        try {
            awaitPointerEventScope {
                while (true) studio.pointerDown=awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
            }
        } finally { studio.pointerDown=false }
    }) {
        val wide=maxWidth>=1100.dp
        val thin=maxWidth<370.dp
        val panel=shelf.takeIf { wide && it.isNotBlank() }
        val highlighted=when {
            decoration.placing || decoration.palette -> "decals"
            dialog.isNotEmpty() -> dialog
            group.active -> "selection"
            panel!=null -> panel
            tool is BrushTool.Tile -> "tiles"
            tool is BrushTool.Prop -> "props"
            tool is BrushTool.Area -> "areas"
            tool is BrushTool.Light -> "lights"
            else -> null
        }
        Row(Modifier.fillMaxSize()) {
            EditorRail(highlighted,unlocked,thin) { tab ->
                val choosing=group.active
                val inspectOnly=tab=="performance" || tab=="settings"
                if (!inspectOnly) { decoration.cancel();finish() }
                when {
                    tab=="selection" -> group.active=!choosing
                    tab=="performance" || tab=="decals" || tab=="cameras" -> studio.command=tab
                    (tab=="tiles" || tab=="props") && wide -> shelf=if(shelf==tab) "" else tab
                    else -> dialog=tab
                }
            }
            if (panel!=null) ModelShelf(options,panel=="props",id,unlocked,::chooseModel,
                { dialog="props" },studio.drag,{ model,cell ->
                    val turn=if (id==model.id) rotation else 0
                    val floor=if (id==model.id) level else 0
                    if (studio.drag.model!=model) return@ModelShelf
                    group.reset()
                    decoration.cancel()
                    apply { current ->
                        if (model.tileType=="object") current.placeObject("crate",cell.x,cell.y,turn,
                            if (id==model.id) scale/4f else 1f,false,models,model,floor)
                        else current.place(model,models,cell.x,cell.y,turn,floor,id==model.id && mirrored)
                    }
                }) { shelf="" }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                MapPlan(draft.document,Modifier.fillMaxSize(),models,area,cameras,editingTool=decoration,editor=commands,modelRefresh=catalogue.revision) { x,y ->
                    if (unlocked && !group.active) when (tool) {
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
                if (action.error!=null || group.active || tool!=null && !decoration.placing) {
                    DisposableEffect(studio) { onDispose { studio.toolbarHeight=0 } }
                    Column(Modifier.fillMaxWidth().onSizeChanged { studio.toolbarHeight=it.height }
                        .padding(8.dp).background(Share.colors.popup,MaterialTheme.shapes.medium)
                        .padding(horizontal=10.dp,vertical=4.dp)) {
                        Feedback(action)
                        if (group.active) SelectionPanel(group,draft.document,models,unlocked,::apply,::turn,::mirror) { action.error=null }
                        if (tool!=null) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                Text(region?.text("name") ?: tool.title,Modifier.weight(1f),maxLines=1,
                                    overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                ShareTextButton(::finish) { Text("Готово") }
                            }
                            if (tool is BrushTool.Tile || tool is BrushTool.Prop) {
                                Row(Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    ShareChip(false,::turn) { Text(rotation.toString()+"°") }
                                    if (tool is BrushTool.Tile) ShareChip(mirrored,::mirror) { Text("Зеркало") }
                                    ShareChip(level>0,{ dialog="level" }) { Text("Ярус "+level) }
                                    if (tool is BrushTool.Prop) ShareChip(scale!=4,{ dialog="level" }) { Text("×"+(scale/4f)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    inspect?.let { cell ->
        ActionMenu(onDismissRequest = { inspect = null }, title = { ShareHeading("Клетка ${cell.x+1} × ${cell.y+1}") },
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
