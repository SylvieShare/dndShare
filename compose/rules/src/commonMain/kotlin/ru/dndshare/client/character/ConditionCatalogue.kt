package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun CatalogueItem.statusSummary(): String = buildList {
    add(when (data.text("polarity")) {
        "positive" -> "Положительный"
        "negative" -> "Отрицательный"
        else -> "Нейтральный"
    })
    add(statusDurationLabel(data["duration"]))
    if (data["concentration"] == JsonPrimitive(true)) add("Концентрация")
}.joinToString(" · ")

fun Collection<CatalogueItem>.conditionBooks(allowed: Set<Long>?): List<Book> =
    asSequence().filterNot { it.hidden }.flatMap { it.contentSources }
        .filter { allowed == null || it.id in allowed }.distinctBy { it.id }.sortedBy { it.name }.toList()

fun CatalogueItem.availableCondition(allowed: Set<Long>?, filter: Set<Long>): Boolean =
    !hidden && (allowed == null || matchesBooks(allowed)) && (filter.isEmpty() || matchesBooks(filter))
