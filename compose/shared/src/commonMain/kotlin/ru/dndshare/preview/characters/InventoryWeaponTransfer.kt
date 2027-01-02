package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun InventoryWeaponTransfer(
    editor: SheetEditor, derived: DndDerivedValues,
    original: JsonObject, current: JsonObject, close: () -> Unit, committed: () -> Unit,
) {
    val source = magicSource(original, derived.items)
    val kind = MagicEquipmentKind.Weapon
    val needsBase = source != null && chosenBase(source, original, kind) == null
    val count = original["count"].number(1)
    val enabled = editor.enabled && current == original
    var amount by remember(original) { mutableStateOf(count.toString()) }
    var selected by remember(original) { mutableStateOf<CatalogueItem?>(null) }
    var picking by remember(original) { mutableStateOf(false) }
    var failure by remember(amount, selected) { mutableStateOf<String?>(null) }
    val quantity = amount.toIntOrNull()?.takeIf { it in 1..count }
    if (picking && source != null) {
        LocalCataloguePicker.current(CataloguePick(
            kind.title, editor.sheet.catalogueContext(), { listOf(kind.typeId) }, { picking = false },
            sources = editor.sheet.catalogueSources(), allowEditing = false, enabled = enabled,
            accept = { eligibleMagicEquipmentBase(source,it,kind) }, confirm = { "Выбрать основу" },
        ) { base ->
            selected = base
            picking = false
        })
        return
    }

    FormDialog(onDismissRequest = close, title = { ShareHeading("Перенести в оружие") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(inventoryName(original, derived.items))
                if (current != original) ShareHint("Стопка изменилась. Откройте перенос заново.")
                if (count > 1) {
                    ShareLabeledField(amount, { amount = it.take(12) }, "Количество",
                        hint = "Доступно · $count", enabled = enabled,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShareTextButton({ amount = "1" }, enabled = enabled && amount != "1") { Text("Одну штуку") }
                        ShareTextButton({ amount = count.toString() }, enabled = enabled && amount != count.toString()) {
                            Text("Всю стопку")
                        }
                    }
                    if (quantity != null) ShareValueRow("Остаток в сумке", (count - quantity).toString())
                }
                if (needsBase) ShareValueRow(kind.title, selected?.name ?: "Выбрать", filled = true,
                    onClick = if (enabled) ({ picking = true }) else null)
                failure?.let { ShareHint(it) }
            }
        },
        confirmButton = {
            ShareButton({
                val number = requireNotNull(quantity)
                val items = selected?.let { derived.items + (it.id to it) } ?: derived.items
                val prepared = runCatching { editor.sheet.equipAttack(original.text("uid"),items,number,selected?.id,original) }
                prepared.onSuccess { patches -> editor.checked(committed,source) { patches } }
                    .onFailure { failure = it.message ?: "Не удалось перенести предмет." }
            }, enabled = enabled && quantity != null && (!needsBase || selected != null)) { Text("Перенести") }
        },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
    )
}
