package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.itemChoices
import ru.dndshare.client.model.*

// Only the generated, undecorated row from the old wizard is redundant.
// Preserve custom records, unknown sources and incomplete offline snapshots.
private fun JsonObject.isWizardFeatGrant(items: Map<Long, CatalogueItem>): Boolean {
    val source = this["source"].objectValue()
    if (source.text("kind") != "feat" || keys.any { it !in setOf("id", "key", "source") } ||
        source.keys.any { it !in setOf("kind", "item_id", "label") }) return false
    val owner = items[source["item_id"].referenceId()] ?: return false
    val spell = this["id"].referenceId() ?: return false
    return owner.typeId == 7L && text("key") == "feat:${owner.id}:spell:$spell" &&
        itemChoices(owner).any { it["grant_spells"] == JsonPrimitive(true) }
}

/** Rebuild only grants whose complete ability owners are cached. Other grants remain untouched. */
fun syncAbilitySpellGrants(
    sheet: CharacterSheet,
    items: Map<Long, CatalogueItem>,
    grants: List<JsonElement>,
): JsonArray {
    val features = ownedFeatures(sheet, items)
    val canRebuildFeatGrants = sheet.values["lvl"].objectValue()["level"].number() > 0
    val retained =
        grants
            .filter { raw ->
                val source = raw.objectValue()["source"].objectValue()
                if (source.text("kind") in setOf("ability", "magic_item"))
                    source["item_id"].referenceId() !in items
                else !(canRebuildFeatGrants && raw.objectValue().isWizardFeatGrant(items))
            }
            .toMutableList()
    val previous = grants.filterIsInstance<JsonObject>().associateBy { it.text("key") }
    val desired = generatedGrants(sheet, features).map { row ->
        val tab = previous[row.text("key")]?.get("tab_key")
        if (tab == null) row else JsonObject(row + ("tab_key" to tab))
    }
    return JsonArray(retained + desired)
}

internal fun generatedGrants(sheet: CharacterSheet, features: List<OwnedFeature>): List<JsonObject> {
    val entries =
        listOf("abilities_race", "abilities_class", "abilities_story", "abilities_feats")
            .flatMap { sheet.values[it].arrayValue() }
            .map { it.objectValue() }
    val desired = mutableListOf<JsonObject>()
    val seenItemOwners = mutableSetOf<Long>()
    for (feature in features) {
        val item = feature.item
        val instanceKey = when (item.typeId) {
            19L -> feature.instance.text("uid")
            7L -> feature.entry.text("uid")
            else -> ""
        }
        if (instanceKey.isBlank() && !seenItemOwners.add(item.id)) continue
        if (item.typeId == 19L && !magicActive(item, feature.instance, feature.equipped, sheet))
            continue
        val entry = feature.entry
        if (entry["requirements_met"] == JsonPrimitive(false)) continue
        val level = ownerLevel(item.data, sheet)
        val choices = itemChoices(item)
        fun choiceAbility(key: String): Int? {
            val selected =
                entry["choices"]
                    .objectValue()[key]
                    .arrayValue()
                    .firstOrNull()
                    ?.jsonPrimitive
                    ?.content ?: return null
            return choices
                .firstOrNull { it.text("key") == key }
                ?.get("options")
                .arrayValue()
                .map { it.objectValue() }
                .firstOrNull { it.text("value").ifBlank { it.text("label") } == selected }
                ?.get("casting_ability")
                ?.number()
        }
        val rules =
            item.data["granted_spells"].arrayValue().map { it.objectValue() }.toMutableList()
        for (choice in choices.filter { it["grant_spells"] == JsonPrimitive(true) }) {
            for (id in entry["choices"].objectValue()[choice.text("key")].arrayValue()) rules.add(
                JsonObject(
                    choice +
                        mapOf(
                            "spell" to id,
                            "ability" to
                                (choice["casting_ability"]
                                    ?: choiceAbility(choice.text("casting_ability_choice_key"))
                                        ?.let(::JsonPrimitive)
                                    ?: JsonNull),
                        )
                )
            )
        }
        for (rule in rules) {
            val id = rule["spell"].referenceId() ?: continue
            if (level < rule["level"].number(item.data["level"].number(1))) continue
            val owner = rule["ability_choice_source"].referenceId() ?: item.id
            val selected =
                if (owner == item.id) entry
                else entries.firstOrNull { it.referenceId() == owner }.objectValue()
            val ability =
                rule["ability"].referenceId()?.toInt()
                    ?: selected["choices"]
                        .objectValue()[rule.text("ability_choice_key")]
                        .arrayValue()
                        .firstOrNull()
                        ?.referenceId()
                        ?.toInt()
            val magic = item.typeId == 19L
            val kind = if (magic) "magic_item" else "ability"
            val uid = instanceKey
            val key = "$kind:${item.id}${if(uid.isNotBlank())":$uid" else ""}:spell:$id"
            val source = buildJsonObject {
                put("kind", kind)
                put("item_id", item.id)
                put("label", item.name)
                if (uid.isNotBlank()) put("entry_key", uid)
                ability?.takeIf { it in 1..6 }?.let { put("casting_ability", it) }
                rule["cast_level"]?.takeUnless { it == JsonNull }?.let { put("cast_level", it) }
            }
            desired.add(
                buildJsonObject {
                    put("key", key)
                    put("id", id)
                    put("source", source)
                    ability?.takeIf { it in 1..6 }?.let { put("casting_ability", it) }
                    rule["cast_level"]?.takeUnless { it == JsonNull }?.let { put("cast_level", it) }
                    if (rule["slotless"] == JsonPrimitive(true)) put("slotless", true)
                    if (rule["counts_as_known"] == JsonPrimitive(true)) put("counts_as_known", true)
                }
            )
        }
    }
    return desired.distinctBy { it.text("key") }.sortedBy { it.text("key") }
}

fun featureOwnerIds(sheet: CharacterSheet): Set<Long> = buildSet {
    for (key in listOf("abilities_race", "abilities_class", "abilities_story", "abilities_feats")) {
        sheet.values[key].arrayValue().mapNotNullTo(this) { it.referenceId() }
    }
    inventoryInstances(sheet).mapNotNullTo(this) {
        it.first.inventoryReference()
    }
}

fun abilitySpellGrantPatches(
    sheet: CharacterSheet,
    items: Map<Long, CatalogueItem>,
): List<SheetPatch> {
    if (sheet.templateName != "DND5") return emptyList()
    val book = sheet.values["spells"].objectValue()
    val grants = book["grants"].arrayValue()
    return grantPatches(book, grants, syncAbilitySpellGrants(sheet, items, grants))
}

internal fun grantPatches(book: JsonObject, grants: List<JsonElement>, next: JsonArray): List<SheetPatch> {
    if (next == JsonArray(grants)) return emptyList()
    val source =
        if (book.isNotEmpty()) book
        else
            buildJsonObject {
                put("schema_version", 2)
                put("tabs", JsonArray(emptyList()))
                put(
                    "slot_pools",
                    buildJsonObject {
                        put("long_rest", JsonArray(emptyList()))
                        put("short_rest", JsonArray(emptyList()))
                    },
                )
            }
    return listOf(
        SheetPatch(
            path = sheetPath("values", "spells"),
            value = JsonObject(source + ("grants" to next)),
        )
    )
}
