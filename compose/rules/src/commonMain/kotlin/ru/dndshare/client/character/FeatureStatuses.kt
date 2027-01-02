package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun statusEffectId(link: JsonObject): Long? =
    (link["effect_id"] ?: link["effectId"] ?: link["effect"] ?: link["id"]).referenceId()

fun statusEffectLinks(item: CatalogueItem): List<JsonObject> =
    item.data["status_effects"].arrayValue().mapNotNull { raw ->
        val row = raw.objectValue()
        val id = statusEffectId(row) ?: return@mapNotNull null
        JsonObject(
            row +
                mapOf(
                    "effect_id" to JsonPrimitive(id),
                    "key" to JsonPrimitive(row.text("key").ifBlank { id.toString() }),
                )
        )
    }

internal fun featureEntryKey(row: JsonObject) = row.text("uid").ifBlank { row.text("id") }

fun featureEntryKey(feature: OwnedFeature) = featureEntryKey(feature.entry)

fun featureEntryPath(sheet: CharacterSheet, feature: OwnedFeature): List<JsonElement> =
    if (feature.key == "magic_items")
        inventoryInstancePath(sheet, featureEntryKey(feature)) + sheetPath("params", "magic")
    else
        sheetPath("values", feature.key) +
            sheetSelector(
                if (feature.entry["uid"] != null) "uid" else "id",
                feature.entry["uid"] ?: feature.entry.getValue("id"),
            )

internal fun featureStatusSource(
    feature: OwnedFeature, kind: String, label: String, linkKey: String? = null,
) = buildJsonObject {
    put("kind", kind)
    put("item_id", feature.item.id)
    put("value_id", feature.key)
    put("entry_key", featureEntryKey(feature))
    if (linkKey != null) put("link_key", linkKey)
    put("label", label)
}

fun linkedStatusSource(feature: OwnedFeature, link: JsonObject) =
    featureStatusSource(feature, "ability", feature.item.name, link.text("key"))

/** Old effects can omit the section or UID. Keep them while a possible owner survives. */
internal fun statesAfterFeatureRemoval(
    values: Map<String, JsonElement>,
    section: FeatureSection,
    removed: List<JsonObject>,
    retained: List<JsonElement>,
): JsonArray? {
    val states = values["states"] as? JsonArray ?: return null
    if (removed.isEmpty()) return null
    val candidates = FeatureSection.entries.associateWith {
        if (it == section) retained else values[it.field].arrayValue()
    }
    val next = states.filterNot { raw ->
        val source = raw.objectValue()["source"].objectValue()
        val item = source["item_id"].referenceId()
        val entry = source.text("entry_key")
        val field = source.text("value_id")
        if (item == null || source.text("kind") !in setOf("ability", "feature_action") ||
            field.isNotEmpty() && field != section.field) return@filterNot false
        fun matches(row: JsonElement) = row.referenceId() == item &&
            (entry.isEmpty() || entry == featureEntryKey(row.objectValue()))
        removed.any(::matches) && candidates.none { (bucket, rows) ->
            (field.isEmpty() || field == bucket.field) && rows.any(::matches)
        }
    }
    return JsonArray(next).takeUnless { it == states }
}

fun linkedStatusActive(sheet: CharacterSheet, feature: OwnedFeature, link: JsonObject): Boolean {
    if (link.text("target") == "other") return false
    val wanted = linkedStatusSource(feature, link)
    return sheet.values["states"].arrayValue().any { raw ->
        val row = raw.objectValue()
        row["effect_id"].referenceId() == statusEffectId(link) &&
            listOf("kind", "item_id", "value_id", "entry_key", "link_key").all { key ->
                row["source"].objectValue().text(key) == wanted.text(key)
            }
    }
}

fun createStatusInstance(
    effect: CatalogueItem,
    source: JsonObject,
    params: JsonObject = JsonObject(emptyMap()),
    duration: JsonElement? = null,
    concentration: Boolean? = null,
): JsonObject = buildJsonObject {
    put("uid", kotlin.uuid.Uuid.random().toString())
    put("effect_id", effect.id)
    put("source", source)
    put(
        "params",
        JsonObject(
            buildMap {
                if (effect.data["level"].number() > 0)
                    put("level", JsonPrimitive(effect.data["level"].number()))
                putAll(params)
            }
        ),
    )
    put(
        "duration",
        JsonObject(
            mapOf("kind" to JsonPrimitive("manual")) +
                (duration ?: effect.data["duration"]).objectValue()
        ),
    )
    put("concentration", concentration ?: (effect.data["concentration"] == JsonPrimitive(true)))
}

fun addStatusInstance(
    previous: List<JsonElement>,
    effect: CatalogueItem,
    created: JsonObject,
): List<JsonElement> {
    var result = previous
    if (
        created["concentration"] == JsonPrimitive(true) ||
            effect.data["derived_effects"].arrayValue().any {
                val rule = it.objectValue()
                rule.text("kind") == "activity_block" &&
                    JsonPrimitive("concentration") in rule["scopes"].arrayValue()
            }
    )
        result = result.filterNot { it.objectValue()["concentration"] == JsonPrimitive(true) }
    if (
        effect.data.text("stacking") != "multiple" &&
            result.any { it.objectValue()["effect_id"].referenceId() == effect.id }
    )
        return result
    return result + created
}

internal fun removedStatusInstances(previous: List<JsonElement>, next: List<JsonElement>): List<JsonObject> {
    val active = next.map { it.objectValue() }
    val keys = active.map { it.text("uid") }.filter { it.isNotBlank() }.toSet()
    // Imported copies have no UID. Count identical rows so removing one copy still ends it.
    val imported = active.filter { it.text("uid").isBlank() }.groupingBy { it }.eachCount().toMutableMap()
    return previous.map { it.objectValue() }.filter { row ->
        val uid = row.text("uid")
        if (uid.isNotBlank()) uid !in keys else {
            val remaining = imported[row] ?: 0
            if (remaining > 0) imported[row] = remaining - 1
            remaining == 0
        }
    }
}

fun withStatusEndEffects(
    previous: List<JsonElement>,
    next: List<JsonElement>,
    items: Map<Long, CatalogueItem>,
): List<JsonElement> {
    // A separate effect can temporarily hide the owner's concentration.
    // Once its replacement is removed the retained instance becomes active.
    val active=next.mapNotNull { it as? JsonObject }.filterNot { it["external_only"]==JsonPrimitive(true) }
        .mapNotNull { it["effect_id"].referenceId() }.toSet()
    var result=next.map { raw ->
        val row=raw.objectValue()
        if (row["external_only"]==JsonPrimitive(true) && row["effect_id"].referenceId() !in active)
            JsonObject(row-"external_only") else raw
    }
    for (row in removedStatusInstances(previous, next)) {
        val source = items[row["effect_id"].referenceId()] ?: continue
        val effect = items[source.data["on_end_effect"].referenceId()] ?: continue
        result =
            addStatusInstance(
                result,
                effect,
                createStatusInstance(
                    effect,
                    buildJsonObject {
                        put("kind", "effect")
                        put("item_id", source.id)
                        put("label", source.name)
                    },
                ),
            )
    }
    return result
}

fun toggleLinkedStatus(
    sheet: CharacterSheet,
    feature: OwnedFeature,
    link: JsonObject,
    items: Map<Long, CatalogueItem>,
    removeAll: Boolean = false,
): SheetPatch {
    require(link.text("target") != "other") { "Эффект применяется к другому персонажу." }
    val effect = items[statusEffectId(link)] ?: error("Дождитесь загрузки эффекта из справочника.")
    val before = sheet.values["states"].arrayValue()
    val source = linkedStatusSource(feature, link)
    val existing = before.filter { raw ->
        val row = raw.objectValue()
        row["effect_id"].referenceId() == effect.id &&
            (removeAll ||
                listOf("kind", "item_id", "value_id", "entry_key", "link_key").all {
                    row["source"].objectValue().text(it) == source.text(it)
                })
    }
    val next =
        if (existing.isNotEmpty()) before - existing.toSet()
        else {
            val params = link["params"].objectValue().toMutableMap()
            for (raw in link["parameter_bindings"].arrayValue()) {
                val binding = raw.objectValue()
                val key = binding.text("key")
                if (key.isBlank()) continue
                if (binding.text("source") == "scaling_value") {
                    val scale =
                        feature.item.data["scaling"]
                            .arrayValue()
                            .map { it.objectValue() }
                            .filter { it["level"].number() <= ownerLevel(feature.item.data, sheet) }
                            .maxByOrNull { it["level"].number() }
                    val value =
                        Regex("[+\\-]?[0-9]+(?:\\.[0-9]+)?")
                            .find(scale?.text("value").orEmpty().replace(',', '.'))
                            ?.value
                            ?.toDoubleOrNull() ?: 0.0
                    params[key] =
                        if (value == value.toLong().toDouble()) JsonPrimitive(value.toLong())
                        else JsonPrimitive(value)
                } else binding["value"]?.let { params[key] = it }
            }
            addStatusInstance(
                before,
                effect,
                createStatusInstance(
                    effect,
                    source,
                    JsonObject(params),
                    link["duration"],
                    (link["concentration"] as? JsonPrimitive)?.booleanOrNull,
                ),
            )
        }
    return SheetPatch(
        path = sheetPath("values", "states"),
        value = JsonArray(withStatusEndEffects(before, next, items)),
    )
}
