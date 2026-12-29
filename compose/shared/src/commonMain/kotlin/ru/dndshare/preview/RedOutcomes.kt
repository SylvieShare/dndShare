package ru.dndshare.preview

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun redWeaponOutcome(result:JsonObject):String=buildList {
    result["ammoSpent"].number().takeIf { it>0 }?.let { add("Расход · $it патр.") }
    val options=result["damageOptions"].objectValue()
    if (options.isNotEmpty()) {
        result.text("expression").takeIf { it.isNotBlank() && it!="0" }?.let { add(it) }
        if (options["critical"]==JsonPrimitive(true)) add("Критическая травма")
        if (options.text("location")=="head") add("Голова")
        if (options["nonlethal"]==JsonPrimitive(true)) add("Оглушение")
        when(options.text("armorMode")) { "half"->add("Половина SP"); "ignore"->add("Обход брони") }
        val onlyWear=options["ablationOnly"]==JsonPrimitive(true)
        if (options["ignoreSPBelow"].number()>0) add("Обход при SP < "+options.text("ignoreSPBelow"))
        if (onlyWear) add("Только износ · "+options["ablation"].number(1)+" SP")
        else if (options["ablation"].number()>0) add("Износ "+options.text("ablation")+" SP")
    }
}.joinToString(" · ")

internal fun redEffectOnly(data:JsonObject):Boolean {
    val result=data["red"] as? JsonObject ?: return false
    return data["damageRoll"]==JsonPrimitive(true) && result["total"].number(-1)==0 &&
        result["dice"].arrayValue().isEmpty() && result.text("effect").isNotBlank()
}

/** The effect belongs to the roll. Actual armor and HP are per target. */
internal fun redEventOutcome(data:JsonObject):String {
    val result=data["red"] as? JsonObject ?: return ""
    return listOf(redWeaponOutcome(result),result.text("effect")).filter(String::isNotBlank).joinToString(" · ")
}

internal data class RedImpactSummary(val damage:Int,val armor:String,val notes:String)

private val oldProtection=Regex("SP [0-9]+")

internal fun redImpactSummary(row:JsonObject):RedImpactSummary? {
    val detail=row["red"] as? JsonObject
    // Older receipts carry only the protection label. Never infer wear from lost HP.
    val legacy=row["damage"].arrayValue().firstOrNull().objectValue().text("defense")
    if (detail==null && !legacy.matches(oldProtection)) return null
    val absorbed=row["absorbed"].number()
    val loss=row["hpLost"]?.number() ?: row["total"].number()
    val armor=if (detail==null) legacy else {
        val zone=if(detail.text("location")=="head") "Голова" else "Тело"
        val before=detail["beforeSP"].number()
        val after=detail["afterSP"].number()
        val sp=if (before==after) "$before SP" else "$after SP (−${before-after})"
        "$zone · $sp"
    }
    val notes=buildList {
        if (detail!=null) {
            if (detail["protection"].number()!=detail["beforeSP"].number()) add("Защита "+detail.text("protection")+" SP")
            if (detail["deflected"].number()>0) add("Соло отразил "+detail.text("deflected"))
            if (detail["nonlethal"]==JsonPrimitive(true)) add("Оглушение")
            if (detail["criticalInjury"]==JsonPrimitive(true)) add("Критическая травма")
        }
        if (absorbed>0) add("Броня поглотила $absorbed")
    }.joinToString(" · ")
    return RedImpactSummary(loss,armor,notes)
}
