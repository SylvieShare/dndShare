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

@Composable
internal fun StorageName(editor: SheetEditor, previous: JsonObject?, model: JsonObject, close: () -> Unit) {
    var name by remember { mutableStateOf(previous?.text("name").orEmpty()) }
    val id = previous?.text("id")
    var removing by remember { mutableStateOf(false) }
    ShareDialog(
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
                editor.edit {
                    if (removing) inventoryActionPatches(editor.sheet, requireNotNull(id), "inventory-section-delete",
                        JsonObject(emptyMap()), emptyMap())
                    else listOf(inventoryShelfPatch(editor.sheet, id, name))
                }
                close()
            }, destructive = removing, enabled = editor.enabled && (name.isNotBlank() || removing)) {
                Text(if (removing) "Удалить" else "Сохранить")
            }
        },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
    )
}

@Composable
internal fun NewInventoryItem(editor: SheetEditor, slot: CellAddress, close: () -> Unit) {
    val sheet = editor.sheet
    val space = LocalSpace.current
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
    ShareDialog(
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
                    val options = rememberRequest(sheet.sourceVersionId) {
                        val ctx = GameContext(sheet.sourceId, sheet.sourceName, requireNotNull(sheet.sourceVersionId), sheet.sourceVersion)
                        val offline = space.catalogue.offline(ctx.sourceId)
                        val types = offline?.metadata?.types ?: (space.catalogue.cachedIndex(ctx.sourceVersionId)
                            ?: space.catalogue.index(ctx)).types
                        val allowed = inventoryTypeIds(types).toSet() + setOf(10L, 12L, 13L, 14L, 19L)
                        val stock = offline?.filter(ctx.sourceVersionId, null, "")?.filter { it.typeId in allowed }
                            ?: space.catalogue.families(ctx, allowed)
                        stock.filter { !it.hidden && contentSourceEligible(it, sheet.data["settings"].objectValue()["contentSources"].objectValue()) }
                            .sortedBy { it.name }
                    }
                    Loaded(options) { rows ->
                        ChooseRow("Предмет", rows.map { it.id.toString() to it.name }, listOfNotNull(record?.id?.toString())) { key ->
                            record = rows.firstOrNull { it.id == key.toLong() }
                            if (record?.typeId==19L) count=count.coerceAtMost(999)
                        }
                    }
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
                listOf(inventoryInsertPatch(sheet,slot.section,slot.slot,record.takeUnless { manual },custom.name,count,charges,manual=custom.takeIf { manual }))
            }
        }, enabled = editor.enabled && (if (manual) custom.valid else magic!=null || record?.let {
            runCatching { newItemParams(it,charges) }.isSuccess
        } == true)) { Text(if (magic!=null) "Далее" else "Добавить") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
    )
}

@Composable
internal fun InventoryDetail(
    editor: SheetEditor, derived: DndDerivedValues, entry: JsonObject, worn: Boolean,
    move: () -> Unit, close: () -> Unit,
) {
    val uid = entry.text("uid")
    val item = resolveInventoryItem(entry, derived.items)
    val title = inventoryName(entry, derived.items)
    val economy = inventoryItemEconomy(item, entry)
    var removing by remember(uid) { mutableStateOf(false) }
    val original=magicSource(entry,derived.items)
    var editing by remember(uid) { mutableStateOf(false) }
    if (editing) {
        ManualItemEditor(editor,entry) { editing=false }
        return
    }
    fun perform(op: String, data: JsonObject = JsonObject(emptyMap())) {
        editor.checked(close,original) { inventoryActionPatches(editor.sheet,uid,op,data,derived.items) }
    }
    ActionMenu(asMenu=!removing,
        onDismissRequest = close,
        title = { ShareHeading(if (removing) "Удалить предмет?" else title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val count = entry["count"].number(1)
                if (removing) {
                    Text("«$title» будет удалён из инвентаря вместе со всеми экземплярами в этой ячейке. Количество · $count.")
                } else {
                    if (item!=null && item.id>0) {
                        val nav=LocalNav.current
                        ShareValueRow("Открыть в справочнике","↗",onClick={
                            close()
                            nav.go(itemAddress(item.id,editor.sheet.sourceVersionId))
                        })
                    }
                    val description = entry["override"].objectValue().text("desc").ifBlank { item?.data?.text("desc").orEmpty() }
                    if (editor.enabled && entry["item_id"].referenceId()==null && entry["magic_item_id"].referenceId()==null)
                        ShareTextButton({editing=true}) { Text("Изменить предмет") }
                    if (description.isNotBlank()) RichDescription(description)
                    ItemUseButton(editor,derived,"items",entry,close)
                    CreationLifetime(editor,entry,close)
                    MagicItemActions(editor,derived,entry,worn,close)
                    LastCharge(editor,uid)
                    if (item?.typeId==14L && editor.owner) ToolCheck(editor,derived,uid,close)
                    economy.weight?.let { ShareValueRow("Вес", "$it фн.") }
                    if (editor.enabled) {
                        if (original!=null || entry["magic_item_id"].referenceId()!=null) {
                            ShareValueRow("Количество",count.toString())
                            if (count>1) ShareHint("Ранее сохранённая стопка. Параметры относятся ко всей строке.")
                        } else Counter("Количество", count, 1..1_000_000) { next ->
                            editor.edit { inventoryActionPatches(editor.sheet, uid, "inventory-count",
                                buildJsonObject { put("delta", next - count) }, derived.items) }
                        }
                        if (worn || canEquipInventoryItem(item)) {
                            ShareSecondaryButton({ perform("inventory-equip") }) { Text(if (worn) "Снять" else "Экипировать") }
                        }
                        if (entry["item_id"].referenceId() != null && resolveWeapon(entry,derived.items) != null)
                            ShareSecondaryButton({
                                editor.checked(close,original) { editor.sheet.equipAttack(uid,derived.items) }
                            }) { Text("Перенести в оружие") }
                        for (use in confirmedItemUses(editor.sheet, derived.items, uid)) {
                            ShareSecondaryButton({
                                editor.edit { confirmItemUsePatches(editor.sheet, derived.items, uid, use.key) }
                                close()
                            }, enabled = use.error.isBlank()) {
                                Text(use.rule.text("title").ifBlank { "Использовать" } + " · " + use.cost)
                            }
                            if (use.error.isNotBlank()) ShareHint(use.error)
                        }
                        ShareTextButton(move) { Text("Переместить в другую ячейку") }
                        ShareTextButton({ removing = true }) { Text("Удалить", color = Share.colors.danger) }
                    } else ShareValueRow("Количество", count.toString())
                }
            }
        },
        confirmButton = {
            if (removing) ShareButton({ perform("inventory-delete") }, destructive = true, enabled = editor.enabled) { Text("Удалить все") }
            else ShareTextButton(close) { Text("Закрыть") }
        },
        dismissButton = { if (removing) ShareTextButton({ removing = false }) { Text("Отмена") } },
    )
}
