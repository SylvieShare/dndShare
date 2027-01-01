package ru.dndshare.client.character

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.creationStats
import ru.dndshare.client.character.creation.skillStat
import ru.dndshare.client.model.*

@Serializable
data class CheckValue(val rank:Int,val total:Int,val manual:Int,val effects:Int,val passive:Int)

@Serializable
data class StatValue(
    val base:Int,val bonus:Int,val minimum:Int,val total:Int,val modifier:Int,
    val check:Int,val save:CheckValue,val skills:Map<String,CheckValue>,
)

@Serializable
data class MovementValue(
    val bonuses:List<Int> = emptyList(),
    val multiplierIndex:Int = -1,
    val exhaustionPenalty:Int = 0,
)

@Serializable
data class DefenseValue(
    val body:Int,val shield:Int,val formula:Int,val base:Int,val shieldBonus:Int,
    val minimum:Int,val bonuses:List<Int>,val penalty:Int,val total:Int,
    val movement:MovementValue = MovementValue(),
)

@Serializable
data class SheetMetrics(
    val stats:Map<String,StatValue>,val initiative:Int,val proficiency:Int,
    val maximum:Int,val speed:Int,val defense:DefenseValue,val rest:RestPolicy,
    val initiativeEffects:List<Int> = emptyList(),
    val exhaustionRollPenalty:Int = 0,
)

@Serializable
data class SheetTotals(val metrics:SheetMetrics,val spells:Map<String,CastingScore>,val tabs:Map<String,CastingScore> = emptyMap())

fun statSkills(id:String,stat:JsonObject):List<String> =
    ((1L..18L).filter { skillStat(it)==id }.map(Long::toString)+stat["skills"].objectValue().keys).distinct()

// Handbooks resolve ownership, choices and equipment before crossing the bridge.
// The engine resolves proficiency, conditional adjustments and arithmetic together.
private fun DndDerivedValues.adjustments(kind:String,context:RuleContext)=rules(kind,context).adjustments()

private fun List<OwnedDerivedRule>.adjustments()=buildJsonArray {
    for (source in this@adjustments) {
        val r=source.rule
        add(buildJsonObject {
            put("value",r["value"].number())
            put("modifier",r["ability_modifier"].number())
            val fraction=(r["proficiency_multiplier"] as? JsonPrimitive)?.doubleOrNull
            if (fraction!=null && fraction.isFinite()) put("multiplier",fraction)
            if (r["minimum"]!=null && r["minimum"]!=JsonNull) put("minimum",r["minimum"].number())
            put("untrained",r["only_without_proficiency"]==JsonPrimitive(true))
        })
    }
}

private fun DndDerivedValues.testSources(kind:String,context:RuleContext):JsonObject=buildJsonObject {
    put("granted",rank(kind+"_proficiency",context))
    put("adjustments",adjustments(kind+"_bonus",context))
    if (kind=="skill") {
        for (trained in listOf(false,true)) {
            val modes=rules("roll_mode",context.copy(proficient=trained)).map { it.rule.text("mode") }
            put(if(trained) "proficientModes" else "modes",JsonArray(modes.map(::JsonPrimitive)))
        }
    }
}

internal fun DndDerivedValues.profile():JsonObject=buildJsonObject {
    put("edition",sheet.sourceVersion)
    put("stats",buildJsonObject {
        for ((i,id) in creationStats.withIndex()) {
            val stat=sheet.values[id].objectValue()
            val base=RuleContext(kind="ability_check",ability=i+1L)
            put(id,buildJsonObject {
                put("check",adjustments("check_bonus",base))
                put("save",testSources("save",base.copy(kind="saving_throw")))
                put("skills",buildJsonObject {
                    for (code in statSkills(id,stat)) {
                        val ctx=base.copy(kind="skill_check",skill=code.toLongOrNull())
                        put(code,testSources("skill",ctx))
                    }
                })
            })
        }
    })
    put("initiative",initiativeRules.adjustments())
    put("gear",gear.input())
    put("rest",restInput())
    put("hp",buildJsonArray {
        for ((_,rule,_,level) in ownedFeatureRules(sheet,items,"hp_bonuses")) add(buildJsonObject {
            put("base",rule["base"].number())
            put("perLevel",rule["per_level"].number())
            put("level",level)
        })
    })
}

internal fun JsonObject.checkInputs():JsonObject=buildJsonObject {
    this@checkInputs["value"]?.let { put("value",it) }
    put("save_up",this@checkInputs["save_up"]==JsonPrimitive(true))
    put("save_bonuses",JsonArray(this@checkInputs["save_bonuses"].arrayValue()))
    put("skills",buildJsonObject {
        for ((id,entry) in this@checkInputs["skills"].objectValue()) {
            val row=entry.objectValue()
            put(id,buildJsonObject {
                put("up",row["up"].number())
                put("bonuses",JsonArray(row["bonuses"].arrayValue()))
            })
        }
    })
}