package ru.dndshare.client.character

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.text

@Serializable
data class RestPolicy(val hitDice:Int,val nextExhaustion:Int,val pools:Map<String,PoolRecovery>)

@Serializable
data class PoolRecovery(
    val onShort:Int,val onLong:Int,val fullShort:Boolean,val fullLong:Boolean,
    val atDawn:Int,val dawnLimit:Int,
) {
    fun label():String=when {
        fullShort -> "Короткий отдых"
        fullLong -> "Длинный отдых"
        else -> ""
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