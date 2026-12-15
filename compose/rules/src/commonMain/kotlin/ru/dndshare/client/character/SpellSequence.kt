package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun hasSpellSequence(rule:JsonObject):Boolean =
    rule["roll_table"] is JsonObject || rule["attack_chain"].objectValue().text("trigger") in
        setOf("matching_damage","matching_dice","odd_attack","always")

enum class SequenceStep(val action:String) {
    Target("target"),Hit("hit"),Miss("miss"),Choose("type"),Jump("next"),
    Projectile("projectile"),Finish("finish"),Apply("impact")
}

/** A read-only view over a server-owned cast. Only the server rolls dice,
 * chooses the actual damage and increments the cast revision. */
class SpellSequence private constructor(val event:JsonObject,val state:JsonObject) {
    val id=event.text("id").toLong()
    val revision=state["revision"].number()
    val hits=state["hits"].arrayValue().map { it.jsonObject }
    val current=hits.last()
    val finished=state["finished"]==JsonPrimitive(true)
    val projectile=state["projectile"].number(1).coerceIn(1,100)
    val count=state["instances"].number(1).coerceIn(1,100)
    val chain=state["chain"].objectValue()
    val limit=state["jumpLimit"].number().takeIf { it>0 }
    val jumps=hits.count { it["jump"]==JsonPrimitive(true) }
    val needsRoll=current["attack"] !is JsonObject
    val choices=current["choices"].arrayValue().filterIsInstance<JsonObject>()
    val critical:Boolean get() {
        val dice=current["attack"].objectValue()["parts"].arrayValue().map { it.objectValue() }
            .firstOrNull { it["sides"].number()==20 } ?: return false
        return dice["rolls"].arrayValue().getOrNull(dice["keptIndex"].number()).number()==20
    }
    val distance:String get() {
        val jump=current["jump"]==JsonPrimitive(true)
        val value=if(jump) chain.text("distance") else state.text("range")
        if (value.isBlank()) return ""
        val start=if (jump && chain.text("origin")=="previous") "от предыдущей цели" else "от заклинателя"
        return "$value фт. $start · расстояние проверяет мастер"
    }
    val used:Set<String> get() {
        val unique=chain.text("unique")
        if (unique=="none") return emptySet()
        return hits.dropLast(1).filter { unique!="hit" || it.text("status")=="ready" }
            .mapTo(mutableSetOf()) { it["target"].objectValue().text("key") }
    }
    fun can(step:SequenceStep,index:Int?=null):Boolean {
        if (step==SequenceStep.Apply) {
            val hit=hits.getOrNull(index ?: -1) ?: return false
            return hit.text("status")=="ready" && hit["damageRoll"]==JsonPrimitive(true) &&
                hit["impacts"].arrayValue().isEmpty() && hit["target"] is JsonObject
        }
        if (finished || index!=null) return false
        val status=current.text("status")
        return when(step) {
            SequenceStep.Target -> status=="target"
            SequenceStep.Hit,SequenceStep.Miss -> status=="attack" && !needsRoll
            SequenceStep.Choose -> status=="choice"
            SequenceStep.Jump -> hits.size<100 && status=="ready" && current["canContinue"]==JsonPrimitive(true) &&
                (limit==null || jumps<limit)
            SequenceStep.Projectile -> hits.size<100 && status in listOf("ready","miss") && projectile<count
            SequenceStep.Finish -> true
            SequenceStep.Apply -> false
        }
    }

    /** Do not let a delayed HTTP response hide a later event or impact from SSE. */
    fun newer(other:SpellSequence?):SpellSequence {
        if (other==null || id!=other.id || revision>other.revision) return this
        if (revision<other.revision) return other
        fun applied(rows:List<JsonObject>)=rows.sumOf { it["impacts"].arrayValue().size }
        return if (applied(other.hits)>applied(hits)) other else this
    }

    companion object {
        fun read(event:JsonObject):SpellSequence? {
            val state=event["data"].objectValue()["sequence"] as? JsonObject ?: return null
            val hits=state["hits"].arrayValue()
            if ((event.text("id").toLongOrNull() ?: 0)<=0 || hits.size !in 1..100 ||
                hits.any { it !is JsonObject } || state["revision"].number()<0) return null
            return SpellSequence(event,state)
        }
    }
}
