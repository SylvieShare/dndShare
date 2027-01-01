package ru.dndshare.preview.creation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.Library
import ru.dndshare.data.searchKey
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun ShopSwitch(context: CreationContext, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    if (context.item("charClass") == null) return
    var confirm by remember { mutableStateOf(false) }
    fun switch(enabled: Boolean) = change(draft.copy(buyEquipment = enabled, cart = emptyList(),
        wealth = if (enabled) context.startingFunds() else null))
    ShareSection("Снаряжение") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Купить за стартовое золото", Modifier.weight(1f))
            ShareSwitch(draft.buyEquipment, { enabled ->
                if (!enabled && draft.cart.isNotEmpty()) confirm = true else switch(enabled)
            })
        }
        if (draft.buyEquipment) {
            ShareHint(if (draft.version == "2024") "Золото заменит комплект класса. Выбор предыстории сохранится."
                else "Золото заменит комплект класса и снаряжение предыстории.")
            ShareHint("Магазин откроется после распределения характеристик.")
        }
    }
    if (confirm) ConfirmCartReset("Вернуться к комплекту?", { confirm = false }) {
        confirm = false
        switch(false)
    }
}

@Composable
private fun ConfirmCartReset(title: String, close: () -> Unit, confirm: () -> Unit) {
    WizardConfirmation(title,"Текущая корзина будет очищена.","Очистить корзину",close,confirm=confirm)
}

@Composable
internal fun RowScope.CartButton(count: Int, open: () -> Unit) {
    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
        ShareTextButton(open) {
            Icon(painterResource(Res.drawable.lucide_box), null, Modifier.size(17.dp))
            Text(" Корзина · $count", fontSize = 13.sp)
        }
    }
}

@Composable
internal fun ShopWorkspace(
    showCart: Boolean, closeCart: () -> Unit,
    library: Library, goods: List<CatalogueItem>, count: Int,
    price: (CatalogueItem) -> String, quantity: (CatalogueItem) -> Int,
    canBuy: (CatalogueItem) -> Boolean, buy: (CatalogueItem) -> Unit,
    budget: @Composable ColumnScope.() -> Unit,
    cart: @Composable ColumnScope.((CatalogueItem) -> Unit) -> Unit,
    included: (@Composable ColumnScope.()->Unit)?=null,
    cartTotals: (@Composable () -> Unit)? = null,
    compactCart: (@Composable () -> Unit)? = null,
    cartDialogFeedback: (@Composable () -> Unit)? = null,
    categoryOrder: List<Long> = emptyList(),
) {
    var inspected by remember { mutableStateOf<CatalogueItem?>(null) }
    val inspect: (CatalogueItem) -> Unit = { inspected = it }
    val summary: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ShareSection("Бюджет", budget)
            included?.invoke(this)
            ShareSection("Корзина · $count") {
                if (count == 0) ShareHint("Добавьте предметы из каталога.")
                else cart(inspect)
            }
        }
    }
    val catalogue: @Composable () -> Unit = {
        ProductCatalogue(goods, library.metadata.types, price, quantity, canBuy, buy, inspect, categoryOrder)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 740.dp) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.weight(1f)) { catalogue() }
            Box(Modifier.width(310.dp)) { summary() }
        } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ShareSection("Бюджет", budget)
            included?.invoke(this)
            if (count > 0) compactCart?.invoke()
            catalogue()
        }
    }
    if (showCart) FormDialog(onDismissRequest = closeCart, scrollable = true,
        title = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ShareHeading("Корзина · $count")
                cartTotals?.invoke()
            }
        },
        confirmButton = { ShareTextButton(closeCart) { Text("К покупкам") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cartDialogFeedback?.invoke()
                if (count == 0) ShareHint("Корзина пуста.")
                else cart(inspect)
            }
        })
    inspected?.let { InspectWizardItem(it, library) { inspected = null } }
}

@Composable
private fun ProductCatalogue(
    goods: List<CatalogueItem>, types: List<ItemType>, price: (CatalogueItem) -> String,
    quantity: (CatalogueItem) -> Int, canBuy: (CatalogueItem) -> Boolean, buy: (CatalogueItem) -> Unit,
    inspect: (CatalogueItem) -> Unit, categoryOrder: List<Long>,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    val sorted = remember(goods, categoryOrder) {
        val groups = goods.sortedBy { it.name.searchKey() }.groupBy { it.typeId }
        (categoryOrder + groups.keys.sorted()).distinct().mapNotNull { id ->
            groups[id]?.let { id to it }
        }.toMap()
    }
    val groups = remember(sorted, search) {
        val query = search.searchKey()
        if (query.isEmpty()) sorted else sorted.mapValues { (_,items) ->
            items.filter { query in it.name.searchKey() || query in it.nameEn.orEmpty().searchKey() }
        }.filterValues { it.isNotEmpty() }
    }
    val current = selected?.takeIf { it in groups } ?: groups.keys.firstOrNull()
    val rows = groups[current].orEmpty()
    var limit by rememberSaveable(search, current) { mutableIntStateOf(12) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        ShareHeading("Каталог")
        SearchField(search, "Найти предмет") { search = it }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, entries) in groups) {
                val type = types.find { it.id == id }
                ShareChip(selected = current == id, onClick = { selected = id }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (type?.iconImageUrl != null) Artwork(type.iconImageUrl, type.name, Modifier.size(21.dp), handbook = true, fit = true)
                        else Icon(painterResource(Res.drawable.lucide_box), null, Modifier.size(16.dp))
                        Text((type?.name ?: "Тип №$id") + " · " + entries.size)
                    }
                }
            }
        }
        if (rows.isEmpty()) ShareHint("Предметы не найдены.")
        for (item in rows.take(limit)) key(item.id) {
            val size = quantity(item)
            val note = if (size > 1) " · за $size шт." else if (item.data.text("measurement") == "length")
                " · " + item.purchaseParams()["length_ft"].number() + " фт." else ""
            ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProductLabel(item, item.name, price(item) + note, Modifier.weight(1f), inspect)
                    ShareIconButton({ buy(item) }, Modifier.size(42.dp), enabled = canBuy(item)) {
                        Icon(painterResource(Res.drawable.lucide_plus), "Купить · " + item.name, Modifier.size(21.dp))
                    }
                }
            }
        }
        if (rows.size > limit) ShareSecondaryButton({ limit += 12 }, Modifier.fillMaxWidth()) {
            Text("Показать ещё · " + (rows.size - limit))
        }
    }
}

internal data class CartPreviewRow(val name: String, val count: Int, val price: String?)

@Composable
internal fun <T> CartPreview(lines: List<T>, count: Int, open: () -> Unit, describe: (T) -> CartPreviewRow) {
    ShareTile(Modifier.fillMaxWidth(), onClick = open, padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Корзина · $count", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Text("Изменить", color = Share.colors.highlight, fontSize = 13.sp)
        }
        for (entry in lines.take(2)) Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val line = describe(entry)
            Text(line.name + if (line.count > 1) " × " + line.count else "",
                Modifier.weight(1f), maxLines = 2, fontSize = 14.sp)
            Text(line.price ?: "—", color = Share.colors.warning, fontSize = 14.sp)
        }
        if (lines.size > 2) ShareHint("Ещё позиций · " + (lines.size - 2))
    }
}

@Composable
internal fun Shop(context: CreationContext, showCart: Boolean, openCart: () -> Unit, closeCart: () -> Unit, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    val balance = remember(context) { context.shopBalance() }
    val goods = remember(context.allItems, draft.contentSources) { context.catalogue.filter(::startingGoods) }
    var pending by remember { mutableStateOf<CatalogueItem?>(null) }
    ShopWorkspace(showCart, closeCart, Library(context.metadata, context.items), goods, balance.lines.sumOf { it.count },
        price = { shopCoins(itemCopper(it)?.toLong() ?: 0L) }, quantity = { it.bundleSize },
        canBuy = { balance.canAdd(it) }, buy = {
            if (magicBaseKinds(it).isNotEmpty() || initialChargeStocks(it.data).isNotEmpty()) pending = it
            else change(context.addPurchase(it))
        },
        budget = { Wealth(context, balance, change) },
        cartTotals = { ShopTotals(balance, compact = true) },
        categoryOrder = listOf(2L,14L,1L,12L,10L,13L,19L),
        compactCart = {
            CartPreview(balance.lines, balance.lines.sumOf { it.count }, openCart) { line ->
                CartPreviewRow(line.item?.name ?: "Недоступно", line.count, line.cost?.let(::shopCoins))
            }
        },
        cart = { inspect ->
            for (line in balance.lines) {
                val item = line.item
                val size = item?.bundleSize ?: 1
                val count = line.count / size
                val details = listOfNotNull(
                    line.cost?.let { shopCoins(it) } ?: "Недоступно",
                    line.count.toString() + " шт.",
                    line.params["length_ft"]?.let { it.number().toString() + " фт." },
                ) + MagicEquipmentKind.entries.mapNotNull { context.items[line.params[it.parameter].referenceId()]?.name }
                ProductLabel(item, item?.name ?: "Предмет недоступен", details.joinToString(" · "),
                    Modifier.fillMaxWidth(), inspect)
                if (item != null && line.cost != null) {
                    Counter(if (size > 1) "Упаковки" else "Количество", count,
                        0..if (balance.canAdd(item, line.params)) 999 else count) { change(context.adjustPurchase(line.index, it)) }
                }
                ShareTextButton({ change(context.adjustPurchase(line.index, 0)) }) { Text("Убрать из корзины") }
            }
        })
    pending?.let { item ->
        MagicPurchase(context, item, { pending = null }) { params ->
            change(context.addPurchase(item, params))
            pending = null
        }
    }
}

@Composable
private fun Wealth(context: CreationContext, balance: ShopBalance, change: (CreationDraft) -> Unit) {
    val draft = context.draft
    val rolls = draft.wealth?.get("rolls").arrayValue()
    var confirmation by remember { mutableStateOf<Boolean?>(null) }
    fun reset(roll: Boolean) {
        change(draft.copy(wealth = context.startingFunds(roll), cart = emptyList()))
        confirmation = null
    }
    fun request(roll: Boolean) {
        if (draft.cart.isEmpty()) reset(roll) else confirmation = roll
    }
    val rule = context.rules["wealth"].objectValue()[draft.wealth?.text("classKey").orEmpty()].objectValue()
    val dice = rule["dice"].number()
    val multiplier = rule["multiplier"].number(1)
    if (dice > 0) {
        ScrollTabs(listOf("По умолчанию", "Бросок"), if (rolls.isEmpty()) 0 else 1) {
            if ((it == 1) != rolls.isNotEmpty()) request(it == 1)
        }
        if (rolls.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (roll in rolls) SystemDie(4, 28.dp, roll.number())
                if (multiplier > 1) Text(" × $multiplier", fontWeight = FontWeight.Bold)
            }
            ShareTextButton({ request(true) }) { Text("Перебросить") }
        }
    }
    ShopTotals(balance)
    balance.problem?.let { Text(it, color = Share.colors.danger) }
    confirmation?.let { roll -> ConfirmCartReset("Изменить начальное богатство?", { confirmation = null }) { reset(roll) } }
}

@Composable
private fun ShopTotals(balance: ShopBalance, compact: Boolean = false) {
    val amounts = buildList {
        if (!compact) add("Начало" to balance.budget)
        add("Потрачено" to balance.spent)
        add("Останется" to balance.remaining)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((index, field) in amounts.withIndex()) {
            val (label, amount) = field
            val color = when {
                amount < 0 -> Share.colors.danger
                index == amounts.lastIndex -> Share.colors.highlight
                else -> Share.colors.text
            }
            Column(Modifier.weight(1f)) {
                Text(label, color = Share.colors.secondary, fontSize = 12.sp)
                Text(shopCoins(amount), color = color, fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 14.sp else 16.sp, lineHeight = 19.sp)
            }
        }
    }
}

@Composable
private fun MagicPurchase(
    context: CreationContext, item: CatalogueItem, close: () -> Unit, confirm: (JsonObject) -> Unit,
) {
    var bases by remember(item.id) { mutableStateOf(emptyMap<MagicEquipmentKind, Long>()) }
    var charges by remember(item.id) { mutableStateOf(emptyMap<String, String>()) }
    val configuration = remember(item, bases, charges) {
        runCatching { context.purchaseConfiguration(item, bases, charges) }
    }
    FormDialog(onDismissRequest = close, title = { ShareHeading(item.name) }, scrollable = true,
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
        confirmButton = { ShareButton({ confirm(configuration.getOrThrow()) }, enabled = configuration.getOrNull()?.let { context.shopBalance().canAdd(item, it) } == true) {
            Text("В корзину")
        } }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (kind in magicBaseKinds(item)) {
                    val options = context.catalogue.filter { eligibleMagicEquipmentBase(item, it, kind) }
                    val fixed = magicEquipmentBase(item, JsonObject(emptyMap()), kind)
                    if (fixed != null) ShareValueRow(kind.title, context.items[fixed]?.name ?: "Недоступно")
                    else ChooseRow(kind.title, options.map { it.id.toString() to it.name },
                        listOfNotNull(bases[kind]?.toString())) { bases = bases + (kind to it.toLong()) }
                }
                for (stock in initialChargeStocks(item.data)) {
                    if (stock.rule.text("mode") == "fixed") ShareValueRow(stock.title, stock.rule.text("value"))
                    else ShareLabeledField(charges[stock.key].orEmpty(), {
                        charges = charges + (stock.key to it)
                    }, stock.title)
                }
                configuration.exceptionOrNull()?.message?.let { ShareHint(it) }
            }
        })
}
