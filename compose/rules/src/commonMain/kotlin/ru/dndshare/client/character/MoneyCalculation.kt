package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

const val MAX_WALLET_AMOUNT = 9_007_199_254_740_991L

fun walletAmount(input: JsonObject, key: String): Long {
    val raw = input[key]
    if (raw == null || raw == JsonNull) return 0
    return (raw as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { it in 0..MAX_WALLET_AMOUNT }
        ?: error("Введите целое неотрицательное количество монет.")
}

fun walletCurrencyIds(money: JsonObject, metadata: HandbookMetadata): List<String> =
    (money["order"].arrayValue().mapNotNull { it.referenceId()?.toString() } +
            metadata.suggests["17"]
                .orEmpty()
                .sortedWith(compareBy<Suggest> { it.id }.thenBy { it.value })
                .map { it.id.toString() })
        .distinct()

fun moneyCalculation(input: JsonObject, currency: String, expression: String, sign: Int): Long {
    require(currency.toLongOrNull()?.let { it > 0 } == true && sign in listOf(-1, 1))
    return adjustedBalance(walletAmount(input, currency), arithmeticLongAmount(expression), sign)
}

fun CharacterSheet.walletBalancePatch(currency: String, balance: Long): SheetPatch {
    require(currency.toLongOrNull()?.let { it > 0 } == true && balance in 0..MAX_WALLET_AMOUNT)
    val money = values["money"].objectValue()
    val value = JsonPrimitive(balance)
    val amounts = money["amounts"]
    return if (amounts is JsonObject) SheetPatch(
        path = sheetPath("values", "money", "amounts", currency), value = value,
    ) else SheetPatch(path = sheetPath("values", "money"), value = JsonObject(money +
        ("amounts" to buildJsonObject { put(currency, value) })))
}

fun adjustedBalance(balance: Long, amount: Long, sign: Int): Long {
    require(balance in 0..MAX_WALLET_AMOUNT && amount in 0..MAX_WALLET_AMOUNT && (sign == -1 || sign == 1))
    val next = balance + sign * amount
    require(next >= 0) { "Недостаточно монет." }
    require(next <= MAX_WALLET_AMOUNT) { "Слишком большое количество монет." }
    return next
}
