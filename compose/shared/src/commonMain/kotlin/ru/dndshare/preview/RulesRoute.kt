package ru.dndshare.preview

import ru.dndshare.client.model.GameContext

private val slugSeparator = Regex("[^a-z0-9]+")
private fun String.ruleSlug() = lowercase().replace(slugSeparator,"-").trim('-').ifEmpty { "unknown" }

internal fun GameContext.rulesRoot() = "/rules/"+sourceName.ruleSlug()+"/"+version.ruleSlug()

internal enum class RulesBook(val root: String,val file: String) {
    Classic("/rules/dnd5e/2014","2014"),
    Revised("/rules/dnd5e/2024","2024"),
    Red("/rules/cyberpunk/red","red"),
}

internal fun rulesEdition(path: String): String = path.substringBefore('#').split('/').take(4).joinToString("/")

internal fun rulesBook(path: String): RulesBook? =
    RulesBook.entries.firstOrNull { it.root == rulesEdition(path) }

internal fun unavailableEdition(path: String): String = when (val root = rulesEdition(path)) {
    "/rules/vampire-tm/v20" -> "Vampire: The Masquerade · V20"
    else -> root.removePrefix("/rules/").replace("-", " ").replace("/", " · ")
}

internal fun GameContext?.handbookForRules(path: String): String =
    if (this != null && sourceVersionId > 0 && rulesRoot() == rulesEdition(path))
        "/handbook?sourceVersionId=" + sourceVersionId else "/handbook"
