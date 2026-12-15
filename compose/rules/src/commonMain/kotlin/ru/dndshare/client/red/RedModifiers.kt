package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.math.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

class RedModifiers(private val actor: RedPlay) {
    private val raw = actor.values["stats"].objectValue()
    private val health = actor.values["health"].objectValue()
    private val gear = actor.entries.filter { it["equipped"]==JsonPrimitive(true) }
    private val installed = actor.values["cyberware"].objectValue().records("installations")
    private val active = installed.filterNot { it["disabled"]==JsonPrimitive(true) }
    private val bonuses = aggregate()
    private val penalty = gear.mapNotNull { actor.catalogue[it.text("key")] }
        .filter { it.redKind=="armor" }.maxOfOrNull { abs(it.facts["penalty"].number()) } ?: 0

    private fun aggregate(): Map<String,Int> {
        val sources = gear + active + health.records("injuries") + health.records("conditions")
        val highest = mutableMapOf<Triple<String,String,String>,Int>()
        val groups = active.groupBy { it.text("key") }
        for (row in sources) {
            val key = row.text("key")
            if (row["disabled"]==JsonPrimitive(true)) continue
            if (key=="cyberware-sandevistan" && row["active"]!=JsonPrimitive(true)) continue
            if (key=="drug-black-lace" && row.text("phase")=="secondary" &&
                sources.any { it.text("key")==key && it.text("phase")=="primary" }) continue
            if (key=="cyberware-chemskin" || key=="cyberware-techhair" && "cyberware-chemskin" !in groups ||
                key=="cyberware-light-tattoo" && groups[key].orEmpty().size<3) continue
            val facts = actor.catalogue[key]?.facts ?: JsonObject(emptyMap())
            if (facts.text("programClass").isNotBlank()) continue
            if (facts["paired"]==JsonPrimitive(true) &&
                groups[key].orEmpty().map { it.text("parentUid") }.filter { it.isNotBlank() }.distinct().size<2) continue
            for (bonus in facts.records("bonuses")+row.records("bonuses")) {
                val phase = bonus.text("phase")
                if (phase.isNotBlank() && phase!=row.text("phase")) continue
                val name = bonus.text("target")
                if (bonus["conditional"]==JsonPrimitive(true) && JsonPrimitive(name) !in row["enabledBonuses"].arrayValue()) continue
                val id = Triple(key.ifBlank { row.text("uid") },phase,name)
                highest[id] = maxOf(highest[id] ?: Int.MIN_VALUE,bonus["value"].number())
            }
        }
        return highest.entries.groupBy { it.key.third }.mapValues { (_,lines) -> lines.sumOf { it.value } }
    }

    private fun body(maximum: Boolean): Int {
        var result = raw["BODY"].number()
        val lace = active.count { it.text("key")=="cyberware-grafted-muscle-and-bone-lace" }
        if (lace>0) result=minOf(10,result+lace*2)
        val frames = if (maximum) installed else active
        if (frames.any { it.text("key")=="cyberware-implanted-linear-frame-sigma" }) result=maxOf(result,12)
        if (frames.any { it.text("key")=="cyberware-implanted-linear-frame-beta" }) result=maxOf(result,14)
        return result
    }

    fun score(key: String): Int {
        if (key=="BODY") return body(false)
        val modifier = bonuses["stat:$key"] ?: 0
        val score = maxOf(if (key=="MOVE" && modifier<0) 1 else 0,raw[key].number()+modifier)
        return when(key) {
            "REF","DEX","MOVE" -> maxOf(0,score-penalty)
            "EMP" -> minOf(score,actor.values["humanity"].objectValue()["current"].number(score*10)/10).coerceAtLeast(0)
            else -> score
        }
    }

    val maximum = 10 + 5*((maxOf(1,body(true))+maxOf(1,score("WILL"))+1)/2)
    val wound get()=when (health["current"].number()) {
        in Int.MIN_VALUE..0 -> "mortal"
        in 1 until (maximum+1)/2 -> "serious"
        in 1 until maximum -> "light"
        else -> "healthy"
    }
    val penaltyForWounds get()=when {
        wound=="mortal" -> 4
        wound=="serious" && (bonuses["pain-suppression"] ?: 0)<=0 -> 2
        else -> 0
    }
    val condition get()=when(wound) {
        "mortal" -> "Смертельное ранение"
        "serious" -> "Тяжёлое ранение"
        "light" -> "Лёгкое ранение"
        else -> "Без ранений"
    }
}

fun RedPlay.bonus(uid: String,target: String,implant: Boolean): List<SheetPatch> {
    val section = if (implant) "cyberware" else "inventory"
    val field = if (implant) "installations" else "entries"
    val group = values[section].objectValue()
    val entries = group.records(field)
    val row = entries.findUid(uid)
    require(catalogue[row.text("key")]?.facts?.records("bonuses")?.any {
        it.text("target")==target && it["conditional"]==JsonPrimitive(true)
    }==true)
    val key = JsonPrimitive(target)
    val enabled = row["enabledBonuses"].arrayValue()
    val next = if (key in enabled) enabled.filterNot { it==key } else enabled+key
    val change = row.set("enabledBonuses" to JsonArray(next))
    return listOf(redPatch(section,group.set(field to entries.change(row,change))))
}
