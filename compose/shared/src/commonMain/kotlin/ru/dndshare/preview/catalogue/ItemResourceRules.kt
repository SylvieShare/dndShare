package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal enum class StockMode(val field:String,val label:String) {
    Initial("initial_charges","Начальный запас"),
    Stat("max_use_stat","От характеристики"),
    Level("max_use_level_multiplier","За уровень"),
    Scaling("max_use_scaling","По таблице развития"),
    Manual("manual_size","Указать на листе"),
    Fixed("max_use","Постоянное число"),
    None("","Без ресурса")
}

internal val stockFields = StockMode.entries.map { it.field }.filter(String::isNotEmpty).toSet() +
    setOf("max_use_stat_multiplier","max_use_min","max_use_bonus","resource_color","rollback_short_rest",
        "short_rest_recovery","rollback_short_rest_level","short_rest_recovery_level","rollback_long_rest","dawn_recovery")
private val restFields = setOf("rollback_short_rest","short_rest_recovery","rollback_short_rest_level","short_rest_recovery_level")
private val capacityFields = stockFields - restFields - setOf("rollback_long_rest","resource_color","dawn_recovery")

internal fun JsonObject.stockMode() = StockMode.entries.firstOrNull { mode ->
    when (mode) {
        StockMode.Manual,StockMode.Scaling -> this[mode.field]==JsonPrimitive(true)
        StockMode.Initial -> this[mode.field] is JsonObject
        StockMode.None -> false
        else -> mode.field in this && this[mode.field]!=JsonNull
    }
} ?: StockMode.None

internal fun stockModeChange(row:JsonObject,mode:StockMode):JsonObject {
    if (mode==row.stockMode()) return row
    if (mode==StockMode.None) return JsonObject(row-stockFields)
    val next=(row-capacityFields).toMutableMap()
    when(mode) {
        StockMode.Initial -> next[mode.field]=buildJsonObject { put("mode","roll");put("formula","1к8+1") }
        StockMode.Stat -> next[mode.field]=JsonPrimitive("")
        StockMode.Level -> next[mode.field]=JsonPrimitive(1)
        StockMode.Fixed,StockMode.Manual -> {
            next["max_use"]=row["max_use"]?.takeUnless { it==JsonNull } ?: JsonPrimitive(1)
            if (mode==StockMode.Manual) next["manual_size"]=JsonPrimitive(true)
        }
        StockMode.Scaling -> next[mode.field]=JsonPrimitive(true)
        StockMode.None -> Unit
    }
    if (mode in setOf(StockMode.Stat,StockMode.Level)) {
        for (key in listOf("max_use_min","max_use_bonus")) row[key]?.let { next[key]=it }
    }
    return JsonObject(next)
}

internal fun shortRestChange(row:JsonObject,mode:String):JsonObject {
    val next=(row-restFields).toMutableMap()
    if (mode=="full") next["rollback_short_rest"]=JsonPrimitive(true)
    if (mode=="partial") next["short_rest_recovery"]=JsonPrimitive(1)
    return JsonObject(next)
}

internal fun itemStocks(data:JsonObject):List<Pair<String,String>> {
    val rows=data.objectRows("use_resources")
    if (rows.isEmpty()) return if (data.hasMainResource()) listOf("" to "Основные заряды") else emptyList()
    return rows.filter { it.text("key").isNotBlank() }.map { it.text("key") to it.rowName().ifBlank { it.text("key") } }
}

internal fun stockDefaults(row:JsonObject,owner:JsonObject):JsonObject {
    val key=itemStocks(owner).singleOrNull()?.first.orEmpty()
    return if (key.isEmpty() || row.text("resource_key").isNotBlank()) row else JsonObject(row+("resource_key" to JsonPrimitive(key)))
}

internal fun stockIssue(data:JsonObject):String? {
    val separate=data.objectRows("use_resources")
    if (data["initial_charges"] is JsonObject && separate.isNotEmpty())
        return "Начальный запас нельзя совмещать с отдельными ресурсами."
    for (row in listOf(data)+separate) {
        val label=row.text("title").ifBlank { "Ресурс" } + " · "
        val initial=row["initial_charges"].objectValue()
        when (row.stockMode()) {
            StockMode.Initial -> when (initial.text("mode")) {
                "fixed" -> if (initial["value"].number(-1) !in 0..100) return label + "укажите запас от 0 до 100."
                "roll" -> if (runCatching { chargeRange(initial.text("formula")) }.isFailure)
                    return label + "все результаты начального броска должны быть от 0 до 100."
                else -> return label + "выберите способ определения запаса."
            }
            StockMode.Level -> if (row["max_use_level_multiplier"].number()<=0) return label + "укажите число использований за уровень."
            StockMode.Stat -> if ((row["max_use_stat"].referenceId() ?: 0L)<=0L) return label + "выберите характеристику."
            StockMode.Scaling -> if (data.objectRows("scaling").none { it["uses"]?.let { v -> v!=JsonNull }==true })
                return label + "задайте использования в развитии с уровнем."
            StockMode.Fixed,StockMode.Manual -> if (row["max_use"].number(-1)<0) return label + "укажите максимум от нуля."
            else -> Unit
        }
        val dawn=row["dawn_recovery"].objectValue()
        if (dawn.text("mode")=="roll" && !validDawnFormula(dawn.text("formula")))
            return label + "проверьте формулу восстановления на рассвете."
        if (row["short_rest_recovery"]?.let { it!=JsonNull }==true && row["short_rest_recovery"].number()<1)
            return label + "укажите число восстанавливаемых использований."
    }
    val keys=itemStocks(data).map { it.first }.toSet()
    val last=data["last_charge"] as? JsonObject
    if (last!=null) {
        if (last.text("resource_key") !in keys) return "Последний заряд · выберите доступный ресурс."
        if (!lastChargeRuleValid(last)) return "Последний заряд · проверьте кость, границу и последствие."
    }
    for ((i,use) in data.objectRows("confirmed_uses").withIndex()) {
        val label="Применение №" + (i+1) + " · "
        if (use.text("title").isBlank() || use.text("key").isBlank()) return label + "укажите название и ключ."
        if (use.text("confirm_label").isBlank()) return label + "укажите результат для списания заряда."
        if (use.text("resource_key") !in keys) return label + "выберите доступный ресурс."
        if (use["resource_cost"].number() !in 1..100) return label + "расход должен быть от 1 до 100."
        if (use["cooldown_dawns"]?.let { it!=JsonNull }==true && use["cooldown_dawns"].number(-1) !in 0..100)
            return label + "ожидание должно быть от 0 до 100 рассветов."
    }
    val options=data["usable"].objectValue().objectRows("choices")
    if (options.any { it.text("key").isBlank() || it.text("key").encodeToByteArray().size>100 } ||
        options.distinctBy { it.text("key") }.size!=options.size) return "Варианты применения · нужны разные ключи до 100 байт."
    return null
}
