package ru.dndshare.preview.characters

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal val LocalCombat = staticCompositionLocalOf<CombatActions> { error("Нет листа персонажа") }
internal val LocalCombatSession = compositionLocalOf { false }

internal fun String.actionLabel() = when (this) {
    "action" -> "Действие"
    "bonus_action" -> "Бонусное действие"
    "reaction" -> "Реакция"
    "free" -> "Свободное действие"
    "timed" -> "Требует времени"
    else -> "Особое действие"
}

internal data class CombatSpell(val ref: JsonObject, val tab: JsonObject?, val item: CatalogueItem) {
    val type = when (val kind = item.data["time"].objectValue().text("kind")) {
        in featureActionTypes -> kind
        "" -> "action"
        else -> "timed"
    }
    val source = ref["source"].objectValue()
    val unprepared = tab?.text("mode") in setOf("prepared", "spellbook") &&
        item.data["lvl"].number() > 0 && ref["prepared"] != JsonPrimitive(true)

    fun detail(sheet: CharacterSheet, blocked: Boolean, label: String, hasCharge: Boolean): String {
        val level = ref["cast_level"].number(item.data["lvl"].number())
        val slots = spellSlotOptions(sheet, item, ref)
        val state = when {
            blocked -> "Сотворение заблокировано"
            unprepared -> "Не подготовлено"
            hasCharge -> ""
            ref["slotless"] == JsonPrimitive(true) -> "Без ячейки"
            level == 0 -> "Заговор"
            slots.isEmpty() -> "Нет ячеек"
            else -> "Ячейки · " + slots.sumOf { it["total"].number() - it["used"].number() }
        }
        return listOf(label.ifBlank { tab?.text("name").orEmpty() },
            if (level > 0) "$level круг" else "", state).filter(String::isNotBlank).joinToString(" · ")
    }
}

internal class CombatActions(private val derived: DndDerivedValues) {
    private val sheet = derived.sheet
    val weaponEntries by lazy { sheet.values["weapon"].arrayValue().filterIsInstance<JsonObject>() }
    val weaponViews by lazy {
        weaponReadouts(sheet,weaponEntries,derived.items,derived.metadata)
    }
    val activeWeapons by lazy {
        weaponEntries.filter { it.text("uid").isNotBlank() && it.activeUnit() }
            .mapNotNull { weaponViews[it] }
    }
    val weaponResources by lazy {
        resourceControls(sheet,derived.items).filter { it.owner?.valueId=="magic_items" }
            .groupBy { it.owner?.entryKey }
    }
    val resources by lazy { resourceList(sheet, derived.items, derived.metrics.rest.pools) }
    val widgets by lazy { featureWidgets(sheet, derived.items, resources.all) }
    fun togglesFor(feature: OwnedFeature) = widgets.filter {
        it.kind == "toggle" && it.feature.key == feature.key && featureEntryKey(it.feature) == featureEntryKey(feature)
    }
    val actions by lazy { featureActions(sheet, derived.items, resources.all) }
    val manual by lazy { actions.filter { it.manualIndex != null } }
    private val owned by lazy {
        actions.filter { it.feature != null }.groupBy {
            val feature = requireNotNull(it.feature)
            feature.key to featureEntryKey(feature)
        }
    }
    fun actionsFor(field: String, key: String) = owned[field to key].orEmpty()

    val blocked by lazy { spellCastingBlocked(sheet, derived.items, derived.metadata) }
    val spells: List<CombatSpell> by lazy {
        val book = sheet.values["spells"].objectValue()
        buildList<CombatSpell> {
            fun spell(raw: JsonElement, tab: JsonObject?) {
                val ref = raw.objectValue()
                val item = derived.items[ref.referenceId()] ?: return
                add(CombatSpell(ref, tab, item))
            }
            for (raw in book["tabs"].arrayValue()) {
                val tab = raw.objectValue()
                for (ref in tab["spells"].arrayValue()) spell(ref, tab)
            }
            for (ref in derived.spellGrants) spell(ref, null)
        }.distinctBy { it.ref.text("key").ifBlank { it.ref.toString() } }
    }
    private val grantsByKey by lazy {
        spells.filter { it.tab == null }.associateBy { it.ref.text("key") }
    }
    fun grant(key: String) = grantsByKey[key]

    private val instanceNames by lazy {
        val owners = derived.spellGrants.map { it["source"].objectValue() }
            .filter { it.text("kind") == "magic_item" }.map { it.text("entry_key") }.toSet()
        val entries = inventoryInstances(sheet).map { it.first }.filter { it.text("uid") in owners }
        buildMap {
            for ((name, copies) in entries.groupBy { inventoryName(it, derived.items) }) {
                copies.forEachIndexed { index, entry ->
                    put(entry.text("uid"), if (copies.size == 1) name else "$name №${index + 1}")
                }
            }
        }
    }

    fun sourceLabel(spell: CombatSpell): String {
        val source = spell.source
        if (source.text("kind") == "magic_item")
            instanceNames[source.text("entry_key")]?.let { return it }
        return source.text("label")
    }

    fun chargeLabel(charge: SpellCharge): String =
        "${charge.resource.value} / ${charge.resource.total} · расход ${charge.cost}"

    fun sourceAction(spell: CombatSpell): FeatureAction? {
        val owner = spell.source["item_id"].referenceId() ?: return null
        val uid = spell.source.text("entry_key")
        return actions.singleOrNull { action ->
            val feature = action.feature ?: return@singleOrNull false
            action.definition["menu_effects"].arrayValue().isEmpty() && action.definition.text("target_kind").isBlank() &&
                feature.item.id == owner && (uid.isBlank() || featureEntryKey(feature) == uid) &&
                action.title.equals(spell.item.name, ignoreCase = true)
        }
    }

    fun charge(spell: CombatSpell) =
        spellCharge(spell.ref,spell.item.name,sourceAction(spell),resources.all)

    fun grants(item: CatalogueItem, key: String) = spells.filter {
        it.tab == null && it.source["item_id"].referenceId() == item.id &&
            it.source.text("entry_key").let { uid -> uid.isBlank() || uid == key }
    }
}
