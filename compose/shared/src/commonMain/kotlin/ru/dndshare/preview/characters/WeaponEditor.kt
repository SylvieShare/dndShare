package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.statTitles
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun AttackSettings(editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout, close: () -> Unit) {
    val entry = view.entry
    val uid = entry.text("uid")
    val sheet = editor.sheet
    var panel by remember { mutableStateOf("") }
    val editable = editor.owner && uid.isNotBlank()
    when (panel) {
        "edit" -> WeaponEditor(editor, derived, view, close)
        "info" -> FormDialog(onDismissRequest = close, scrollable = true,
            title = { ShareHeading(view.item.name) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (view.item.data.text("desc").isNotBlank()) RichDescription(view.item.data.text("desc"))
                    for (line in view.attackSources) ShareValueRow(line.source, line.expression)
                    if (entry.text("desc").isNotBlank()) RichDescription(entry.text("desc"))
                }
            }, confirmButton = { ShareTextButton(close) { Text("Закрыть") } })
        "delete" -> ShareDialog(onDismissRequest = close, title = { ShareHeading("Удалить оружие?") },
            text = { Text(view.item.name) },
            confirmButton = { ShareButton({
                editor.checked(close, magicSource(entry, derived.items)) { weaponRemovalPatches(sheet, uid) }
            }, enabled = editor.enabled, destructive = true) { Text("Удалить") } },
            dismissButton = { ShareTextButton(close) { Text("Отмена") } })
        else -> ShareActionMenu(close, anchor = ShareMenuAnchor.Pointer, width = 310.dp) {
            ShareActionItem("Описание", icon = {
                Icon(painterResource(Res.drawable.lucide_book_open), null, tint = Share.colors.info)
            }, onClick = shareMenuExitAction { panel = "info" })
            if (editable) {
                ShareActionItem("Изменить", enabled = editor.enabled, icon = {
                    Icon(painterResource(Res.drawable.lucide_pencil), null, tint = Share.colors.warning)
                }, onClick = shareMenuExitAction { panel = "edit" })
                ShareActionItem("Удалить", enabled = editor.enabled, danger = true, icon = {
                    Icon(painterResource(Res.drawable.lucide_trash), null)
                }, onClick = shareMenuExitAction { panel = "delete" })
            }
            ItemUseButton(editor, derived, "weapon", entry, close)
            CreationLifetime(editor, entry, close)
            if (editable) {
                if (entry["item_id"].referenceId() != null) ShareActionItem("Перенести в снаряжение",
                    enabled = editor.enabled, onClick = {
                        editor.checked(close, magicSource(entry, derived.items)) { sheet.returnAttackToBag(uid) }
                    })
                val order = sheet.values["weapon"].arrayValue().map { it.objectValue().text("uid") }
                val index = order.indexOf(uid)
                if (order.size > 1 && order.none(String::isBlank) && order.distinct().size == order.size) {
                    for ((offset, label) in listOf(-1 to "Переместить выше", 1 to "Переместить ниже")) {
                        if (index + offset in order.indices) ShareActionItem(label, enabled = editor.enabled) {
                            editor.apply(listOf(weaponOrderPatch(order, uid, index + offset)), close)
                        }
                    }
                }
                MagicItemActions(editor, derived, entry, true, close)
            }
        }
    }
}

@Composable
private fun WeaponEditor(editor: SheetEditor, derived: DndDerivedValues, view: WeaponReadout, close: () -> Unit) {
    val original = remember { view.entry }
    var draft by remember { mutableStateOf(original) }
    val current = original == view.entry
    val uid = original.text("uid")
    fun field(key: String, value: JsonElement?) {
        draft = JsonObject(if (value == null) draft - key else draft + (key to value))
    }
    val extra = draft["add_attacks"].arrayValue()
    val preview = remember(draft, derived) { weaponReadout(editor.sheet, draft, derived.items, derived.metadata) }
    ShareEditorPanel(compact = LocalWindow.current == ShareWindow.Phone, close = close, width = 540.dp,
        title = {
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) { ShareHeading(view.item.name) }
            ShareIconButton(close) { Icon(painterResource(Res.drawable.lucide_x), "Закрыть") }
        },
        actions = {
            ShareEditorActions("Отмена", "Сохранить", current && editor.enabled && draft != original && preview != null, close) {
                editor.checked(close, magicSource(original, derived.items)) {
                    listOf(SheetPatch(path = sheetPath("values", "weapon") + sheetSelector("uid", JsonPrimitive(uid)), value = draft))
                }
            }
        }) {
        if (!current) ShareHint("Оружие изменилось. Откройте редактор заново.")
        else {
            val overrides = draft["override"].objectValue()
            ShareLabeledField(overrides.text("name"), { text ->
                val updated = if (text.isBlank()) overrides - "name" else overrides + ("name" to JsonPrimitive(text.take(180)))
                field("override", if (updated.isEmpty()) null else JsonObject(updated))
            }, "Название экземпляра", Modifier.fillMaxWidth())
            ChooseRow("Характеристика", (listOf("Автоматически") + statTitles).mapIndexed { i, name -> "$i" to name },
                listOf(draft["stat_suggest_id"].referenceId()?.toString() ?: "0")) { selected ->
                field("stat_suggest_id", selected.toInt().takeIf { it > 0 }?.let(::JsonPrimitive))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Владение вручную", Modifier.weight(1f))
                ShareSwitch(draft["proficient"] == JsonPrimitive(true), { field("proficient", JsonPrimitive(it)) })
            }
            val params = draft["params"].objectValue()
            Counter("Магия", params["magic_bonus"].number(), 0..3) {
                field("params", JsonObject(params + ("magic_bonus" to JsonPrimitive(it))))
            }
            ShareMenuDivider()
            ShareHeading("Дополнительный урон")
            if (preview != null) WeaponFormula(preview.parts.map { FormulaSource("Оружие", SheetDamageTerm(it.formula, it.type, it.color).typedExpression()) }
                + preview.damageSources, Share.colors.warning)
            for ((index, raw) in extra.withIndex()) {
                val row = raw.objectValue()
                fun change(next: JsonObject?) {
                    val updated = extra.toMutableList()
                    if (next == null) updated.removeAt(index) else updated[index] = next
                    field("add_attacks", if (updated.isEmpty() && "add_attacks" !in original) null else JsonArray(updated))
                }
                ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised, padding = PaddingValues(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Counter("Количество", row["count"].number(1), 1..100) {
                                change(JsonObject(row + ("count" to JsonPrimitive(it))))
                            }
                        }
                        ShareEditorRemove("Удалить урон", true, { change(null) }) {
                            Icon(painterResource(Res.drawable.lucide_trash), null, tint = it)
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (sides in listOf(0,4,6,8,10,12,20,100)) {
                            val key = if (sides == 0) "" else "d$sides"
                            val chosen = (row["dice_id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                            val selected = chosen == key || (chosen.isNotBlank() &&
                                derived.metadata.suggests["1"]?.find { it.id.toString() == chosen }?.value == key)
                            ShareTile(Modifier.size(48.dp).semantics {
                                contentDescription = if (sides == 0) "Постоянный урон" else "Кость d$sides"
                            }, selected = selected, onClick = {
                                change(JsonObject(row + ("dice_id" to if (sides == 0) JsonNull else JsonPrimitive(key))))
                            }, padding = PaddingValues(0.dp)) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    if (sides == 0) Text("+", fontSize = 20.sp) else SystemDie(sides, 37.dp)
                                }
                            }
                        }
                    }
                    val types = derived.metadata.suggests["12"].orEmpty()
                    ChooseRow("Тип урона", listOf("0" to "Без типа") + types.map { it.id.toString() to it.value },
                        listOf((row["type_suggest_id"] ?: row["type"]).referenceId()?.toString() ?: "0")) { type ->
                        change(JsonObject((row - "type") + ("type_suggest_id" to if (type == "0") JsonNull else JsonPrimitive(type.toLong()))))
                    }
                }
            }
            ShareSecondaryButton({
                field("add_attacks", JsonArray(extra + buildJsonObject { put("count", 1); put("dice_id", "d6") }))
            }, Modifier.fillMaxWidth()) { Text("+  Добавить урон") }
            DescriptionField(draft.text("desc"), "Заметки") { field("desc", JsonPrimitive(it)) }
        }
    }
}
