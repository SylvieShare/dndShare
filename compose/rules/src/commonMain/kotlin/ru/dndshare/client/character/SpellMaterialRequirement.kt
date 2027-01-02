package ru.dndshare.client.character

/** Display information only. Prices in a spell description do not authorize a deduction. */
data class SpellMaterialRequirement(val description: String, val name: String, val priceLabel: String)

private const val Amount = """\d(?:[\d., \u00a0\u202f]*\d)?"""
private const val Currency = """[зсэмп]м|gp|sp|cp|ep|pp|(?:золот\p{L}*|серебр\p{L}*|медн\p{L}*|платин\p{L}*|электр\p{L}*)\s+монет\p{L}*|(?:gold|silver|copper|electrum|platinum)\s+pieces?|золотых|серебряных|медных|платиновых|электрумовых"""
private const val Minimum = """как\s*минимум|не\s+(?:менее|меньше)|по\s+меньшей\s+мере|минимум|хотя\s+бы|at\s+least"""
private val price = Regex("""($Amount(?:\s*[–-]\s*$Amount)?)\s*($Currency)(?![\p{L}\d])\.?""", RegexOption.IGNORE_CASE)
private val pricePrefix = Regex(
    """(?:[,;]\s*)?\s*(?:стоимост[ьи]\p{L}*|стоящ\p{L}*|ценой|на|worth|costing)\s+(?:(?:$Minimum|в\s+сумме|всего)\s+)*$""",
    RegexOption.IGNORE_CASE,
)
private val minimumPrice = Regex("""(?:$Minimum)\s*$""", RegexOption.IGNORE_CASE)
private val contextual = Regex("""кажд|долж|(?:^|\s)за\s+(?:уров|круг|цел|существ)|(?:^|\s)или(?:\s|$)""", RegexOption.IGNORE_CASE)
private val whitespace = Regex("""[\s\u00a0\u202f]+""")

private fun String.currencyLabel(): String = when {
    this in setOf("зм","gp") || startsWith("золот") || startsWith("gold") -> "зм"
    this in setOf("см","sp") || startsWith("серебр") || startsWith("silver") -> "см"
    this in setOf("мм","cp") || startsWith("медн") || startsWith("copper") -> "мм"
    this in setOf("эм","ep") || startsWith("электр") || startsWith("electrum") -> "эм"
    else -> "пм"
}

private data class MaterialPrice(val match: MatchResult, val prefix: MatchResult?, val label: String)

internal fun spellMaterialRequirement(raw: String): SpellMaterialRequirement {
    val text = raw.replace(whitespace, " ").trim().ifBlank { "Материальный компонент" }
    val prices = price.findAll(text).mapNotNull { match ->
        val (amount, unit) = match.destructured
        val before = text.substring(0, match.range.first)
        val previous = before.lastOrNull()
        if (previous != null && (previous.isLetterOrDigit() || previous == '-' || previous == '−') ||
            amount.none { it in '1'..'9' }) return@mapNotNull null

        val unitKey = unit.lowercase()
        val prefix = pricePrefix.find(before)
        if (prefix == null && (unitKey in setOf("золотых","серебряных","медных","платиновых","электрумовых") ||
                unitKey in setOf("см","мм","пм") && text != match.value)) return@mapNotNull null

        val minimum = if (minimumPrice.containsMatchIn(before)) "от " else ""
        MaterialPrice(match, prefix, minimum + amount + " " + unitKey.currencyLabel())
    }.toList()

    val single = prices.singleOrNull()
    // Keep alternatives and per-unit conditions verbatim. Only a clear standalone price can move out of the sentence.
    val name = if (single != null && !contextual.containsMatchIn(text)) {
        val before = text.substring(0, single.match.range.first)
        val after = text.substring(single.match.range.last + 1)
        val withoutPrice = when {
            single.prefix != null -> before.substring(0, single.prefix.range.first) + after
            before.trimEnd().endsWith("(") && after.trimStart().startsWith(")") ->
                before.trimEnd().dropLast(1) + after.trimStart().drop(1)
            else -> text
        }
        withoutPrice.replace(Regex("""[,;]\s*(?=(?:и|или)\s)""", RegexOption.IGNORE_CASE), " ")
            .replace(whitespace, " ").trim(' ', ',', ';', '.').ifBlank { text }
    } else text
    return SpellMaterialRequirement(raw, name, prices.map { it.label }.distinct().joinToString(" · "))
}
