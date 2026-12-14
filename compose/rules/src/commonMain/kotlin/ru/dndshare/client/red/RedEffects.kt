package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import kotlin.random.Random
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

val redConditions = mapOf("grappled" to "В захвате","prone" to "Лёжа","unconscious" to "Без сознания",
    "fire2" to "Горение · 2 HP/ход","fire4" to "Горение · 4 HP/ход","fire6" to "Горение · 6 HP/ход")

private fun bonus(key: String,amount: Int) = buildJsonArray {
    add(buildJsonObject { put("target",key);put("value",amount) })
}

fun RedHealth.condition(key: String): List<SheetPatch> {
    require(key in redConditions && conditions.none { it.text("key")==key })
    val row = buildJsonObject {
        put("uid",Uuid.random().toString());put("key",key);put("name",redConditions.getValue(key).substringBefore(" · "))
        put("duration","До прекращения")
        put("bonuses",if (key=="grappled") bonus("all-actions",-2) else JsonArray(emptyList()))
        put("damagePerTurn",key.removePrefix("fire").toIntOrNull() ?: 0)
    }
    return listOf(redPatch("health",health.set("conditions" to JsonArray(conditions+listOf(row)))))
}

fun RedHealth.endTurn(): List<SheetPatch> {
    val damage = conditions.maxOfOrNull { it["damagePerTurn"].number() }?.coerceAtLeast(0) ?: 0
    if (dead || damage<=0) return emptyList()
    val penalty = health["deathSavePenalty"].number() + if (current<=0) 1 else 0
    return listOf(redPatch("health",health.set("current" to JsonPrimitive(maxOf(0,current-damage)),
        "deathSavePenalty" to JsonPrimitive(penalty),"stabilized" to JsonPrimitive(false))))
}

fun RedHealth.resetPeriod(week: Boolean): List<SheetPatch> {
    val used = health["medicineUsed"].arrayValue().filter { !week && it==JsonPrimitive("pharma-surge") }
    return listOf(redPatch("health",health.set("medicineUsed" to JsonArray(used))))
}

private fun RedHealth.effectPatches(next: JsonObject,changes: List<JsonObject>,delta: Int): List<SheetPatch> {
    val humanity = actor.values["humanity"].objectValue()
    val amount = humanity["current"].number()+delta
    require(amount in -1000..100000)
    return buildList {
        add(redPatch("health",next.set("conditions" to JsonArray(changes))))
        if (delta!=0) add(redPatch("humanity",humanity.set("current" to JsonPrimitive(amount))))
    }
}

fun RedHealth.consume(uid: String,assisted: Boolean=false,die: ()->Int={ Random.nextInt(1,7) }): List<SheetPatch> {
    val row = actor.entries.findUid(uid)
    val item = requireNotNull(actor.catalogue[row.text("key")])
    val key = item.redKey
    val count = row["count"].number()
    require(count>0 && !dead) { "Предмет недоступен." }
    var next = health
    val changes = conditions.toMutableList()
    var delta = 0
    when (item.redKind) {
        "drug" -> {
            require(conditions.none { it.text("key")==key && it.text("phase")=="primary" }) { "Первичный эффект уже действует." }
            if (key=="drug-black-lace") repeat(2) { delta-=die().also { require(it in 1..6) } }
            changes+=buildJsonObject {
                put("uid",Uuid.random().toString());put("key",key);put("name",item.name)
                put("phase","primary");put("humanityLoss",-delta)
                put("duration",item.facts.text("hours")+" ч.");put("bonuses",JsonArray(emptyList()))
            }
        }
        "pharmaceutical" -> {
            require(assisted || actor.roles.any { it.text("key")=="medtech" }) { "В партии нужен медтехник." }
            val used = health["medicineUsed"].arrayValue()
            require(JsonPrimitive(key) !in used) { "Предмет уже использован за этот игровой период." }
            when (key) {
                "pharma-speedheal" -> {
                    require(current>0) { "У персонажа нет хитов." }
                    val amount = minOf(stats.maximum,current+stats.score("BODY")+stats.score("WILL"))
                    next=next.set("current" to JsonPrimitive(amount))
                }
                "pharma-rapid-detox" -> {
                    val expired = conditions.filter { it.text("phase")=="primary" && it.text("key").startsWith("drug-") }
                    delta=expired.sumOf { it["humanityLoss"].number() }
                    changes.removeAll(expired.toSet())
                }
                else -> if (conditions.none { it.text("key")==key }) changes+=buildJsonObject {
                    put("uid",Uuid.random().toString());put("key",key);put("name",item.name)
                    put("duration",when(key) { "pharma-antibiotic" -> "7 дней";"pharma-stim" -> "1 час";else -> "24 часа" })
                    put("bonuses",if(key=="pharma-stim") bonus("pain-suppression",1) else JsonArray(emptyList()))
                }
            }
            if (key in setOf("pharma-speedheal","pharma-stim","pharma-surge"))
                next=next.set("medicineUsed" to JsonArray(used+JsonPrimitive(key)))
        }
        else -> error("Этот предмет нельзя применить.")
    }
    val entries = actor.entries.change(row,row.set("count" to JsonPrimitive(count-1)))
    return effectPatches(next,changes,delta)+redPatch("inventory",actor.inventory.set("entries" to entries))
}

fun RedHealth.endEffect(uid: String,success: Boolean): List<SheetPatch> {
    val row = conditions.findUid(uid)
    require(row.text("phase")=="primary")
    val key = row.text("key")
    val next = conditions.filterNot { it.text("uid")==uid }.toMutableList()
    if (!success && next.none { it.text("key")==key && it.text("phase")=="secondary" }) next+=buildJsonObject {
        put("uid",Uuid.random().toString());put("key",key);put("name",row.text("name"))
        put("phase","secondary");put("duration","До лечения зависимости")
    }
    val restored = if (success && key=="drug-black-lace") row["humanityLoss"].number() else 0
    return effectPatches(health,next,restored)
}
