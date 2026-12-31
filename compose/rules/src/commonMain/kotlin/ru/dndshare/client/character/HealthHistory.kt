package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun normalizedHpMaximum(raw: JsonElement?): JsonObject =
    if (raw is JsonObject)
        JsonObject(
            raw +
                mapOf(
                    "base" to JsonPrimitive(raw["base"].number().coerceAtLeast(0)),
                    "bonuses" to JsonArray(raw["bonuses"].arrayValue()),
                )
        )
    else
        buildJsonObject {
            put("base", raw.number().coerceAtLeast(0))
            put("bonuses", JsonArray(emptyList()))
        }

fun appendHealthHistory(hp: JsonObject, entry: JsonObject): JsonArray {
    val history = hp["history"].arrayValue().toMutableList()
    val remaining =
        normalizedHpMaximum(hp["max"])["base"].number() -
            history.sumOf { it.objectValue()["gain"].number() }
    if (remaining != 0)
        history.add(
            buildJsonObject {
                put("kind", "untracked")
                put("gain", remaining)
            }
        )
    history.add(entry)
    return JsonArray(history)
}

data class HealthContribution(val label:String,val source:String,val amount:Int,val item:CatalogueItem?=null,val untracked:Boolean=false)

fun DndDerivedValues.healthHistory():List<HealthContribution> = buildList {
    val hp=sheet.values["hp"].objectValue()
    val maximum=normalizedHpMaximum(hp["max"])
    val history=hp["history"].arrayValue().filterIsInstance<JsonObject>()
    for (entry in history) {
        val gain=entry["gain"].number()
        when (entry.text("kind")) {
            "level" -> {
                val name=entry.text("className").ifBlank { items[entry["classId"].referenceId()]?.name ?: "Класс" }
                val rank=entry.text("classLevel")
                val level=entry.text("level")
                add(HealthContribution(name+if (rank.isBlank()) "" else " · $rank ур.",
                    if (level.isBlank()) "" else "Уровень персонажа $level",gain))
            }
            "manual" -> add(HealthContribution("Ручная корректировка","",gain))
            else -> add(HealthContribution("База без истории","",gain,untracked=true))
        }
    }
    val remainder=maximum["base"].number()-history.sumOf { it["gain"].number() }
    if (remainder!=0 || history.isEmpty()) add(HealthContribution("База без истории","",remainder,untracked=true))
    for (raw in maximum["bonuses"].arrayValue()) {
        val bonus=raw.objectValue()
        add(HealthContribution(bonus.text("name").ifBlank { bonus.text("title").ifBlank { "Бонус" } },
            bonus.bonusOrigin().ifBlank { "Ручной бонус" },bonus["value"].number(raw.number())))
    }
    for ((owner,rule,_,level) in ownedFeatureRules(sheet,items,"hp_bonuses")) {
        val amount=rule["base"].number()+rule["per_level"].number()*level
        if (amount==0) continue
        val kind=if (owner.item.typeId==19L) "Предмет" else "Способность"
        add(HealthContribution(rule.text("title").ifBlank { owner.item.name },
            "$kind · "+owner.item.name,amount,owner.item))
    }
    val total=sumOf { it.amount }
    if (total<0) add(HealthContribution("Минимум хитов — 0","",-total))
}
