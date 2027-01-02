package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Same fields and units as the Vue spell catalogue, without roll or slot side effects. */
data class SpellPresentation(
    val level:String, val time:String, val timeKind:String, val condition:String, val range:String, val duration:String,
    val componentKinds:List<SpellComponent>, val materialRequirement:SpellMaterialRequirement?,
    val concentration:Boolean,val ritual:Boolean,
    val description:String, val classes:List<Long>,
) {
    val components get() = componentKinds.joinToString(" · ") { it.letter }
    val material get() = materialRequirement?.description.orEmpty()
    val parameters get() = listOf("Время" to time,"Дистанция" to range,"Длительность" to duration,
        "Компоненты" to components).filter { it.second.isNotBlank() }
    val traits get() = listOfNotNull("Концентрация".takeIf { concentration },"Ритуал".takeIf { ritual })
}

enum class SpellComponent(val key: String, val letter: String, val label: String) {
    Verbal("v","В","Вербальный компонент: магические слова"),
    Somatic("s","С","Соматический компонент: жесты свободной рукой"),
    Material("m","М","Материальный компонент"),
}

private val areas=mapOf("sphere" to "Сфера","radius" to "Радиус","cone" to "Конус","line" to "Линия",
    "cube" to "Куб","cylinder" to "Цилиндр","hemisphere" to "Полусфера")
private val distances=mapOf("touch" to "Касание","sight" to "Видимость","unlimited" to "Без ограничений")
private val prefix=Regex("""^(?:(?:Концентрация|Ритуал)\s*,\s*)+""",RegexOption.IGNORE_CASE)
private val castingKinds=listOf("action","bonus_action","reaction","free","special").associateBy(::featureActionLabel)

private fun JsonElement?.isSpellComponent(): Boolean = when(this) {
    null,JsonNull -> false
    is JsonPrimitive -> if (isString) content.isNotEmpty() else booleanOrNull ?: (doubleOrNull != 0.0)
    else -> true
}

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
    val parts=SpellComponent.entries.filter { components[it.key].isSpellComponent() }
    val material=components["m"]?.takeIf { SpellComponent.Material in parts }?.let {
        spellMaterialRequirement((it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content.orEmpty())
    }
    val timing=actionTimeLabel(data["time"],withCondition=false)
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
        timing,time.text("kind").ifBlank { castingKinds[timing].orEmpty() },time.text("condition").trim(),
        listOf(distance,area).filter(String::isNotBlank).joinToString(" · "),
        duration.replace(prefix,""),parts,material,
        data["concentration"]==JsonPrimitive(true), data["ritual"]==JsonPrimitive(true),
        data.text("description").ifBlank { data.text("desc") },
        data["classes"].arrayValue().mapNotNull { it.referenceId() }.distinct(),
    )
}
