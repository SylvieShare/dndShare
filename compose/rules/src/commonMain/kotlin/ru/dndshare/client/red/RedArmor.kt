package ru.dndshare.client.red

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.character.*

/** Armor stores damage taken, shields store remaining hit points. */
data class RedArmorTrack(val key:String,val maximum:Int,val value:Int) {
    val shield get() = key=="shieldHP"
    val remaining get() = if (shield) value else (maximum-value).coerceAtLeast(0)
    val label get() = when(key) {
        "head" -> "Голова"
        "body" -> "Тело"
        else -> "Щит"
    }
    val summary get() = "$label · $remaining / $maximum " + if (shield) "HP" else "SP"
}

internal fun RedPlay.layerProtection(row:JsonObject,location:String,implant:Boolean):Int {
    val key=row.text("key")
    if (!implant) return catalogue[key]?.facts?.get(location+"SP").number().coerceAtLeast(0)
    return when(key) {
        "cyberware-skin-weave" -> 7
        "cyberware-subdermal-armor" -> 11
        else -> 0
    }
}

fun RedPlay.armorTracks(row:JsonObject,implant:Boolean=false):List<RedArmorTrack> = buildList {
    val key=row.text("key")
    val facts=catalogue[key]?.facts
    for (location in listOf("body","head")) {
        val maximum=layerProtection(row,location,implant)
        if (maximum>0) add(RedArmorTrack(location,maximum,
            row["ablation"].objectValue()[location].number().coerceAtLeast(0)))
    }
    val shield=facts?.get("shieldHP").number()
    if (!implant && shield>0) add(RedArmorTrack("shieldHP",shield,row["shieldHP"].number(shield)))
}

internal fun RedPlay.updateArmor(row:JsonObject,changes:Map<String,Int>):JsonObject {
    if (changes.isEmpty()) return row
    val tracks=armorTracks(row).associateBy { it.key }
    var next=row
    for ((key,value) in changes) {
        val track=requireNotNull(tracks[key]) { "Вид защиты изменился." }
        require(value in 0..track.maximum) { "Проверьте значение защиты." }
        if (value==track.value) continue
        next=if (track.shield) next.set(key to JsonPrimitive(value))
        else next.set("ablation" to next["ablation"].objectValue().set(key to JsonPrimitive(value)))
    }
    return next
}
