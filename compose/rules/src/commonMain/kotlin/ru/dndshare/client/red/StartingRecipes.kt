package ru.dndshare.client.red

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** A restored choice needs the same catalogue and rank as a new choice. */
data class StartingRecipes(
    val available: List<CatalogueItem>,
    val selected: List<String>,
    val limit: Int,
    val issue: String?,
    val repairedChoices: JsonObject,
) {
    fun enabled(item: CatalogueItem): Boolean = issue == null &&
        (item.redKey in selected || selected.size < limit)
}

// Personal catalogue records have a custom identifier that the RED
// manufacturing endpoint cannot accept as a learned recipe.
fun CatalogueItem.redRecipe() = redKind=="pharmaceutical" && !hidden && userId==null &&
    redKey.isNotBlank() && !redKey.startsWith("custom-")

fun RedCore.recipeSelection(draft: RedDraft, items: List<CatalogueItem>): StartingRecipes {
    val choices = roleChoices(draft)
    if ("pharmaceuticals" !in roleCosts(draft.role))
        return StartingRecipes(emptyList(), emptyList(), 0, null, choices)
    val available = items.filter { it.redRecipe() }
        .distinctBy { it.redKey }
    val keys = available.mapTo(mutableSetOf()) { it.redKey }
    val limit = choices["pharmaceuticals"].number().coerceIn(0, allocation(draft).cap("pharmaceuticals"))
    val raw = choices["knownRecipes"] ?: JsonArray(emptyList())
    val selected = raw.arrayValue().mapNotNull { (it as? JsonPrimitive)?.takeIf { id -> id.isString }?.content }
    // An empty cache is not proof of removal. Keep the saved choice until a catalogue arrives.
    val valid = selected.filter { it.isNotBlank() && (items.isEmpty() || it in keys) }.distinct().take(limit)
    val issue = when {
        raw !is JsonArray || selected.size != raw.size -> "Проверьте сохранённые рецепты."
        selected.size != selected.distinct().size -> "Рецепты не должны повторяться."
        selected.size > limit -> "Слишком много рецептов."
        items.isEmpty() && selected.isNotEmpty() -> "Дождитесь загрузки рецептов RED."
        selected != valid -> "Часть рецептов недоступна в справочнике."
        else -> null
    }
    val repaired = JsonObject(choices + ("knownRecipes" to JsonArray(valid.map(::JsonPrimitive))))
    return StartingRecipes(available, selected, limit, issue, repaired)
}

fun RedCore.toggleStartingRecipe(draft: RedDraft, recipe: CatalogueItem): RedDraft {
    val fields = roleChoices(draft)
    require("pharmaceuticals" in roleCosts(draft.role) && recipe.redRecipe())
    val known = fields["knownRecipes"].arrayValue().toList()
    val key = JsonPrimitive(recipe.redKey)
    val next = if (key in known) known - key else known + key
    require(next.size <= fields["pharmaceuticals"].number())
    return draft.copy(roleChoices = JsonObject(fields + ("knownRecipes" to JsonArray(next))))
}
