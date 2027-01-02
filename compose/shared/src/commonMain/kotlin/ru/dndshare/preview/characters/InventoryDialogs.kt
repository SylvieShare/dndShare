package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import ru.dndshare.resources.*

@Composable
internal fun StorageName(editor: SheetEditor, previous: JsonObject?, model: JsonObject, items: Map<Long, CatalogueItem>, close: () -> Unit) {
    var name by remember { mutableStateOf(previous?.text("name").orEmpty()) }
    val id = previous?.text("id")
    var removing by remember { mutableStateOf(false) }
    FormDialog(
        onDismissRequest = close,
        title = { ShareHeading(if (removing) "Удалить хранилище?" else if (previous == null) "Новая сумка" else "Хранилище") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (removing) {
                    val count = inventorySpaceEntries(model, requireNotNull(id)).size
                    Text("Вместе с хранилищем «${previous.text("name")}» будут удалены все его предметы, включая экипированные. Всего позиций · $count.")
                } else {
                    ShareLabeledField(name, { name = it.take(120) }, "Название")
                    if (id != null) ShareTextButton({ removing = true }) { Text("Удалить хранилище", color = Share.colors.danger) }
                }
            }
        },
        confirmButton = {
            ShareButton({
                val event = if (removing && previous != null) inventorySectionEvent(model, previous, items) else null
                editor.checked(close, metadata = listOfNotNull(event).eventMetadata(editor.eventSession)) {
                    if (removing) inventoryActionPatches(editor.sheet, requireNotNull(id), "inventory-section-delete",
                        JsonObject(emptyMap()), emptyMap())
                    else listOf(inventoryShelfPatch(editor.sheet, id, name))
                }
            }, destructive = removing, enabled = editor.enabled && (name.isNotBlank() || removing)) {
                Text(if (removing) "Удалить" else "Сохранить")
            }
        },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
    )
}

@Composable
internal fun NewInventoryItem(editor: SheetEditor, slot: CellAddress, types: Map<Long, ItemType>, close: () -> Unit) {
    val sheet = editor.sheet
    var browsing by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(ManualItem("")) }
    var count by remember { mutableIntStateOf(1) }
    var record by remember { mutableStateOf<CatalogueItem?>(null) }
    var charges by remember(record?.id) { mutableStateOf(mapOf<String,String>()) }
    var configure by remember(record?.id) { mutableStateOf(false) }
    val magic=record?.takeIf { !manual && it.typeId==19L }
    if (configure && magic!=null) {
        MagicItemForm(editor,magic,null,{ configure=false }) { data ->
            editor.checked(close,magic) {
                listOf(inventoryInsertPatch(editor.sheet,slot.section,slot.slot,magic,"",count,customized=data))
            }
        }
        return
    }
    FormDialog(
        onDismissRequest = close,
        title = { ShareHeading("Добавить предмет") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScrollTabs(listOf("Справочник", "Свой предмет"),if (manual) 1 else 0) {
                    manual=it==1
                    if (!manual && record?.typeId==19L) count=count.coerceAtMost(999)
                }
                if (manual) ManualFields(custom) { custom=it }
                else {
                    ShareValueRow("Предмет",record?.name ?: "Выбрать",filled=true,onClick={browsing=true})
                }
                if (!manual && magic==null) record?.let { row ->
                    ChargeSetup(row,charges) { key,amount -> charges=charges+(key to amount) }
                }
                if (magic!=null) ShareHint("Каждый экземпляр займёт отдельную ячейку.")
                Counter("Количество",count,1..(if (magic!=null) 999 else 1_000_000)) { count=it }
            }
        },
        confirmButton = { ShareButton({
            if (magic!=null) configure=true else editor.checked(close) {
                listOf(inventoryInsertPatch(sheet,slot.section,slot.slot,record.takeUnless { manual },custom.name,count,charges,
                    manual=custom.takeIf { manual },type=types[record?.typeId]))
            }
        }, enabled = editor.enabled && (if (manual) custom.valid else magic!=null || record?.let {
            runCatching { newItemParams(it,charges) }.isSuccess
        } == true)) { Text(if (magic!=null) "Далее" else "Добавить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
    )
    if (browsing) LocalCataloguePicker.current(CataloguePick("Выбрать предмет",sheet.catalogueContext(),{ types ->
        val allowed=inventoryTypeIds(types)+listOf(10L,12L,13L,14L,19L)
        val published=types.map { it.id }.toSet()
        allowed.filter { it in published }.ifEmpty { allowed }
    },{browsing=false},sources=sheet.catalogueSources(),initialType=record?.typeId,
        enabled=editor.enabled) { item ->
        record=item
        if (item.typeId==19L) count=count.coerceAtMost(999)
        browsing=false
    })
}

@Composable
internal fun InventoryDetail(
    editor: SheetEditor, derived: DndDerivedValues, entry: JsonObject, worn: Boolean, types: Map<Long, ItemType>,
    onType: (ItemType) -> Unit, move: () -> Unit, close: () -> Unit,
) {
    val uid = entry.text("uid")
    val item = resolveInventoryItem(entry, derived.items)
    val base = derived.items[entry.inventoryReference()]
    val type = types[base?.typeId]
    val title = inventoryDisplayName(entry, derived.items, type)
    val economy = inventoryItemEconomy(item, entry, type)
    var removing by remember(uid) { mutableStateOf(false) }
    val original=magicSource(entry,derived.items)
    var editing by remember(uid) { mutableStateOf<JsonObject?>(null) }
    var transferring by remember(uid) { mutableStateOf<JsonObject?>(null) }
    transferring?.let { before ->
        InventoryWeaponTransfer(editor,derived,before,entry,{ transferring=null },close)
        return
    }
    editing?.let { before ->
        val reference = before.inventoryReference()
        val previousBase = derived.items[reference]
        if (reference == null) {
            ManualItemEditor(editor,before) { editing=null }
            return
        }
        if (previousBase != null) {
            CatalogueInstanceEditor(editor,before,entry,previousBase,types[previousBase.typeId],onType) { editing=null }
            return
        }
    }
    fun perform(op: String, data: JsonObject = JsonObject(emptyMap())) {
        val event = when (op) {
            "inventory-delete" -> inventoryCountEvent(entry, derived.items, 0)
            "inventory-count" -> inventoryCountEvent(entry, derived.items, entry["count"].number(1) + data["delta"].number())
            else -> null
        }
        val done = if (op == "inventory-count") ({}) else close
        editor.checked(done, original, listOfNotNull(event).eventMetadata(editor.eventSession)) {
            inventoryActionPatches(editor.sheet, uid, op, data, derived.items)
        }
    }
    val count = entry["count"].number(1)
    val description = inventoryDescription(entry,item)
    var details by remember(uid) { mutableStateOf(false) }
    val nav = LocalNav.current
    val catalogueEntry = item?.takeIf { it.id > 0 }
    fun openCatalogue() {
        catalogueEntry?.let {
            close()
            nav.go(itemAddress(it.id, editor.sheet.sourceVersionId))
        }
    }
    if (removing) {
        ShareConfirmation("Удалить предмет?",
            "«$title» будет удалён из инвентаря вместе со всеми экземплярами в этой ячейке. Количество · $count.",
            "Удалить все","Отмена",{ removing=false },enabled=editor.enabled,destructive=true) { perform("inventory-delete") }
        return
    }
    if (details) {
        FormDialog({ details = false }, title = { ShareHeading(title) }, scrollable = true,
            text = { RichDescription(description) },
            confirmButton = {
                if (catalogueEntry != null) ShareTextButton(::openCatalogue) { Text("В справочник") }
                else ShareTextButton({ details = false }) { Text("Закрыть") }
            },
            dismissButton = if (catalogueEntry == null) null else ({
                ShareTextButton({ details = false }) { Text("Назад") }
            }))
        return
    }
    val manual = entry["item_id"].referenceId() == null && entry["magic_item_id"].referenceId() == null
    val summary = listOfNotNull(economy.weight?.let { "$it фн." }, "$count шт.").joinToString(" · ")
    val openDescription: (() -> Unit)? = when {
        description.isNotBlank() -> ({ details = true })
        catalogueEntry != null -> ::openCatalogue
        else -> null
    }
    SheetMenu(title, item?.iconImageUrl, Res.drawable.lucide_box, close, summary, openDescription) {
        if (editor.canEdit && (manual || base != null))
            SheetCommand("Изменить", Res.drawable.lucide_pencil, editor.enabled) { editing = entry }
        if (original != null) SourceActions(editor, derived, "magic_items", uid, original, "")
        ItemUseButton(editor, derived, "items", entry, close)
        TransferCommand(editor,"items",entry,title,item?.iconImageUrl,close)
        if (item?.typeId == 14L && editor.owner) ToolCheck(editor, derived, uid, close)
        if (editor.canEdit) {
            if (worn || canEquipInventoryItem(item)) {
                SheetCommand(if (worn) "Снять" else "Экипировать", Res.drawable.lucide_shield_check,
                    editor.enabled) { perform("inventory-equip") }
            }
            val magicWeapon = original?.data?.get("weapon") is JsonObject
            if (base?.typeId == 1L || magicWeapon) {
                SheetCommand("Перенести в оружие", Res.drawable.lucide_swords, editor.enabled) {
                    val needsBase = magicWeapon && original != null && chosenBase(original,entry,MagicEquipmentKind.Weapon)==null
                    if (count > 1 || needsBase) transferring = entry else
                        editor.checked(close, original) { editor.sheet.equipAttack(uid, derived.items, expected = entry) }
                }
            }
            if (editor.owner) for (use in confirmedItemUses(editor.sheet, derived.items, uid)) {
                SheetCommand(use.rule.text("title").ifBlank { "Использовать" }, Res.drawable.lucide_zap,
                    editor.enabled && use.error.isBlank(), value = "−" + use.cost) {
                    editor.confirmUse(use,derived.items,close)
                }
                SheetMenuHint(use.error)
            }
        }
        MagicItemActions(editor, derived, entry, worn, close)
        CreationLifetime(editor, entry, close)
        LastCharge(editor, uid)
        if (editor.canEdit) {
            ShareMenuDivider()
            if (original != null || entry["magic_item_id"].referenceId() != null) {
                if (count > 1) SheetMenuHint("Параметры относятся ко всей стопке.")
            } else if (editor.enabled) SheetControl(Res.drawable.lucide_layers) {
                Counter("Количество", count, 1..1_000_000) { next ->
                    perform("inventory-count", buildJsonObject { put("delta", next - count) })
                }
            }
            SheetCommand("Переместить в другую ячейку", Res.drawable.lucide_layout_grid, editor.enabled, action = move)
            SheetRemove("Удалить предмет", editor.enabled) { removing = true }
        }
    }
}
