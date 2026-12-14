package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Same fields and units as the Vue spell catalogue, without roll or slot side effects. */
data class SpellPresentation(
    val level:String, val time:String, val condition:String, val range:String, val duration:String,
    val components:String, val material:String, val concentration:Boolean,val ritual:Boolean,
    val description:String, val classes:List<Long>,
) {
    val parameters get() = listOf("Время" to time,"Дистанция" to range,"Длительность" to duration,
        "Компоненты" to components).filter { it.second.isNotBlank() }
    val traits get() = listOfNotNull("Концентрация".takeIf { concentration },"Ритуал".takeIf { ritual })
}

private val actionLabels=mapOf("action" to "Действие","bonus_action" to "Бонусное действие","reaction" to "Реакция",
    "free" to "Свободное действие","special" to "Особое действие","timed" to "Требует времени")
private val units=mapOf("rounds" to "раунд.","minutes" to "мин.","hours" to "ч.","days" to "дн.")
private val areas=mapOf("sphere" to "Сфера","radius" to "Радиус","cone" to "Конус","line" to "Линия",
    "cube" to "Куб","cylinder" to "Цилиндр","hemisphere" to "Полусфера")
private val distances=mapOf("touch" to "Касание","sight" to "Видимость","unlimited" to "Без ограничений")
private val prefix=Regex("""^(?:(?:Концентрация|Ритуал)\s*,\s*)+""",RegexOption.IGNORE_CASE)

private fun measure(value:String,unit:String):String {
    val n=value.toIntOrNull() ?: 0
    val label=when {
        unit!="miles" -> "фт."
        n%100 in 11..14 -> "миль"
        n%10==1 -> "миля"
        n%10 in 2..4 -> "мили"
        else -> "миль"
    }
    return value.ifBlank { "…" }+" "+label
}

fun spellPresentation(data:JsonObject):SpellPresentation {
    val level=data["lvl"].number(-1)
    val time=data["time"].objectValue()
    val duration=data.text("duration").trim()
    val range=data["range"].objectValue()
    val components=data["components"].objectValue()
    val parts=mapOf("v" to "В","s" to "С","m" to "М").filterKeys {
        components[it] !in listOf(null,JsonNull,JsonPrimitive(false),JsonPrimitive(""))
    }.values.joinToString(" · ")
    val material=(components["m"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    val timing=when(val kind=time.text("kind")) {
        "custom" -> time.text("text")
        in units -> time.text("value").ifBlank { "…" }+" "+units.getValue(kind)
        else -> actionLabels[kind] ?: data.text("time")
    }
    val shape=areas[range.text("shape")]
    val distance=when(val kind=range.text("kind")) {
        "custom" -> range.text("text")
        "ranged" -> measure(range.text("distance"),range.text("unit"))
        "self" -> if (shape==null) "На себя" else "От себя"
        else -> distances[kind] ?: data.text("range")
    }
    val area=if (shape!=null && range.text("kind")!="custom") shape+" "+measure(range.text("size"),range.text("area_unit")) else ""
    return SpellPresentation(
        when { level==0 -> "Заговор";level>0 -> "$level уровень";else -> "" },
        timing,time.text("condition").trim(),
        listOf(distance,area).filter(String::isNotBlank).joinToString(" · "),
        duration.replace(prefix,""),parts,material,
        data["concentration"]==JsonPrimitive(true), data["ritual"]==JsonPrimitive(true),
        data.text("description").ifBlank { data.text("desc") },
        data["classes"].arrayValue().mapNotNull { it.referenceId() }.distinct(),
    )
}
