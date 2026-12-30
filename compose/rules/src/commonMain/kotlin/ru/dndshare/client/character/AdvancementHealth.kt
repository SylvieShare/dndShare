package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

private val dieDigits=Regex("[0-9]+")
internal fun String.hitDieFace()=dieDigits.find(this)?.value?.toIntOrNull()?.takeIf { it in 1..1000 }

internal fun List<JsonObject>.classHitDie() =
    asReversed().firstNotNullOfOrNull { it.text("hit_die").hitDieFace() }

/** Only a confirmed manual amount already includes Constitution. Other gains come from Go. */
class AdvancementHealth(input:JsonObject,val face:Int,policy:AdvancementPolicy,sheet:CharacterSheet,items:Map<Long,CatalogueItem>) {
    val method=input.text("hpMethod").ifBlank { "average" }
    val average=face/2+1
    val manual=input["hpManual"]?.let { input.text("hpManual") } ?: average.toString()
    val die=if (method=="roll") input.text("hpRoll").toIntOrNull()?.takeIf { it in 1..face } else average
    val gain=when (method) {
        "manual" -> manual.toIntOrNull()?.takeIf { it in 1..99 }
        "roll","average" -> die?.let { policy.gain(face,if (method=="roll") it else null) }
        else -> null
    }
    val constitution=abilityModifier(sheet.statScore("CON"))
    val maximum=sheet.hpMaximum(items)
    val issue=when {
        gain!=null -> null
        method=="manual" -> "Введите итоговый прирост от 1 до 99."
        method=="roll" -> "Бросьте кость хитов."
        else -> "Выберите способ расчёта хитов."
    }
}

private data class Pool(var total:Int=0,var used:Int=0)

/** Repair incomplete pools from class levels only when every die is known.
 * Otherwise preserve existing pools and add just the newly earned die. */
internal fun advancementDice(plan:LevelAdvancement,hp:JsonObject):JsonArray {
    val previous=linkedMapOf<Int,Pool>()
    for (row in hp["hitDice"].arrayValue().filterIsInstance<JsonObject>()) {
        val count=row["total"].number()
        if (count<=0) continue
        val pool=previous.getOrPut(row.text("die").hitDieFace() ?: 8) { Pool() }
        pool.total+=count
        pool.used+=row["used"].number().coerceIn(0,count)
    }
    val rebuilt=linkedMapOf<Int,Pool>()
    val complete=plan.classesAfter().all { row ->
        val die=listOfNotNull(plan.items[row.referenceId()]?.data,plan.items[row["subclass"].referenceId()]?.data)
            .classHitDie() ?: return@all false
        val level=row["level"].number()
        if (level !in 1..20) return@all false
        rebuilt.getOrPut(die) { Pool(used=previous[die]?.used ?: 0) }.total+=level
        true
    }
    val pools=if (complete && rebuilt.isNotEmpty()) rebuilt else previous.apply {
        getOrPut(plan.face) { Pool() }.total++
    }
    return JsonArray(pools.map { (face,pool) -> buildJsonObject {
        put("die","d$face")
        put("total",pool.total)
        put("used",pool.used.coerceAtMost(pool.total))
    } })
}
