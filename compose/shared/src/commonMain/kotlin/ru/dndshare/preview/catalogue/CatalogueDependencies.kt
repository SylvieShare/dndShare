package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

private val timed = setOf("rounds","minutes","hours","days")
private val growth = setOf("slot","cantrip")
private val saves = setOf("damage.save_effect","damage.save_condition","damage.save_dc",
    "rolls.save_effect","rolls.save_condition","rolls.save_dc")
private val replacements = mapOf("item_choices.replace_tool_prof_id" to "grants_tool_proficiency",
    "item_choices.replace_tool_item_id" to "grants_tool_item","item_choices.replace_equipment_item_id" to "grants_equipment_item")

private fun JsonObject.enabled(key:String) = text(key) in setOf("true","1")

internal fun editorField(field:JsonObject,type:Long,path:String):JsonObject {
    if (type != 5L || field["options"].arrayValue().isNotEmpty()) return field
    val options = when(path) {
        "damage.scaling","heal.scaling" -> mapOf("slot" to "За круг ячейки","cantrip" to "За уровень персонажа")
        "damage.save_ability","rolls.save_ability" -> mapOf("str" to "Сила","dex" to "Ловкость","con" to "Телосложение",
            "int" to "Интеллект","wis" to "Мудрость","cha" to "Харизма")
        "damage.save_effect","rolls.save_effect" -> mapOf("half" to "Половина урона","negate" to "Без урона")
        else -> return field
    }
    return JsonObject(field + mapOf("type" to JsonPrimitive("select"), "options" to JsonArray(options.map { (id,title) ->
        buildJsonObject { put("value",id);put("label",title) }
    })))
}

internal fun JsonObject.shownInEditor(row:JsonObject,type:Long,path:String,root:JsonObject):Boolean {
    if (!choiceVisible(path,row) || !combatVisible(path,row)) return false
    if (!isVisible(row) && !(path=="choices.options" && row.text("source").isBlank())) return false
    if (path == "level_class_id") return row.text("level_source") == "class"
    if (path.startsWith("derived_effects.")) return derivedVisible(path.substringAfter('.'),row,root,type)
    when (path) {
        "weapon_uses.range_ft" -> return row.text("attack_mode")!="melee" || row.objectRows("steps").any { it["area"] is JsonObject }
        "weapon_uses.resource_key" -> return row["resource_cost"].number()>0
        "weapon_uses.steps.save","weapon_uses.steps.area" -> return row.text("kind")=="damage"
        "weapon_uses.steps.area.shape" -> return false
        "feature_actions.time" -> return row.text("action_type") == "timed"
        "feature_actions.time.value" -> return row.text("kind") in timed
        "feature_actions.time.text" -> return row.text("kind") == "custom"
        "feature_actions.suggest_action_codes" -> return row["suggest_action_codes"].arrayValue().isNotEmpty()
        "feature_actions.resource_item_id","feature_actions.resource_pool_key","feature_actions.resource_key" -> return false
        "feature_actions.resource_cost" -> return row.spend() != Spend.None
        "feature_actions.status_effect_code","feature_actions.target_parameter" -> return row.text("target_kind") == "weapon"
    }
    val kind = row.text("kind")
    if (type == 5L) when (path) {
        "rolls.type_choices" -> return kind == "damage"
        "range.distance","range.unit" -> return kind == "ranged"
        "range.size","range.area_unit" -> return kind != "custom" && row.text("shape").isNotBlank()
        "range.text" -> return kind == "custom"
        "range.shape" -> return kind.isNotBlank() && kind != "custom"
        "damage.addon","damage.addon_instances","heal.addon","heal.addon_instances" -> return row.text("scaling") in growth
        in saves -> return row.text("save_ability").isNotBlank()
    }
    if (type == 11L) replacements[path]?.let { return row.enabled(it) }
    if (type == 13L) when (path) {
        "movement","capacity","propulsion" -> return root.text("category") != "tack"
        "vehicle_stats" -> return root.text("category") !in setOf("mount","tack")
        "capacity.carrying_lb" -> return root.text("category") == "mount" || row["carrying_lb"] != null
        "capacity.crew","capacity.passengers","capacity.cargo_lb","capacity.cargo_tons" -> return root.text("category") != "mount"
        "rider_stability_advantage","for_exotic_mount" -> return root.text("category") == "tack"
    }
    return when {
        path == "item_creation.outputs.scaling_step" -> (row.text("per_slot").toIntOrNull() ?: 0) > 0
        path == "usable.spell_effect_key" -> (row["spell"].referenceId() ?: 0L) > 0
        path.endsWith("duration.value") -> kind in timed && row.text("formula").isBlank()
        path.endsWith("duration.formula") -> kind in timed
        path.endsWith("duration.text") -> kind == "custom"
        path == "weapon.allowed_base_item_ids" || path == "armor_base.allowed_base_item_ids" -> (row["base_item_id"].referenceId() ?: 0L) <= 0
        path == "armor.ac" || path == "armor.use_dex" -> !row.enabled("shield")
        path == "armor.shield_bonus" -> row.enabled("shield")
        path == "armor.dex_cap" -> !row.enabled("shield") && row.enabled("use_dex")
        path == "armor.shield" && type == 12L && root.text("category").isNotBlank() ->
            row.enabled("shield") != (root.text("category") == "shield")
        path == "spellcasting.level_up_choices" -> row.text("selection_mode") == "spellbook"
        path == "spellcasting.prepares" -> row.text("selection_mode") in setOf("","spellbook")
        path == "spellcasting.progression" -> type != 9L
        else -> true
    }
}

/** Only an explicit edit can clear dependent values. Preserve all unrelated extension fields. */
internal fun changedField(row:JsonObject,type:Long,path:String,value:JsonElement?):JsonObject {
    val key = path.substringAfterLast('.')
    if (row[key] == value) return row
    val next = row.toMutableMap()
    if (value == null) next.remove(key) else next[key] = value
    val text = (value as? JsonPrimitive)?.contentOrNull.orEmpty()
    combatChange(path,text,next)
    choiceChange(path,value,next)
    fun clear(vararg fields:String) { fields.forEach { next.remove(it) } }
    when {
        path=="weapon_uses.steps.kind" && text!="damage" -> clear("save","area")
        path.startsWith("derived_effects.") -> derivedChange(row,type,key,next)
        path == "level_source" -> {
            if (text == "class") {
                val id = row["class_ids"].arrayValue().firstOrNull().referenceId()
                if (id != null && id > 0) next["level_class_id"] = JsonPrimitive(id)
            } else clear("level_class_id")
        }
        path == "usable.spell" && row[key].referenceId() != value.referenceId() -> clear("spell_effect_key")
        path.endsWith("status_effects.effect") && row[key].referenceId() != value.referenceId() -> clear("parameter_bindings")
        path == "feature_actions.action_type" && text != "timed" -> clear("time")
        path == "feature_actions.time.kind" -> {
            if (text !in timed) clear("value")
            if (text != "custom") clear("text")
        }
        path == "feature_actions.target_kind" && text != "weapon" -> clear("status_effect_code","target_parameter")
        type == 5L && path == "range.kind" -> {
            if (text != "ranged") clear("distance","unit")
            if (text != "custom") clear("text") else clear("shape","size","area_unit")
        }
        type == 5L && path == "range.shape" && text.isBlank() -> clear("size","area_unit")
        path == "attunement" && text != "required" -> clear("attunement_requirement")
        path == "armor.shield" -> if (text == "true") clear("ac","use_dex","dex_cap") else clear("shield_bonus")
        path == "armor.use_dex" && text != "true" -> clear("dex_cap")
        path.endsWith("duration.kind") -> {
            if (text !in timed) clear("value","formula")
            if (text != "custom") clear("text")
        }
        path in setOf("damage.save_ability","rolls.save_ability") && text.isBlank() -> clear("save_effect","save_condition","save_dc")
        path in setOf("damage.scaling","heal.scaling") && text !in growth -> clear("addon","addon_instances")
        path == "spellcasting.selection_mode" -> {
            next["prepares"] = JsonPrimitive(text != "known")
            if (text != "spellbook") clear("level_up_choices")
        }
        path == "caster_progression" && row["spellcasting"] is JsonObject ->
            next["spellcasting"] = JsonObject(row["spellcasting"].objectValue() - "progression")
        type == 12L && path == "category" -> {
            val armor = row["armor"].objectValue().toMutableMap()
            armor["shield"] = JsonPrimitive(text == "shield")
            if (text == "shield") {
                if (armor["shield_bonus"] == null || armor["shield_bonus"] == JsonNull) armor["shield_bonus"] = JsonPrimitive(2)
                armor.keys.removeAll(setOf("ac","use_dex","dex_cap"))
            } else {
                armor.remove("shield_bonus")
                armor["use_dex"] = JsonPrimitive(text != "heavy")
                if (text == "medium") armor["dex_cap"] = JsonPrimitive(2) else armor.remove("dex_cap")
            }
            next["armor"] = JsonObject(armor)
        }
    }
    return JsonObject(next)
}
