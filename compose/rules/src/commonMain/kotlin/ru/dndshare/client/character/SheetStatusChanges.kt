package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.CatalogueItem
import ru.dndshare.client.model.text

fun selectedStatusPatches(sheet: CharacterSheet, selected: List<Long>, items: Map<Long, CatalogueItem>): List<SheetPatch> {
    val previous = sheet.values["states"].arrayValue().map { it.objectValue() }
    var active: List<JsonElement> = previous.filter { it["effect_id"].referenceId() in selected }
    for (id in selected) {
        if (active.any { it.objectValue()["effect_id"].referenceId() == id }) continue
        val effect = items[id] ?: error("Выбранное состояние пока недоступно. Дождитесь загрузки справочника.")
        val created = createStatusInstance(effect, buildJsonObject { put("kind", "manual") })
        active = addStatusInstance(active, effect, created)
    }
    for (row in previous) {
        if (active.any { it.objectValue()["uid"] == row["uid"] }) continue
        val source = items[row["effect_id"].referenceId()] ?: continue
        val end = source.data["on_end_effect"].referenceId() ?: continue
        require(items[end]?.typeId == 15L) { "Дождитесь загрузки следующего эффекта из справочника." }
    }
    val result = withStatusEndEffects(previous, active, items).map { it.objectValue() }
    if (result == previous) return emptyList()
    require(previous.map { it.text("uid") }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().values.none { it > 1 }) {
        "В листе есть повторяющиеся идентификаторы состояний. Проверьте данные персонажа."
    }
    if (sheet.values["states"] !is JsonArray || (previous + result).any { it.text("uid").isBlank() }) {
        return listOf(SheetPatch(path = sheetPath("values", "states"), value = JsonArray(result)))
    }
    fun path(row: JsonObject) = sheetPath("values", "states") + sheetSelector("uid", row.getValue("uid"))
    val old = previous.associateBy { it.text("uid") }
    val current = result.associateBy { it.text("uid") }
    return buildList {
        for ((uid, row) in old) if (uid !in current) add(SheetPatch("remove", path(row)))
        for ((uid, row) in current) {
            val original = old[uid]
            when {
                original == null -> add(SheetPatch("insert", path(row), row))
                original != row -> add(SheetPatch(path = path(row), value = row))
            }
        }
    }
}
