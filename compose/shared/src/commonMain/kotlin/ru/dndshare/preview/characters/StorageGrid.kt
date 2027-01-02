package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun StorageGrid(editor: SheetEditor, derived: DndDerivedValues) {
    val sheet = editor.sheet
    val context = sheet.catalogueContext()
    val catalogue=LocalSpace.current.catalogue
    val cachedTypes = rememberRequest(catalogue,context) {
        catalogue.cachedIndex(context.sourceVersionId)?.types.orEmpty()
    }.value.orEmpty()
    var openedTypes by remember(context) { mutableStateOf<Map<Long,ItemType>>(emptyMap()) }
    val types = remember(derived.metadata.types,cachedTypes,openedTypes) {
        derived.metadata.types.associateBy(ItemType::id) +
            cachedTypes.filter { it.instanceFields is JsonArray }.associateBy(ItemType::id) + openedTypes
    }
    val icons=rememberRequest(catalogue) { catalogue.inventoryIcons() }.value.orEmpty()
    val art=remember(icons) { icons.filter { it.text("purpose")=="item" }.associateBy { it["id"].referenceId() } }
    val emptyCell=icons.firstOrNull { it.text("purpose")=="empty_cell" && it["itemTypeId"].number()==2 }?.text("imageUrl")
    val model = remember(sheet) { normalizeInventorySpaces(sheet.values["items"].objectValue()) }
    val sections = model["sections"].arrayValue().map { it.objectValue() }
    val worn = model["equipped"].arrayValue().map { it.objectValue().text("uid") }.toSet()
    val move = remember(model) { BagGridState() }
    var editing by remember { mutableStateOf<String?>(null) }
    var empty by remember { mutableStateOf<CellAddress?>(null) }
    var item by remember { mutableStateOf<Moving?>(null) }
    val drop:(Moving,CellAddress?)->Unit=drop@{ picked,target ->
        if (target==null || target==picked.from) return@drop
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
        val weight = remember(entries, derived.items, types) { inventoryEntriesWeight(entries, derived.items, types) }
        val labels = remember(entries, derived.items, types) {
            entries.associate { row ->
                row.text("uid") to inventoryDisplayName(row, derived.items, types[derived.items[row.inventoryReference()]?.typeId])
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareTitle(section.text("name").ifBlank { "Рюкзак" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            ShareHint(weight.toString().removeSuffix(".0") + " фн.")
            if (editor.canEdit) ShareIconButton({ editing = id }, enabled = editor.enabled) {
                Icon(painterResource(Res.drawable.lucide_pencil), "Изменить хранилище", Modifier.size(16.dp))
            }
        }
        BagCells(id,entries,section["slots"].objectValue(),move,derived.items,art,emptyCell,worn,
            editor.enabled,drop,{ item=it },{ empty=it },active=item?.from ?: empty,hintsEnabled=editing==null,
            label = { labels[it.text("uid")].orEmpty() },
            itemTypes = types)
    }
    if (editor.canEdit) ShareSecondaryButton({ editing = "" }, Modifier.fillMaxWidth(), enabled = editor.enabled) {
        Text("+   Добавить секцию")
    }
    editing?.let { id ->
        StorageName(editor, sections.find { it.text("id") == id }, model, derived.items) { editing = null }
    }
    empty?.let { target -> NewInventoryItem(editor, target, types) { empty = null } }
    item?.let { picked ->
        val entry = inventoryEntry(model, picked.uid)
        if (entry != null) InventoryDetail(editor, derived, entry, picked.uid in worn, types,
            onType = { type -> openedTypes = openedTypes + (type.id to type) },
            move = { move.selected = picked; item = null }, close = { item = null })
    }
}
