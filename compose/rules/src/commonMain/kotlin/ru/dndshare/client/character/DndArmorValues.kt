package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

data class ArmorReadout(
    val total: Int,
    val body: CatalogueItem?,
    val shield: CatalogueItem?,
    val speedPenalty: Int,
    val baseName: String,
    val baseValue: Int,
    val shieldValue: Int,
    val features: List<Pair<String, Int>>,
    val minimum: Int,
    val speedSources: List<RollSource>,
)

internal fun OwnedDerivedRule.metricSource(mechanic:String) =
    RollSource(sourceLabel.ifBlank { sourceItem?.name ?: "Эффект" }, mechanic, sourceItem)

internal data class ArmorOption(val item:CatalogueItem,val rule:JsonObject,val shield:Boolean,val bonus:Int)

/** Map projection-local indices back to catalogue items only in the same revision. */
internal class ArmorSources(private val derived:DndDerivedValues) {
    private val sheet=derived.sheet
    private val options=inventoryInstances(sheet).filter { it.second }.mapNotNull { (entry,_) ->
        if (!entry.hasPhysicalUnit()) return@mapNotNull null
        val original=derived.items[entry.inventoryReference()] ?: return@mapNotNull null
        val item=resolveArmor(original,entry,derived) ?: return@mapNotNull null
        val rule=item.data["armor"] as? JsonObject ?: return@mapNotNull null
        if (item.typeId !in listOf(12L,19L)) return@mapNotNull null
        val shield=rule["shield"]==JsonPrimitive(true) || item.data.text("category")=="shield"
        ArmorOption(item,rule,shield,entry["params"].objectValue()["magic_bonus"].number())
    }
    private val deferred=RuleContext(deferEquipment=true)
    private val formulas=derived.rules("armor_formula",deferred)
    private val features=listOf("armor_bonus","armor_minimum","speed_bonus","speed_multiplier")
        .flatMap { derived.rules(it,deferred.copy(kind=if(it.startsWith("speed")) "speed" else "")) }

    // Some eligibility checks, e.g. before a cast, do not request the numeric AC.
    fun worn(shield:Boolean):CatalogueItem? {
        val defense=derived.calculated?.metrics?.defense
        return if (defense==null) options.firstOrNull { it.shield==shield }?.item
        else options.getOrNull(if (shield) defense.shield else defense.body)?.item
    }

    fun input()=buildJsonObject {
        put("items",buildJsonArray {
            for ((item,rule,shield,bonus) in options) add(buildJsonObject {
                put("shield",shield)
                put("trained",armorProficient(item,derived))
                put("heavy",item.data.text("category")=="heavy")
                put("strength",item.data["strength_required"].number())
                put("useDex",rule["use_dex"]!=JsonPrimitive(false))
                rule["dex_cap"]?.takeUnless { it==JsonNull }?.let { put("cap",it.number()) }
                put("base",bonus+if(shield) rule["shield_bonus"].number(2) else rule["ac"].number(10))
            })
        })
        put("formulas",buildJsonArray {
            // A stat block already includes Dexterity. Keep bonuses and minimums in the Go projection.
            val fixed=derived.npcArmorBase
            if (fixed!=null) add(buildJsonObject { put("base",fixed) })
            else for (source in formulas) add(buildJsonObject {
                put("base",source.rule["base"].number(10))
                put("allowShield",source.rule["allow_shield"]!=JsonPrimitive(false))
                put("abilities",JsonArray(source.rule["ability_ids"].arrayValue().mapNotNull {
                    it.referenceId()?.let(::JsonPrimitive)
                }))
            })
        })
        put("features",buildJsonArray {
            for (source in features) {
                val rule=source.rule
                add(buildJsonObject {
                    put("kind",rule.text("kind"))
                    put("group",rule.text("group"))
                    val value=(rule["value"] as? JsonPrimitive)?.doubleOrNull
                    put("value",value?.takeIf { it.isFinite() } ?: 0.0)
                    put("armor",rule["requires_armor"]==JsonPrimitive(true))
                    put("noArmor",rule["requires_no_armor"]==JsonPrimitive(true))
                    put("noHeavy",rule["forbid_heavy_armor"]==JsonPrimitive(true))
                    put("noShield",rule["allow_shield"]==JsonPrimitive(false))
                })
            }
        })
        val ancestry=listOf("race","subrace").joinToString(" ") { sheet.values[it].objectValue().label() }.lowercase()
        put("ignoreStrength",sheet.sourceVersion!="2024" && ("дварф" in ancestry || "dwarf" in ancestry))
        put("manual",armorManualBonus(sheet.values["armor"].objectValue()["bonuses"]))
    }

    private fun speedSources(out:DefenseValue, body:CatalogueItem?) = buildList {
        val movement = out.movement
        if (out.penalty > 0) {
            val strength = body?.data?.get("strength_required").number()
            val name = body?.name ?: "Доспех"
            val label = if (strength > 0) "$name · требуется Сила $strength" else name
            add(RollSource(label, "−${out.penalty} фт", body))
        }
        if (movement.exhaustionPenalty > 0)
            add(RollSource("Истощение", "−${movement.exhaustionPenalty} фт"))
        for (index in movement.bonuses) {
            val source = features.getOrNull(index) ?: continue
            val value = (source.rule["value"] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: continue
            add(source.metricSource("${signed(value)} фт"))
        }
        features.getOrNull(movement.multiplierIndex)?.let { source ->
            val multiplier = source.rule.text("value").removeSuffix(".0").replace('.', ',')
            add(source.metricSource("×$multiplier"))
        }
    }

    fun describe(out:DefenseValue) =
        armorDetails(derived,out,options,formulas.getOrNull(out.formula)?.rule)

    fun read(out:DefenseValue):ArmorReadout {
        val body=options.getOrNull(out.body)?.item
        val shield=options.getOrNull(out.shield)?.item
        val name=if (derived.npcArmorBase!=null) "КД существа" else body?.name ?: formulas.getOrNull(out.formula)?.sourceLabel ?: "Без доспеха"
        return ArmorReadout(out.total,body,shield,out.penalty,name,out.base,out.shieldBonus,
            out.bonuses.map { features[it].let { source -> source.sourceLabel to source.rule["value"].number() } },out.minimum,speedSources(out,body))
    }
}
internal fun armorProficient(item: CatalogueItem, derived: DndDerivedValues): Boolean {
    val required =
        item.data["required_armor_proficiency"]?.takeUnless { it == JsonNull } ?: return true
    val requiredId = required.jsonPrimitive.content
    if (requiredId in derived.grantedTargets("armor_proficiency")) return true
    val owned =
        derived.sheet.values["proficiencies"].objectValue()["Доспехи"].arrayValue()
            .mapNotNull(::proficiencyLabel).map { it.trim().lowercase() }
    return derived.metadata.suggests["3"].orEmpty().any {
        it.id.toString() == requiredId && it.value.trim().lowercase() in owned
    }
}

private fun resolveArmor(
    item: CatalogueItem,
    entry: JsonObject,
    derived: DndDerivedValues,
): CatalogueItem? {
    if (item.typeId != 19L) return item
    val rule = item.data["armor_base"] as? JsonObject ?: return null
    val baseId=chosenBase(item,entry,MagicEquipmentKind.Armor)
    val base=derived.items[baseId] ?: return null
    if (!eligibleMagicEquipmentBase(item,base,MagicEquipmentKind.Armor)) return null
    val params = entry["params"].objectValue()
    if (params["magic"].objectValue()["lost"] == JsonPrimitive(true)) return base
    val activeItem =
        if (rule["bonus_without_attunement"] == JsonPrimitive(true))
            item.copy(data = JsonObject(item.data + ("attunement" to JsonPrimitive("none"))))
        else item
    val armor = base.data["armor"].objectValue().toMutableMap()
    val key = if (armor["shield"] == JsonPrimitive(true)) "shield_bonus" else "ac"
    armor[key] =
        JsonPrimitive(
            armor[key].number(if (key == "ac") 10 else 2) +
                if (magicActive(activeItem, entry, true, derived.sheet))
                    rule["magic_bonus"].number()
                else 0
        )
    val data = item.data.toMutableMap()
    data["armor"] = JsonObject(armor)
    data["category"] = base.data["category"] ?: JsonNull
    data["subtype"]=JsonPrimitive(base.name)
    data["stealth_disadvantage"]=JsonPrimitive(rule["ignore_stealth_disadvantage"]!=JsonPrimitive(true) &&
        base.data["stealth_disadvantage"]==JsonPrimitive(true))
    data["strength_required"] =
        if (rule["ignore_strength"] == JsonPrimitive(true)) JsonPrimitive(0)
        else base.data["strength_required"] ?: JsonPrimitive(0)
    data["required_armor_proficiency"] =
        if (rule["grants_proficiency"] == JsonPrimitive(true)) JsonNull
        else base.data["required_armor_proficiency"] ?: JsonNull
    return item.copy(data = JsonObject(data))
}

internal fun armorManualBonus(bonuses:JsonElement?):Int = armorAdjustments(bonuses).sumOf { it.second }

fun armorAdjustments(bonuses:JsonElement?):List<Pair<String,Int>> =
    bonuses.arrayValue()
        .filterNot {
            val row = it.objectValue()
            row["readonly"] == JsonPrimitive(true) &&
                row.text("name")
                    .ifBlank { row.text("title") }
                    .lowercase()
                    .startsWith("экипировано:")
        }
        .mapNotNull {
            val row=it.objectValue()
            val amount=row["value"].number()
            if (amount==0) null else row.text("name").ifBlank { row.text("title") }.ifBlank { "Поправка" } to amount
        }
