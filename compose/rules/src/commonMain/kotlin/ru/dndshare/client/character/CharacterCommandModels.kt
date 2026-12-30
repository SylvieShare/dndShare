package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun spellSlotOptions(
    sheet: CharacterSheet,
    spell: CatalogueItem,
    reference: JsonObject,
): List<JsonObject> {
    val base = spell.data["lvl"].number()
    if (reference["slotless"] == JsonPrimitive(true))
        return listOf(
            buildJsonObject {
                put("pool", "slotless")
                put("level", maxOf(base, reference["cast_level"].number(base)))
            }
        )
    if (base == 0)
        return listOf(
            buildJsonObject {
                put("pool", "cantrip")
                put("level", 0)
            }
        )
    return listOf("short_rest", "long_rest")
        .flatMap { pool ->
            sheet.values["spells"]
                .objectValue()["slot_pools"]
                .objectValue()[pool]
                .arrayValue()
                .mapNotNull { raw ->
                    val slot = raw.objectValue()
                    if (
                        slot["level"].number() < base ||
                            slot["used"].number() >= slot["total"].number()
                    )
                        null
                    else JsonObject(slot + ("pool" to JsonPrimitive(pool)))
                }
        }
        .sortedBy { it["level"].number() }
}

fun findSpellReference(sheet: CharacterSheet, key: String,
    grants: () -> List<JsonElement> = { sheet.values["spells"].objectValue()["grants"].arrayValue() },
): JsonObject? {
    val book = sheet.values["spells"].objectValue()
    for (tab in book["tabs"].arrayValue()) {
        for (row in tab.objectValue()["spells"].arrayValue()) {
            if (row.objectValue().text("key") == key) return row.objectValue()
        }
    }
    return grants().firstOrNull { it.objectValue().text("key") == key }?.objectValue()
}

fun spellCastingBlocked(
    sheet: CharacterSheet,
    items: Map<Long, CatalogueItem>,
    metadata: HandbookMetadata = HandbookMetadata(),
): Boolean {
    val derived = DndDerivedValues(sheet, items, metadata)
    if (
        derived.gear.worn(false)?.let { !armorProficient(it, derived) } == true ||
            sheet.sourceVersion != "2024" &&
                derived.gear.worn(true)?.let { !armorProficient(it, derived) } == true
    )
        return true
    return sheet.values["states"].arrayValue().any { raw ->
        val state = raw.objectValue()
        state["external_only"] != JsonPrimitive(true) &&
            items[state["effect_id"].referenceId()]
                ?.data
                ?.get("derived_effects")
                .arrayValue()
                .any { value ->
                    val rule = value.objectValue()
                    rule.text("kind") == "activity_block" &&
                        "spellcasting" in
                            rule["scopes"].arrayValue().map { it.jsonPrimitive.content }
                }
    }
}

fun spellCastIntent(
    sheet: CharacterSheet,
    input: JsonObject,
    items: Map<Long, CatalogueItem>,
    sessionUuid: String?,
    metadata: HandbookMetadata = HandbookMetadata(),
): JsonObject {
    val key = input.text("entryKey")
    val reference = findSpellReference(sheet, key) { sheet.availableGrants(items) } ?: error("Заклинания больше нет в книге.")
    val item =
        items[reference["id"].referenceId()]
            ?: error("Сначала загрузите заклинание из справочника.")
    require(!spellCastingBlocked(sheet, items, metadata)) {
        "Активный эффект или отсутствие владения доспехом запрещает сотворение заклинаний."
    }
    val base = item.data["lvl"].number()
    val level = input.text("castLevel").toIntOrNull() ?: base
    require(level in base..9) { "Выберите круг заклинания." }
    if (reference["slotless"] == JsonPrimitive(true))
        require(level == maxOf(base, reference["cast_level"].number(base))) { "Проверьте круг заклинания без ячейки." }
    val spend =
        input["spendSlot"] == JsonPrimitive(true) &&
            base > 0 &&
            reference["slotless"] != JsonPrimitive(true)
    val pool = input.text("pool").ifBlank { "long_rest" }
    require(pool in setOf("long_rest", "short_rest", "cantrip", "slotless"))
    if (spend)
        require(
            spellSlotOptions(sheet, item, reference).any {
                it.text("pool") == pool && it["level"].number() == level
            }
        ) {
            "Нет свободной ячейки выбранного круга."
        }
    val creating = input.text("creationKey").isNotBlank()
    val targets =
        if (creating) listOf("self")
        else input["targets"].arrayValue().map { it.jsonPrimitive.content }
    require(targets.all { it.isNotBlank() } && targets.distinct().size == targets.size) { "Проверьте список целей." }
    val dm = if (creating) 0 else input["dmCount"].number()
    require(dm in 0..50) { "Проверьте число целей мастера." }
    val count =
        if (input["createAll"] == JsonPrimitive(true)) 0
        else input.text("createdCount").toIntOrNull() ?: 0
    require(count in 0..999) { "Укажите от 1 до 999 предметов." }
    if (creating) {
        val creation =
            item.data["item_creation"]
                .arrayValue()
                .map { it.objectValue() }
                .firstOrNull { it.text("key") == input.text("creationKey") }
                ?: error("Вариант создания предметов больше недоступен.")
        val outputs = creation["outputs"].arrayValue()
        require(outputs.size in 1..20 && outputs.all { spellOutputLimit(it.objectValue(), base, level) > 0 }) {
            "Проверьте количество создаваемых предметов в справочнике."
        }
        require(item.data["concentration"] != JsonPrimitive(true)) { "Создание предметов несовместимо с концентрацией." }
        require(creation.text("condition").isBlank() || input["conditionsMet"] == JsonPrimitive(true)) {
            "Подтвердите выполнение условия создания."
        }
        if (input["createAll"] == JsonPrimitive(false))
            require(count > 0) { "Укажите количество создаваемых предметов." }
        if (count > 0) {
            require(
                creation["choose_count"] == JsonPrimitive(true) &&
                    creation["outputs"].arrayValue().size == 1
            ) {
                "У этого варианта нельзя изменить количество."
            }
            val maximum = spellOutputLimit(creation["outputs"].arrayValue().single().objectValue(), base, level)
            require(count <= maximum) { "Можно создать не больше $maximum." }
        }
    }
    val policy = spellTargetPolicy(item, level)
    val manual = targets.isEmpty() && dm == 0 && !creating
    val option = if (creating || manual) "" else policy.resolveOption(input)
    if (!creating) {
        require(count == 0) { "Сначала выберите вариант создания." }
        if (manual) require(!policy.applicable || input["manual"] == JsonPrimitive(true)) { "Выберите цель." }
        else {
            require(targets.size + dm <= policy.maximum) { "Выберите не больше ${policy.maximum} целей." }
            require(!policy.selfOnly || targets == listOf("self") && dm == 0) { "Это заклинание применяется только к себе." }
            require(!sessionUuid.isNullOrBlank() || targets == listOf("self") && dm == 0) { "Для других целей нужна сессия." }
        }
    }
    return buildJsonObject {
        put("manual", manual)
        put("spellId", item.id)
        put("entryKey", key)
        put("castLevel", level)
        put("pool", pool)
        put("spendSlot", spend)
        put("targets", JsonArray(targets.map(::JsonPrimitive)))
        put("dmCount", dm)
        put("optionKey", option)
        put("sessionUuid", sessionUuid.orEmpty())
        put("creationKey", input.text("creationKey"))
        put("createdCount", count)
    }
}

fun spellApplicationOptions(item: CatalogueItem): List<JsonObject> =
    item.data["status_effects"]
        .arrayValue()
        .map { it.objectValue() }
        .filter { it.text("apply_on") in setOf("", "any", "cast") }
