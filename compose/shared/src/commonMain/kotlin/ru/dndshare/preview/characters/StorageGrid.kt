package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class CellAddress(val section: String, val slot: Int)
private data class Moving(val uid: String, val from: CellAddress)
private class GridState {
    val positions = mutableMapOf<CellAddress, LayoutCoordinates>()
    var dragging by mutableStateOf<Moving?>(null)
    var destination by mutableStateOf<CellAddress?>(null)
    var cursor by mutableStateOf(Offset.Zero)
    var selected by mutableStateOf<Moving?>(null)
    fun clear() { dragging = null; destination = null; selected = null }
}

internal fun inventoryName(entry: JsonObject, items: Map<Long, CatalogueItem>) =
    entry["override"].objectValue().text("name").ifBlank {
        resolveInventoryItem(entry, items)?.name ?: entry.label().ifBlank { "Предмет" }
    }

@Composable
internal fun StorageGrid(editor: SheetEditor, derived: DndDerivedValues) {
    val sheet = editor.sheet
    val catalogue=LocalSpace.current.catalogue
    val icons=rememberRequest(catalogue) { catalogue.inventoryIcons() }.value.orEmpty()
    val art=remember(icons) { icons.filter { it.text("purpose")=="item" }.associateBy { it["id"].referenceId() } }
    val emptyCell=icons.firstOrNull { it.text("purpose")=="empty_cell" && it["itemTypeId"].number()==2 }?.text("imageUrl")
    val model = remember(sheet) { normalizeInventorySpaces(sheet.values["items"].objectValue()) }
    val sections = model["sections"].arrayValue().map { it.objectValue() }
    val worn = model["equipped"].arrayValue().map { it.objectValue().text("uid") }.toSet()
    val move = remember(model) { GridState() }
    var editing by remember { mutableStateOf<String?>(null) }
    var empty by remember { mutableStateOf<CellAddress?>(null) }
    var item by remember { mutableStateOf<Moving?>(null) }
    fun drop(target: CellAddress?) {
        val picked = move.dragging ?: move.selected
        move.clear()
        if (target == null || picked == null || target == picked.from) return
        editor.edit {
            inventoryActionPatches(sheet, picked.uid, "inventory-cell", buildJsonObject {
                put("fromId", picked.from.section)
                put("toId", target.section)
                put("toSlot", target.slot)
            }, derived.items)
        }
    }
    move.selected?.let { pending ->
        val label = inventoryEntry(model, pending.uid)?.let { inventoryName(it, derived.items) }.orEmpty()
        ShareHint("Выберите ячейку для «$label»")
        ShareTextButton(move::clear) { Text("Отмена") }
    }
    if (worn.isNotEmpty()) {
        SectionHeading("Экипировка", worn.size)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            model["equipped"].arrayValue().forEach {
                val row = it.objectValue()
                val uid = row.text("uid")
                val section = sections.firstOrNull { uid in it["slots"].objectValue() }
                if (section != null) ShareChip(true, {
                    item = Moving(uid, CellAddress(section.text("id"), section["slots"].objectValue()[uid].number()))
                }) { Text(inventoryName(row, derived.items)) }
            }
        }
    }
    for (section in sections) key(section.text("id")) {
        val id = section.text("id")
        val entries = remember(model, id) { inventorySpaceEntries(model, id) }
        val weight = inventoryEntriesWeight(entries, derived.items)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareTitle(section.text("name").ifBlank { "Рюкзак" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            ShareHint(weight.toString().removeSuffix(".0") + " фн.")
            if (editor.owner) ShareIconButton({ editing = id }, enabled = editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil), "Изменить хранилище", Modifier.size(16.dp))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = inventoryColumns(maxWidth.value).coerceIn(1, 16)
            val cellWidth=(maxWidth-8.dp*(columns-1))/columns
            val labelSize=if (cellWidth<84.dp) 10.5.sp else 11.sp
            val cells = remember(entries, columns) { inventoryCells(entries, section["slots"].objectValue(), columns) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (line in cells.indices step columns) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(columns) { col ->
                        val index = line + col
                        val address = CellAddress(id, index)
                        val row = cells[index]
                        val uid = row?.text("uid").orEmpty()
                        val movable = row != null && uid.isNotBlank()
                        val position = Moving(uid, address)
                        val title = if (row == null) "Добавить предмет" else inventoryName(row, derived.items)
                        val target = move.destination == address || move.selected?.from == address || move.dragging?.from == address
                        val colors = Share.colors
                        val outline = when {
                            target -> colors.highlight
                            uid in worn -> colors.success
                            else -> colors.border
                        }
                        val shape = MaterialTheme.shapes.medium
                        DisposableEffect(move, address) { onDispose { move.positions.remove(address) } }
                        val drags = if (editor.enabled && movable) Modifier.pointerInput(move, address, uid) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { point ->
                                    val origin = move.positions[address]
                                    if (origin != null && origin.isAttached) {
                                        move.cursor = origin.localToRoot(point)
                                        move.dragging = position
                                        move.destination = address
                                    }
                                },
                                onDragCancel = move::clear,
                                onDragEnd = { drop(move.destination) },
                            ) { change, delta ->
                                change.consume()
                                move.cursor += delta
                                move.destination = move.positions.entries.firstOrNull { (_, bounds) ->
                                    bounds.isAttached && move.cursor in bounds.boundsInRoot()
                                }?.key
                            }
                        } else Modifier
                        Box(Modifier.weight(1f).aspectRatio(1f).clip(shape)
                            .background(if (target) colors.selection else colors.surface)
                            .border(if (target) 2.dp else 1.dp, outline, shape)
                            .onGloballyPositioned { move.positions[address] = it }
                            .then(drags).clickable(enabled = editor.enabled || movable, role = Role.Button) {
                                when {
                                    move.selected != null -> drop(address)
                                    movable -> item = position
                                    editor.enabled -> empty = address
                                }
                            }.semantics { contentDescription = title + if (uid in worn) " · экипировано" else "" },
                            contentAlignment = Alignment.Center) {
                            if (row == null) {
                                if (emptyCell!=null) Artwork(emptyCell,"Пустая ячейка",Modifier.fillMaxSize().padding(4.dp))
                                else Icon(painterResource(Res.drawable.lucide_backpack), null,
                                    Modifier.size(32.dp), tint = colors.muted.copy(alpha = .17f))
                            } else {
                                val record = resolveInventoryItem(row, derived.items)
                                val url=record?.iconImageUrl ?: if (row["item_id"].referenceId()==null)
                                    art[row["icon_preset_id"].referenceId()]?.text("imageUrl") else null
                                Column(Modifier.fillMaxSize().padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceEvenly) {
                                    if (url!=null) Artwork(url, title, Modifier.weight(1f).fillMaxWidth(), fit = true)
                                    else Icon(painterResource(Res.drawable.sheet_container_box), null,
                                        Modifier.size(26.dp), tint = colors.secondary)
                                    Text(title,Modifier.padding(horizontal=2.dp),maxLines=2,
                                        overflow=TextOverflow.Ellipsis,fontSize=labelSize,lineHeight=14.sp,letterSpacing=0.sp,
                                        textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                                }
                                if (row["count"].number() > 1) Text(row.text("count"), Modifier.align(Alignment.TopEnd)
                                    .background(colors.header, shape).padding(horizontal = 5.dp), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
    if (editor.owner) ShareSecondaryButton({ editing = "" }, Modifier.fillMaxWidth(), enabled = editor.enabled) {
        Text("+   Добавить секцию")
    }
    editing?.let { id ->
        StorageName(editor, sections.find { it.text("id") == id }, model) { editing = null }
    }
    empty?.let { target -> NewInventoryItem(editor, target) { empty = null } }
    item?.let { picked ->
        val entry = inventoryEntry(model, picked.uid)
        if (entry != null) InventoryDetail(editor, derived, entry, picked.uid in worn,
            move = { move.selected = picked; item = null }, close = { item = null })
    }
}
