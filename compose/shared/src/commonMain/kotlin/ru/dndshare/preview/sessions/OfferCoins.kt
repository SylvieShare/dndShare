package ru.dndshare.preview.sessions

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun OfferCoins(
    sheet: CharacterSheet, enabled: Boolean,
    confirm: (Coin, Long, () -> Unit) -> Unit,
) {
    val space = LocalSpace.current
    val wallet = sheet.values["money"].objectValue()["amounts"].objectValue()
    val currencies = rememberRequest(sheet.sourceId, sheet.sourceVersionId) {
        space.catalogue.handbookDictionary(sheet.sourceId, 17L)
    }
    ShareHeading("Монеты")
    Loaded(currencies) { words ->
        val coins = remember(words, wallet) {
            words.filter { it.id > 0 }.distinctBy { it.id }.map { walletCoin(it.id.toString(), it, wallet) }
        }
        if (coins.isEmpty()) {
            ShareHint("В словаре нет доступных валют.")
            return@Loaded
        }
        var selected by remember { mutableStateOf<String?>(null) }
        val coin = coins.find { it.id == selected } ?: coins.firstOrNull { (it.amount ?: 0L) > 0 } ?: coins.first()
        CoinPicker(coins, coin.id) { selected = it }
        var count by remember(coin.id) { mutableStateOf("1") }
        val amount = count.toLongOrNull()
        val balance = coin.amount ?: 0L
        ShareLabeledField(count, { count = it }, "Сумма", hint = when {
            coin.amount == null -> "Проверьте баланс в кошельке"
            balance == 0L -> "Нет монет этой валюты"
            amount == null || amount !in 1..MAX_WALLET_AMOUNT -> "Введите целое положительное число до $MAX_WALLET_AMOUNT"
            amount > balance -> "Недостаточно монет · доступно $balance"
            else -> "Останется · ${balance - amount}"
        })
        ShareButton({
            if (amount != null && amount in 1..balance) confirm(coin, amount) { count = "1" }
        }, enabled = enabled && amount != null && amount in 1..balance) { Text("Передать монеты") }
    }
}
