package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.creationStats
import ru.dndshare.client.character.creation.statTitles

data class ArmorDetails(
    val formula:String,
    val shieldHint:String,
    val conflicts:List<String>,
    val warnings:List<String>,
)

// The Go projection has already chosen the equipment and capped Dexterity.
// Describe those exact contributions without choosing a second winner here.
internal fun armorDetails(
    derived:DndDerivedValues,
    result:DefenseValue,
    options:List<ArmorOption>,
    formula:JsonObject?,
):ArmorDetails {
    val body=options.getOrNull(result.body)
    val shield=options.getOrNull(result.shield)
    val fixed=derived.npcArmorBase!=null
    val description=when {
        fixed -> ""
        body!=null -> {
            val base=body.rule["ac"].number(10)+body.bonus
            if (body.rule["use_dex"]==JsonPrimitive(false)) "Ловкость не учитывается"
            else {
                val cap=body.rule["dex_cap"]?.takeUnless { it==JsonNull }?.number()
                armorTerm(base.toString(),result.base-base,"Ловкость")+
                    (cap?.let { " (макс. "+signed(it)+")" } ?: "")
            }
        }
        formula!=null -> describeAbilityArmor(formula,derived.metrics.stats,result.base)
        else -> armorTerm("10",result.base-10,"Ловкость")
    }
    val conflicts=buildList {
        if (options.count { !it.shield }>1) add("Учтён доспех с наибольшим КД.")
        if (options.count { it.shield }>1) add("Учтён щит с наибольшим бонусом.")
    }
    val warnings=buildList {
        val untrained=listOfNotNull(body,shield).filterNot { armorProficient(it.item,derived) }
        val blocking=untrained.filterNot { it.shield && derived.sheet.sourceVersion=="2024" }
        if (blocking.isNotEmpty()) {
            add("Нет владения: "+blocking.joinToString { it.item.name }+
                ". Помеха на проверки, спасброски и атаки Силой или Ловкостью. Сотворение заклинаний недоступно.")
        }
        if (untrained.size!=blocking.size) add("Щит без владения не увеличивает КД.")
    }
    return ArmorDetails(description,if (fixed || shield!=null) "" else "Щит не экипирован",conflicts,warnings)
}

private fun armorTerm(prefix:String,value:Int,label:String) =
    prefix + (if (value<0) " − " else " + ") + kotlin.math.abs(value) + " (" + label + ")"

internal fun describeAbilityArmor(rule:JsonObject,stats:Map<String,StatValue>,total:Int):String {
    var value=rule["base"].number(10)
    var description=value.toString()
    for (ability in rule["ability_ids"].arrayValue()) {
        val id=ability.referenceId()?.takeIf { it in 1L..6L }?.toInt() ?: continue
        val modifier=stats[creationStats[id-1]]?.modifier ?: return "Особая формула КД"
        description=armorTerm(description,modifier,statTitles[id-1])
        value+=modifier
    }
    return if (value==total) description else "Особая формула КД"
}
