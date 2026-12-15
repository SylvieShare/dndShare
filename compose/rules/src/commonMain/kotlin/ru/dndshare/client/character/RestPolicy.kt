package ru.dndshare.client.character

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

@Serializable
data class RestPolicy(val hitDice:Int,val nextExhaustion:Int,val pools:Map<String,PoolRecovery>)

@Serializable
data class PoolRecovery(
    val onShort:Int,val onLong:Int,val fullShort:Boolean,val fullLong:Boolean,
    val atDawn:Int,val dawnLimit:Int,val maximum:Int?=null,
) {
    fun label():String=when {
        fullShort -> "Короткий отдых"
        fullLong -> "Длинный отдых"
        else -> ""
    }
}

private fun ResourceControl.formula():JsonObject? {
    if (owner==null || rule["initial_charges"] is JsonObject) return null
    val ability=rule["max_use_stat"].number().takeIf { it in 1..6 }
    val field=if (ability==null) "max_use_level_multiplier" else "max_use_stat_multiplier"
    val multiplier=(rule[field] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
    if (ability==null && multiplier==null) return null
    return buildJsonObject {
        put("ability",ability ?: 0)
        put("multiplier",multiplier ?: 1.0)
        put("bonus",(rule["max_use_bonus"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: 0.0)
        put("minimum",rule["max_use_min"].number(if (ability==null) 0 else 1))
    }
}

internal fun DndDerivedValues.restInput()=buildJsonObject {
    put("dice",buildJsonArray {
        for (pool in sheet.hitPools()) add(buildJsonObject {
            put("total",pool.total)
            put("used",pool.used)
        })
    })
    put("resources",buildJsonObject {
        for (pool in resourceControls(sheet,items,includeInactive=true)) {
            val rule=pool.rule
            put(pool.key,buildJsonObject {
                put("level",pool.ownerLevel)
                pool.formula()?.let { put("formula",it) }
                put("value",pool.value)
                put("total",pool.total)
                put("short",rule["short_rest"]==JsonPrimitive(true) || rule["rollback_short_rest"]==JsonPrimitive(true))
                put("long",rule["long_rest"]==JsonPrimitive(true) || rule["rollback_long_rest"]==JsonPrimitive(true))
                for ((key,name) in listOf("rollback_short_rest_level" to "shortAt","short_rest_recovery_level" to "partialAt")) {
                    rule[key]?.takeUnless { it==JsonNull }?.let { put(name,it.number()) }
                }
                put("partial",rule["short_rest_recovery"].number())
                put("dawn",pool.dawnRule().text("mode"))
            })
        }
    })
}