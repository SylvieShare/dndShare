package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private val denominations = listOf("мм", "см", "эм", "зм", "пм")
private val metals = listOf(Color(0xffe59870), Color(0xffc7cfdf), Color(0xff9ad5b9), Color(0xffffca59), Color(0xffa4caff))

private data class Coin(val id: String, val title: String, val image: String?, val color: Color, val amount: Long?)

@Composable
private fun CoinLabel(coin: Coin, selected: Boolean = false, choose: (() -> Unit)? = null) {
    val modifier = if (choose == null) Modifier else Modifier.clip(MaterialTheme.shapes.small)
        .background(if (selected) coin.color.copy(alpha = .17f) else Share.colors.raised)
        .clickable(role = Role.RadioButton, onClick = choose).heightIn(min = 45.dp).padding(horizontal = 8.dp)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!coin.image.isNullOrBlank()) Artwork(coin.image, coin.title, Modifier.size(24.dp), handbook = true, fit = true)
        else Box(Modifier.size(18.dp).background(coin.color, CircleShape)
            .padding(3.dp).border(1.dp, Color.Black.copy(alpha = .3f), CircleShape))
        Column {
            Text(coin.amount?.toString() ?: "?", fontWeight = FontWeight.Bold, color = coin.color, fontSize = 15.sp)
            if (choose != null || coin.image.isNullOrBlank()) Text(coin.title, fontSize = 11.sp,
                lineHeight = 14.sp, color = Share.colors.secondary)
        }
    }
}

@Composable
internal fun Wallet(editor: SheetEditor, metadata: HandbookMetadata) {
    val money = editor.sheet.values["money"].objectValue()
    val amounts = money["amounts"].objectValue()
    val coins = remember(money, metadata) {
        val words = metadata.suggests["17"].orEmpty().associateBy { it.id.toString() }
        val order = (walletCurrencyIds(money, metadata) + amounts.keys)
            .filter { (it.toLongOrNull() ?: 0) > 0 }.distinct().ifEmpty { (1..5).map(Int::toString) }
        order.map { id ->
            val word = words[id]
            val index = (id.toIntOrNull() ?: 0) - 1
            Coin(id, word?.value ?: denominations.getOrNull(index) ?: "№$id", word?.iconImageUrl,
                colorFromHex(word?.color.orEmpty(), metals.getOrNull(index) ?: Color.LightGray),
                runCatching { walletAmount(amounts, id) }.getOrNull())
        }
    }
    var open by remember { mutableStateOf(false) }
    val visible = coins.filter { it.amount != 0L }.asReversed()
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        onClick = if (editor.owner) ({ open = true }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(painterResource(Res.drawable.lucide_coins), "Кошелёк", Modifier.size(21.dp), tint = Share.colors.warning)
            if (visible.isEmpty()) Text("Кошелёк пуст", Modifier.weight(1f), color = Share.colors.secondary)
            else FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (coin in visible) CoinLabel(coin)
            }
            if (editor.owner) Icon(painterResource(Res.drawable.lucide_chevron_right), "Открыть кошелёк",
                Modifier.size(18.dp), tint = Share.colors.muted)
        }
    }
    if (open && editor.owner) WalletCalculator(editor, coins) { open = false }
}

@Composable
internal fun CurrencyRows(editor: SheetEditor, order: List<String>, names: Map<String, String>) {
    val amounts = editor.sheet.values["money"].objectValue()["amounts"].objectValue()
    var selected by remember { mutableStateOf<String?>(null) }
    for (id in order) {
        val coin = Coin(id, names[id] ?: "№$id", null, Share.colors.highlight,
            runCatching { walletAmount(amounts, id) }.getOrNull())
        ShareValueRow(coin.title, coin.amount?.toString() ?: "Проверьте значение", filled = true,
            onClick = if (editor.enabled) ({ selected = id }) else null)
        if (selected == id && editor.owner) WalletCalculator(editor, listOf(coin)) { selected = null }
    }
}

@Composable
private fun WalletCalculator(editor: SheetEditor, coins: List<Coin>, close: () -> Unit) {
    val money = editor.sheet.values["money"].objectValue()
    val amounts = money["amounts"].objectValue()
    var selected by remember { mutableStateOf(coins.first().id) }
    val coin = coins.find { it.id == selected } ?: coins.first()
    val balance = coin.amount
    FormDialog(onDismissRequest = close, title = { ShareHeading("Кошелёк") }, scrollable = true,
        confirmButton = { ShareTextButton(close) { Text("Готово") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (unit in coins) CoinLabel(unit, unit.id == coin.id) { selected = unit.id }
                }
                if (balance == null) ShareHint("Проверьте значение валюты в листе.")
                else SheetCalculator(editor.enabled, MAX_WALLET_AMOUNT) { amount, clear ->
                    fun set(next: Long?) {
                        if (next == null || next !in 0..MAX_WALLET_AMOUNT) return
                        editor.checked(clear) {
                            val value = JsonPrimitive(next)
                            val patch = if (money["amounts"] is JsonObject) {
                                SheetPatch(path = sheetPath("values", "money", "amounts", coin.id), value = value)
                            } else {
                                val updated = JsonObject(money + ("amounts" to JsonObject(amounts + (coin.id to value))))
                                SheetPatch(path = sheetPath("values", "money"), value = updated)
                            }
                            listOf(patch)
                        }
                    }
                    val spent = amount?.let { runCatching { adjustedBalance(balance, it, -1) }.getOrNull() }
                    val added = amount?.let { runCatching { adjustedBalance(balance, it, 1) }.getOrNull() }
                    CalculatorAction("Дать", Share.colors.danger,
                        amount?.let { if (spent == null) "Не хватает" else "→ $spent" },
                        spent != null && spent in 0 until balance) { set(spent) }
                    CalculatorAction("Задать", Share.colors.highlight, amount?.let { "→ $it" },
                        amount != null && amount != balance) { set(amount) }
                    CalculatorAction("Взять", Share.colors.success,
                        amount?.let { if (added == null) "Сверх лимита" else "→ $added" },
                        added != null && added > balance && added <= MAX_WALLET_AMOUNT) { set(added) }
                }
            }
        })
}
