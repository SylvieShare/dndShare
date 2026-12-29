package ru.dndshare.client.red

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class RedHealthChange(
    val hpLoss: Int, val protection: Int, val wear: Int, val edits: List<SheetPatch>,
    val remaining: Int, val penetrating: Int, val deflected: Int, val criticalInjury: Boolean,
)

class RedHealth(val actor: RedPlay,val stats: RedModifiers) {
    val health = actor.values["health"].objectValue()
    val current = health["current"].number()
    val dead = health["dead"]==JsonPrimitive(true)
    private val combat = actor.values["combat"].objectValue()
    private val implants = actor.values["cyberware"].objectValue().records("installations")
    val injuries = health.records("injuries")
    val conditions = health.records("conditions")

    private fun protection(row: JsonObject,location: String,implanted: Boolean): Int =
        if (implanted || row["equipped"]==JsonPrimitive(true)) actor.layerProtection(row,location,implanted) else 0

    fun armor(location: String): Int {
        fun best(rows: List<JsonObject>,implant: Boolean) = rows.maxOfOrNull {
            protection(it,location,implant)-it["ablation"].objectValue()[location].number()
        } ?: 0
        return maxOf(0,best(actor.entries,false),best(implants,true))
    }

    val headMultiplier get() = if (injuries.any { it.text("key")=="criticalinjury-cracked-skull" }) 3 else 2

    /** Mirrors the RED document rules. Apply armor, conditions and HP in a single sheet edit. */
    fun damage(amount: Int,location: String,mode: String,wear: Int,critical: Boolean,nonlethal: Boolean): RedHealthChange {
        require(amount in 0..100000 && location in setOf("body","head") && wear in 0..10)
        val resistance = when(mode) {
            "ignore" -> 0
            "half" -> (armor(location)+1)/2
            "full" -> armor(location)
            else -> throw IllegalArgumentException("Проверьте режим защиты.")
        }
        val guard = actor.roles.firstOrNull { it.text("key")=="solo" }?.get("choices").objectValue()["damageDeflection"].number()
        val use = amount>0 && guard>0 && mode!="ignore" && combat["damageDeflectionUsed"]!=JsonPrimitive(true)
        val remainder = (amount-(if(use) guard else 0)-resistance).coerceAtLeast(0)
        val factor = if (location=="head") headMultiplier else 1
        val loss = remainder*factor + if (critical && !nonlethal) 5 else 0
        val left = (current-loss).coerceAtLeast(if(nonlethal) minOf(1,current) else 0)
        val ablation = if (remainder>0 && mode!="ignore" && !nonlethal) wear else 0
        val edits = mutableListOf<SheetPatch>()
        if (use) edits+=redPatch("combat",combat.set("damageDeflectionUsed" to JsonPrimitive(true)))
        if (loss>0) {
            val next = health.set("current" to JsonPrimitive(left),"stabilized" to JsonPrimitive(false))
            edits+=redPatch("health",if(current>0) next else next.set("deathSavePenalty" to JsonPrimitive(health["deathSavePenalty"].number()+1)))
        }
        if (ablation>0) {
            fun adjust(key: String,field: String,rows: List<JsonObject>,implant: Boolean) {
                val changed = rows.map { row ->
                    if (protection(row,location,implant)<=0) row else {
                        val before = row["ablation"].objectValue()
                        row.set("ablation" to before.set(location to JsonPrimitive(before[location].number()+ablation)))
                    }
                }
                if (rows!=changed) edits+=redPatch(key,actor.values[key].objectValue().set(field to JsonArray(changed)))
            }
            adjust("inventory","entries",actor.entries,false)
            adjust("cyberware","installations",implants,true)
        }
        return RedHealthChange(loss,resistance,ablation,edits,left,remainder,
            if (use) minOf(amount,guard) else 0, !nonlethal && (critical || (current<=0 && loss>0)))
    }

    fun revive(amount: Int): List<SheetPatch> {
        require(dead && amount in 1..stats.maximum) { "Проверьте состояние и количество хитов." }
        return listOf(redPatch("health",health.set("current" to JsonPrimitive(amount),
            "dead" to JsonPrimitive(false),"deathSavePenalty" to JsonPrimitive(0))))
    }

    fun stabilize(): List<SheetPatch> {
        require(!dead) { "Персонаж погиб." }
        return listOf(redPatch("health",health.set("current" to JsonPrimitive(maxOf(1,current)),
            "stabilized" to JsonPrimitive(true),"deathSavePenalty" to JsonPrimitive(0))))
    }

    fun recover(days: Int): List<SheetPatch> {
        require(days in 1..365 && !dead && current>0 && health["stabilized"]==JsonPrimitive(true)) {
            "Сначала стабилизируйте персонажа."
        }
        val rate = if (implants.any { it.text("key")=="cyberware-enhanced-antibodies" && it["disabled"]!=JsonPrimitive(true) }) 2 else 1
        val extra = if (conditions.any { it.text("key")=="pharma-antibiotic" }) 2 else 0
        val restored = minOf(stats.maximum,current+(stats.score("BODY")*rate+extra)*days)
        val used = health["medicineUsed"].arrayValue().filter { it==JsonPrimitive("pharma-surge") }
        return listOf(redPatch("health",health.set("current" to JsonPrimitive(restored),"medicineUsed" to JsonArray(used))))
    }

    fun newTurn() = listOf(redPatch("combat",combat.set(
        "spotWeaknessUsed" to JsonPrimitive(false),"damageDeflectionUsed" to JsonPrimitive(false))))

    fun startSession() = listOf(redPatch("luck",actor.values["luck"].objectValue().set(
        "current" to JsonPrimitive(actor.values["stats"].objectValue()["LUCK"].number()))))

    fun injury(item: CatalogueItem): List<SheetPatch> {
        require(actor.catalogue[item.redKey]?.id==item.id && item.redKind=="criticalInjury")
        require(injuries.none { it.text("key")==item.redKey }) { "Такая травма уже есть." }
        val row = buildJsonObject { put("uid",Uuid.random().toString());put("key",item.redKey);put("itemId",item.id) }
        return listOf(redPatch("health",health.set("injuries" to JsonArray(injuries+listOf(row)))))
    }

    fun clear(field: String,uid: String): List<SheetPatch> {
        require(field in setOf("injuries","conditions"))
        val rows=health.records(field)
        return listOf(redPatch("health",health.set(field to rows.change(rows.findUid(uid),null))))
    }
}
