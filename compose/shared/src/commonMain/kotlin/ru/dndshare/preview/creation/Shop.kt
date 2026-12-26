package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import ru.dndshare.client.model.*
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun ShopSwitch(context: CreationContext, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    if (context.item("charClass") == null) return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Купить снаряжение за золото", Modifier.weight(1f))
        ShareSwitch(draft.buyEquipment, { enabled ->
            change(draft.copy(buyEquipment = enabled, cart = emptyList(),
                wealth = if (enabled) context.startingFunds() else null))
        })
    }
}

@Composable
internal fun Shop(context: CreationContext, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    if (!draft.buyEquipment) return
    val budget = draft.wealth?.get("gold").number() * 100
    val spent = cartCopper(context)
    val options = remember(context.catalogue) { context.catalogue.filter(::startingGoods).sortedBy { it.name } }
    var show by remember { mutableStateOf(false) }
    ShareHeading("Стартовый магазин")
    ShareHint("Остаток · " + coins(budget - spent) + " из " + coins(budget))
    if (draft.cart.isEmpty()) {
        val rolled = draft.wealth?.get("rolls").arrayValue()
        if (rolled.isNotEmpty()) {
            ShareHint("Выпало · " + rolled.joinToString(" + ") + " · множитель " + draft.wealth?.get("multiplier").number(1))
            ShareTextButton({ change(draft.copy(wealth = context.startingFunds())) }) { Text("Вернуть фиксированную сумму") }
        }
        ShareTextButton({ change(draft.copy(wealth = context.startingFunds(true))) }) {
            Text("Бросить кубики для стартового золота")
        }
    }
    for (row in draft.cart) {
        val item = context.items[row["item_id"].referenceId()] ?: continue
        val quantity = item.data["purchase_quantity"].number(1).coerceAtLeast(1)
        val count = row["count"].number() / quantity
        val cost = itemCopper(item) ?: continue
        Counter(item.name + if (quantity > 1) " · $quantity шт." else "", count,
            0..if (budget - spent >= cost) 999 else count) { change(context.buy(item, it)) }
    }
    ShareSecondaryButton({ show = true }) { Text("Купить предмет") }
    if (show) {
        val available = options.filter { (itemCopper(it) ?: Int.MAX_VALUE) <= budget - spent }
        ShopProducts(available, category = { item -> context.metadata.types.find { it.id == item.typeId }?.name.orEmpty() },
            price = { coins(itemCopper(it) ?: 0) }, quantity = { it.data["purchase_quantity"].number(1) }, onSelect = { item ->
            val previous = draft.cart.find { it["item_id"].referenceId() == item.id }
            val quantity = item.data["purchase_quantity"].number(1).coerceAtLeast(1)
            val count = previous?.get("count").number() / quantity
            if (count < 999) change(context.buy(item, count + 1))
            show = false
        }, close = { show = false })
    }
}

private fun coins(value: Int): String {
    val parts = listOf(value / 100 to "зм", value % 100 / 10 to "см", value % 10 to "мм")
    return parts.filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }.ifBlank { "0 зм" }
}
@Composable
internal fun ShopProducts(
    items: List<CatalogueItem>, category: (CatalogueItem) -> String, price: (CatalogueItem) -> String,
    quantity: (CatalogueItem) -> Int, onSelect: (CatalogueItem) -> Unit, close: () -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var section by remember { mutableStateOf("") }
    val sections = remember(items) { items.map(category).filter(String::isNotBlank).distinct().sorted() }
    FormDialog(onDismissRequest = close, title = { ShareHeading("Покупка") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(search) { search = it }
                if (sections.size > 1) ChooseRow("Категория", listOf("" to "Все") + sections.map { it to it },
                    listOf(section)) { section = it }
                val matching = items.filter { (section.isBlank() || category(it) == section) &&
                    (it.name.contains(search.trim(), true) || it.nameEn.orEmpty().contains(search.trim(), true)) }
                if (matching.isEmpty()) ShareHint("Нет доступных позиций по этому запросу и бюджету.")
                LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(matching, key = { it.id }) { row ->
                        var details by remember { mutableStateOf(false) }
                        val description = row.data.text("description").ifBlank { row.data.text("desc") }
                        ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised, padding = PaddingValues(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                if (row.iconImageUrl != null) Artwork(row.iconImageUrl, row.name, Modifier.size(36.dp), handbook = true, fit = true)
                                Column(Modifier.weight(1f)) {
                                    Text(row.name, fontSize = 14.sp, lineHeight = 18.sp)
                                    Text(price(row) + if (quantity(row) > 1) " · " + quantity(row) + " шт." else "",
                                        color = Share.colors.highlight, fontSize = 13.sp)
                                }
                                ShareTextButton({ onSelect(row) }) { Text("Купить") }
                            }
                            if (description.isNotBlank()) {
                                ShareTextButton({ details = !details }) { Text(if (details) "Свернуть" else "Описание") }
                                if (details) RichDescription(description)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { ShareTextButton(close) { Text("Закрыть") } })
}
