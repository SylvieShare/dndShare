package ru.dndshare.client.session

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

/** A prepared scene and a direct reserve addition share the same creature fields. */
fun EncounterBoard.addManualNpc(creature:JsonObject,side:String,count:Int):EncounterBoard {
    val name=creature.text("name").trim().ifBlank { "Существо" }
    val hp=creature["hp"].number().coerceIn(0,1_000_000)
    val maximum=maxOf(hp,creature["hpMax"].number().coerceIn(0,1_000_000))
    val stats=creature["redStats"] as? JsonObject
    val fields=buildJsonObject {
        put("name",name)
        if (maximum>0) put("hp",maximum)
        val ac=creature["ac"]?.takeUnless { it==JsonNull }?.number()?.coerceIn(0,99)
        if (ac!=null) put("ac",ac)
        if (creature.text("description").isNotBlank()) put("description",creature.text("description").trim().take(2000))
        if (stats!=null) {
            put("redStats",stats)
            put("redArmor",buildJsonObject {
                put("body",ac ?: 0)
                put("head",creature["headSP"].number().coerceIn(0,30))
            })
        }
    }
    val next=add(null,name,maximum.coerceAtLeast(1),side,count)
    return next.replace(next.rows.mapIndexed { i,row ->
        if (i<rows.size) row else JsonObject(row+mapOf("override" to fields,
            "hpCurrent" to JsonPrimitive(if (hp==0) maximum else hp)))
    })
}

fun JsonObject.creatureSummary():String {
    val armor=if (this["redStats"] is JsonObject) "SP тела "+this["ac"].number()+" · головы "+this["headSP"].number()
        else "КД "+text("ac").ifBlank { "—" }
    val maximum=this["hpMax"].number()
    val current=this["hp"].number().takeIf { it>0 } ?: maximum
    return "$armor · Хиты $current / $maximum"
}
