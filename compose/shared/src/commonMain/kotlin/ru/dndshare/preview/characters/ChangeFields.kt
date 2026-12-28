package ru.dndshare.preview.characters

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.plain

private val captions = mapOf(
    "publicVisible" to "Доступ по ссылке", "iconImageId" to "Иконка персонажа", "sourceVersionId" to "Редакция",
    "concentration" to "Концентрация", "lvl" to "Развитие", "xp" to "Опыт", "items" to "Инвентарь",
    "weapon" to "Оружие", "sections" to "Разделы", "equipped" to "Экипировка", "spells" to "Заклинания",
    "slot_pools" to "Ячейки", "short_rest" to "Короткий отдых", "long_rest" to "Долгий отдых",
    "states" to "Состояния", "used" to "Потрачено", "resources" to "Ресурсы", "slots" to "Ячейки",
    "armor" to "Класс доспеха", "ava" to "Портрет", "person_photos" to "Галерея", "person_appearance" to "Внешность",
    "skills" to "Навыки", "classes" to "Классы", "actions" to "Действия", "settings" to "Настройки",
    "base" to "Базовое значение", "bonuses" to "Бонусы", "max" to "Максимум", "hitDice" to "Кости хитов",
    "name" to "Имя", "notes" to "Заметки", "hp" to "Хиты", "current" to "Текущее значение",
    "ds_success" to "Успехи спасбросков от смерти", "ds_failure" to "Провалы спасбросков от смерти",
    "char_name" to "Имя", "identity" to "Личность", "handle" to "Псевдоним", "blood_pool" to "Запас крови",
    "abilities_class" to "Способности класса", "abilities_race" to "Способности расы", "stats" to "Характеристики",
    "temp" to "Временные хиты", "level" to "Уровень", "description" to "Описание",
    "amount" to "Количество", "inventory" to "Снаряжение", "money" to "Монеты",
    "personality" to "Личность", "background" to "Предыстория", "alignment" to "Мировоззрение",
    "value" to "Значение", "count" to "Количество", "speed" to "Скорость",
) + personalityLabels

internal fun JsonElement?.changeDescription(): String = when (this) {
    null -> "Отсутствует"
    JsonNull -> "Нет значения"
    is JsonPrimitive -> when {
        !isString && booleanOrNull == true -> "Да"
        !isString && booleanOrNull == false -> "Нет"
        else -> content.ifEmpty { "Пустая строка" }
    }
    is JsonArray -> "Записей в списке · $size"
    is JsonObject -> text("name").ifBlank { text("title") }.ifBlank { this["override"].objectValue().text("name") }
        .ifBlank { this["item_id"].referenceId()?.let { "Предмет №$it" }.orEmpty() }
        .ifBlank { this["effect_id"].referenceId()?.let { "Состояние №$it" }.orEmpty() }
        .ifBlank { "Составная запись" }
}

internal fun changePath(path: List<JsonElement>): String = path.mapNotNull { part ->
    when (part) {
        is JsonObject -> when (part.text("idField")) {
            "level" -> part.text("id") + " круг"
            "die", "key" -> part.text("id").take(40)
            "id", "item_id" -> "№" + part.text("id").take(20)
            else -> null
        }
        is JsonPrimitive -> part.content.takeUnless { it == "values" }?.let { captions[it] ?: it.replace('_',' ') }
        else -> null
    }
}.joinToString(" › ").ifBlank { "Лист персонажа" }

internal data class FieldChange(val title: String, val before: JsonElement?, val after: JsonElement?, val op: String)

internal fun changeFields(row: JsonObject): List<FieldChange> = buildList {
    // Inverses are independent diffs. The order can differ and some operations have no counterpart.
    val inverse = row["inverse"].arrayValue().filterIsInstance<JsonObject>().associateBy { it["path"].arrayValue() }
    for (patch in row["patches"].arrayValue().filterIsInstance<JsonObject>()) {
        val path = patch["path"].arrayValue()
        val previous = inverse[path]
        add(FieldChange(changePath(path), previous?.get("value"), patch["value"], patch.text("op")))
    }
    for (meta in row["metadata"].arrayValue().filterIsInstance<JsonObject>()) {
        if (meta.text("kind") == "metadata") {
            add(FieldChange(changePath(sheetPath(meta.text("field"))),meta["before"],meta["after"],"set"))
        }
        for (event in meta["events"].arrayValue().filterIsInstance<JsonObject>()) {
            val label = event.text("action")
            if (label.isNotBlank()) add(FieldChange("Хроника", null, JsonPrimitive(label), "event"))
        }
    }
}

internal fun historyValue(value: JsonElement?): String {
    val label = value.changeDescription()
    return if ('<' in label) plain(label).ifBlank { "Форматированный текст" } else label
}
