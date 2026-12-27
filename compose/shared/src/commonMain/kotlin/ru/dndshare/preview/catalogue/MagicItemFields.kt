package ru.dndshare.preview.catalogue

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

private val primary = listOf("desc","type","rarity","attunement","attunement_requirement","activation")
private val sections = listOf(
    "Цена, вес и использование" to listOf("cost","weight","consumable","recharge_note","available_in_starting_shop","treasure"),
    "Хранение и содержимое" to listOf("is_container","contents","equipment_category","measurement","unit_cost_copper","unit_weight"),
    "Оружейная основа" to listOf("weapon"),
    "Доспех или щит" to listOf("armor_base"),
    "Заряды и применение" to (stockFields.toList()+listOf("use_resources","last_charge","confirmed_uses","usable")),
    "Развитие и требования" to listOf("level","level_source","level_class_id","scaling","display_scaling","prereq","usage","choices"),
    "Свойства оружия" to listOf("weapon_damage","critical_damage","weapon_uses","weapon_bonus_transfer","selected_target","weapon_notes"),
    "Действия и эффекты" to listOf("feature_actions","status_effects","passive_effects","sheet_widgets","granted_spells"),
    "Показатели и броски" to listOf("defenses","choice_defenses","hp_bonuses","derived_effects","roll_triggers","roll_adjustments"),
)

internal fun magicSections(schema:List<JsonObject>):List<Pair<String,List<JsonObject>>> = buildList {
    val remaining=schema.associateBy { it.text("key") }.toMutableMap()
    for ((label,keys) in listOf("" to primary)+sections) {
        val fields=keys.mapNotNull { remaining.remove(it) }
        if (fields.isNotEmpty()) add(label to fields)
    }
    if (remaining.isNotEmpty()) add("Другие свойства" to remaining.values.toList())
}

@Composable
internal fun MagicItemFields(scope:FormScope,schema:List<JsonObject>,data:JsonObject,branch:EntryBranch,change:(JsonObject)->Unit) {
    val groups=remember(schema) { magicSections(schema) }
    for ((label,fields) in groups) key(label) {
        val id="section/$label"
        val count=fields.count { data[it.text("key")]?.let { v -> v!=JsonNull && v!=JsonArray(emptyList()) && v!=JsonObject(emptyMap()) }==true }
        val single=label.isEmpty() || fields.size==1 || groups.size==2 && groups.first().first.isEmpty()
        val open=single || (branch.expanded[id] ?: (count>0))
        if (!single) ShareValueRow(label,if (open) "Свернуть" else "Открыть",filled=true,onClick={branch.expanded[id]=!open})
        if (open) EntryFields(scope,fields,data,0,branch,change=change)
    }
}
