package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun Wallet(editor: SheetEditor, metadata: HandbookMetadata) {
    val money = editor.sheet.values["money"].objectValue()
    val amounts = money["amounts"].objectValue()
    val coins = remember(money, metadata) {
        val words = metadata.suggests["17"].orEmpty().associateBy { it.id.toString() }
        val order = (walletCurrencyIds(money, metadata) + amounts.keys)
            .filter { (it.toLongOrNull() ?: 0) > 0 }.distinct().ifEmpty { (1..5).map(Int::toString) }
        order.map { id -> walletCoin(id, words[id], amounts) }
    }
    var open by remember { mutableStateOf(false) }
    val visible = coins.filter { it.amount != 0L }.asReversed()
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        onClick = if (editor.canEdit) ({ open = true }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(painterResource(Res.drawable.lucide_coins), "Кошелёк", Modifier.size(21.dp), tint = Share.colors.warning)
            if (visible.isEmpty()) Text("Кошелёк пуст", Modifier.weight(1f), color = Share.colors.secondary)
            else FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (coin in visible) CoinLabel(coin)
            }
            if (editor.canEdit) Icon(painterResource(Res.drawable.lucide_chevron_right), "Открыть кошелёк",
                Modifier.size(18.dp), tint = Share.colors.muted)
        }
    }
    if (open && editor.canEdit) WalletCalculator(editor, coins) { open = false }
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
        if (selected == id && editor.canEdit) WalletCalculator(editor, listOf(coin)) { selected = null }
    }
}

@Composable
private fun WalletCalculator(editor: SheetEditor, coins: List<Coin>, close: () -> Unit) {
    val money = editor.sheet.values["money"].objectValue()
    val amounts = money["amounts"].objectValue()
    var selected by remember { mutableStateOf(coins.first().id) }
    val coin = coins.find { it.id == selected } ?: coins.first()
    val balance = coin.amount
    val transfer = LocalSheetTransfer.current
    FormDialog(onDismissRequest = close, title = { ShareHeading("Кошелёк") }, scrollable = true,
        confirmButton = { ShareTextButton(close) { Text("Готово") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CoinPicker(coins, coin.id) { selected = it }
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
                    CalculatorAction("Списать", Share.colors.danger,
                        amount?.let { if (spent == null) "Не хватает" else "→ $spent" },
                        spent != null && spent in 0 until balance) { set(spent) }
                    CalculatorAction("Задать", Share.colors.highlight, amount?.let { "→ $it" },
                        amount != null && amount != balance) { set(amount) }
                    CalculatorAction("Добавить", Share.colors.success,
                        amount?.let { if (added == null) "Сверх лимита" else "→ $added" },
                        added != null && added > balance && added <= MAX_WALLET_AMOUNT) { set(added) }
                    if (transfer != null) CalculatorAction("Передать",Share.colors.highlight,
                        amount?.let { if (spent==null) "Не хватает" else "→ $spent" },
                        editor.enabled && !editor.saved.pending && amount!=null && amount in 1..balance) {
                        transfer.offer(SheetOffer.Coins(editor.sheet.version,coin,requireNotNull(amount)))
                        close()
                    }
                }
            }
        })
}
