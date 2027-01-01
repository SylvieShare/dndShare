package ru.dndshare.preview

import kotlinx.serialization.json.JsonPrimitive
import ru.dndshare.client.character.creation.itemChoices
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal data class FeatSummary(val requirements: String, val markers: String)

internal fun CatalogueItem.featSummary(): FeatSummary {
    val category = when (data.text("category")) {
        "origin" -> "Черта происхождения"
        "general" -> "Универсальная черта"
        "epic_boon" -> "Эпический дар"
        "fighting_style" -> "Боевой стиль"
        else -> null
    }
    val markers = buildList {
        val count = itemChoices(this@featSummary).sumOf { it["count"].number(1) }
        if (count > 0) add("${count}×")
        if (data["repeatable"] == JsonPrimitive(true)) add("↻")
    }
    return FeatSummary(listOfNotNull(category, featPrerequisiteLabel()).joinToString(" · "), markers.joinToString(" "))
}
