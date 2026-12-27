package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

enum class HealthOperation { Damage, Heal, Temporary }

data class HealthChange internal constructor(
    val operation:HealthOperation,val amount:Int,val maximum:Int,
    val before:Int,val beforeTemp:Int,val current:Int,val temporary:Int,
    val patches:List<SheetPatch>,
) {
    val absorbed get()=(beforeTemp-temporary).coerceAtLeast(0)
    val applied get()=when(operation) {
        HealthOperation.Damage -> before-current+absorbed
        HealthOperation.Heal -> current-before
        HealthOperation.Temporary -> temporary-beforeTemp
    }

    /** Create once on confirmation. Outbox retries reuse this event and its id. */
    fun metadata(session:String?):List<JsonObject> {
        if (session.isNullOrBlank() || applied<=0 || operation==HealthOperation.Temporary) return emptyList()
        val damage=operation==HealthOperation.Damage
        fun snapshot(value:Int,temp:Int)=buildJsonObject {
            put("current",value);put("temp",temp);put("max",maximum)
        }
        val event=buildJsonObject {
            put("sessionUuid",session)
            put("type","hp_changed")
            put("visibility","public")
            put("clientActionId",Uuid.random().toString())
            put("action",(if (damage) "Получен урон: " else "Восстановлено хитов: ")+applied)
            putJsonObject("data") {
                put("kind",if (damage) "damage" else "heal")
                put("amount",amount);put("applied",applied);put("absorbed",absorbed)
                put("before",snapshot(before,beforeTemp));put("after",snapshot(current,temporary))
            }
        }
        return listOf(buildJsonObject { putJsonArray("events") { add(event) } })
    }
}

fun CharacterSheet.healthChange(operation:HealthOperation,amount:Int,maximum:Int):HealthChange? {
    if (amount<=0 || maximum<0) return null
    val hp=values["hp"].objectValue()
    val before=hp["current"].number().coerceAtLeast(0)
    val shield=hp["temp"].number().coerceAtLeast(0)
    var current=before
    var temporary=shield
    when(operation) {
        HealthOperation.Damage -> {
            val absorbed=minOf(amount,shield)
            temporary-=absorbed
            current=(current-(amount-absorbed)).coerceAtLeast(0)
        }
        HealthOperation.Heal -> {
            if (before>=maximum) return null
            current+=minOf(maximum-before,amount)
        }
        HealthOperation.Temporary -> {
            if (amount>9999-shield) return null
            temporary+=amount
        }
    }
    if (current==before && temporary==shield) return null
    val base=hp["max"].objectValue()["base"].number(hp["max"].number())
    return HealthChange(operation,amount,maximum,before,shield,current,temporary,hpPatches(current,temporary,base))
}

/** The event describes both pools even if only one was patched. A stale snapshot
 * must go through conflict review rather than silently publishing a false history. */
internal fun SheetEdit.healthSnapshotMatches(document:JsonObject):Boolean {
    if (metadata.isEmpty()) return true
    val hp=document["values"].objectValue()["hp"].objectValue()
    for (record in metadata) for (raw in record["events"].arrayValue()) {
        val event=raw.objectValue()
        if (event["type"]!=JsonPrimitive("hp_changed")) continue
        val before=event["data"].objectValue()["before"].objectValue()
        if (listOf("current","temp").any { hp[it].number().coerceAtLeast(0)!=before[it].number() }) return false
    }
    return true
}
