package ru.dndshare.preview

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.RedDamageKind

internal fun redWeaponOutcome(result:JsonObject):String=buildList {
    result["ammoSpent"].number().takeIf { it>0 }?.let { add("Расход · $it патр.") }
    val options=result["damageOptions"].objectValue()
    if (options.isNotEmpty()) {
        result.text("expression").takeIf { it.isNotBlank() && it!="0" }?.let { add(it) }
        if (options["critical"]==JsonPrimitive(true)) add("Критическая травма")
        if (options.text("location")=="head") add("Голова")
        if (options["nonlethal"]==JsonPrimitive(true)) add("Оглушение")
        if (!result.effectWithoutDice()) when(options.text("armorMode")) {
            "half" -> add("Половина SP")
            "ignore" -> add("Обход брони")
        }
        val onlyWear=options["ablationOnly"]==JsonPrimitive(true)
        if (options["ignoreSPBelow"].number()>0) add("Обход при SP < "+options.text("ignoreSPBelow"))
        if (onlyWear) add("Только износ · "+options["ablation"].number(1)+" SP")
        else if (options["ablation"].number()>0) add("Износ "+options.text("ablation")+" SP")
    }
}.joinToString(" · ")

internal fun redEffectOnly(data:JsonObject):Boolean =
    data["damageRoll"]==JsonPrimitive(true) && data["red"].objectValue().effectWithoutDice()

internal fun redEventDamageOptions(data:JsonObject) =
    data["redDamage"].objectValue().ifEmpty { data["red"].objectValue()["damageOptions"].objectValue() }

internal fun redEventDamageKind(data:JsonObject) = when {
    redEventDamageOptions(data)["ablationOnly"]==JsonPrimitive(true) -> RedDamageKind.ArmorWear
    redEffectOnly(data) -> RedDamageKind.ManualEffect
    else -> RedDamageKind.Damage
}

internal fun JsonObject.effectWithoutDice()=this["total"].number(-1)==0 &&
    this["dice"].arrayValue().isEmpty() && text("effect").isNotBlank()

private val damageFactor=Regex("""×\s*(\d+)""")

/** Translate the server's actual faces for the shared dice renderer. No dice are rolled here. */
internal fun redDiceParts(result:JsonObject,field:String="dice"):List<JsonObject> {
    val rolls=result[field].arrayValue()
    if (rolls.isEmpty()) return emptyList()
    val main=field=="dice"
    val weapon=main && result["damageOptions"] is JsonObject
    val sides=when {
        weapon || field=="damageDice" -> 6
        !main -> 10
        else -> result["diceSides"].number(10)
    }
    val negative=when(field) {
        "opponentDice" -> rolls.first().number()==1
        "dice" -> result.text("critical")=="failure"
        else -> false
    }
    return buildList {
        fun flat(value:Int,operator:String) {
            add(buildJsonObject {
                put("kind","flat");put("value",value);put("sum",value)
                put("sign",operator);put("operator",operator)
            })
        }
        fun dice(faces:List<JsonElement>,sign:String) {
            add(buildJsonObject {
                put("kind","dice");put("n",faces.size);put("sides",sides)
                put("rolls",JsonArray(faces));put("sum",faces.sumOf { it.number() })
                put("sign",sign);put("operator",sign)
            })
        }
        if (weapon) {
            dice(rolls,"+")
            val factor=damageFactor.find(result.text("expression"))?.groupValues?.get(1)?.toIntOrNull()
            if (factor!=null && factor>1) flat(factor,"×")
        } else rolls.forEachIndexed { index,face ->
            dice(listOf(face),if (index==1 && negative) "-" else "+")
        }
        val base=result["base"].number()
        if (main && base!=0) flat(kotlin.math.abs(base),if (base<0) "-" else "+")
    }
}

internal fun redEventParts(data:JsonObject):List<JsonObject> {
    if (redEffectOnly(data)) return emptyList()
    val faces=(data["red"] as? JsonObject)?.let { redDiceParts(it) }
    return faces?.takeIf { it.isNotEmpty() } ?:
        data["result"].objectValue()["parts"].arrayValue().filterIsInstance<JsonObject>()
}

internal fun redRollSummary(result:JsonObject):String=buildList {
    (result["success"] as? JsonPrimitive)?.booleanOrNull?.let { add(if(it) "Успех" else "Провал") }
    if (result["dv"] is JsonPrimitive && result["dv"]!=JsonNull) add("DV "+result.text("dv"))
    if (result["luckSpent"].number()>0) add("Удача −"+result.text("luckSpent"))
    redWeaponOutcome(result).takeIf(String::isNotBlank)?.let { add(it) }
    result.text("effect").takeIf(String::isNotBlank)?.let { add(it) }
}.joinToString(" · ")

internal fun redEventOutcome(data:JsonObject):String {
    val result=data["red"] as? JsonObject ?: return ""
    return listOf(result.text("title").takeIf { data.text("kind")=="injury" }.orEmpty(),redRollSummary(result))
        .filter(String::isNotBlank).joinToString(" · ")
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
