package ru.dndshare.client.red

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

fun roleCosts(role: String) = when (role) {
    "solo" -> mapOf("damageDeflection" to 2, "fumbleRecovery" to 4, "initiative" to 1,
        "precisionAttack" to 3, "spotWeakness" to 1, "threatDetection" to 1)
    "tech" -> mapOf("field" to 1, "upgrade" to 1, "fabrication" to 1, "invention" to 1)
    "medtech" -> mapOf("surgery" to 1, "pharmaceuticals" to 1, "cryosystem" to 1)
    else -> emptyMap()
}

val redRoleLabels = mapOf(
    "damageDeflection" to "Снижение урона", "fumbleRecovery" to "Восстановление", "initiative" to "Инициатива",
    "precisionAttack" to "Точность", "spotWeakness" to "Слабое место", "threatDetection" to "Обнаружение угроз",
    "field" to "Полевая работа", "upgrade" to "Улучшение", "fabrication" to "Производство", "invention" to "Изобретение",
    "surgery" to "Хирургия", "pharmaceuticals" to "Фармацевтика", "cryosystem" to "Криосистемы",
)

/** The wizard and the live sheet share prices and rank caps. Only drafts may
 * shorten their ordered recipe list when pharmaceuticals is reduced. */
class RedAllocation private constructor(
    private val type:String, private val rank:Int, private val choices:JsonObject, val creating:Boolean,
) {
    val costs=roleCosts(type)
    val budget=if (type=="tech") rank*2 else rank
    private val spent=costs.entries.sumOf { (key,cost)->choices[key].number().toLong()*cost }
    val remaining=(budget-spent).coerceIn(Int.MIN_VALUE.toLong(),Int.MAX_VALUE.toLong()).toInt()
    val recipes=choices["knownRecipes"].arrayValue()
    fun value(key:String)=choices[key].number()
    fun cap(key:String)=when {
        key=="fumbleRecovery" -> minOf(1,rank)
        type=="medtech" -> minOf(5,rank)
        else -> rank
    }
    fun range(key:String):IntRange {
        val n=value(key)
        val floor=if (key=="pharmaceuticals" && !creating) minOf(n,recipes.size) else 0
        val ceiling=(n.toLong()+remaining/costs.getValue(key)).coerceIn(0L,cap(key).toLong()).toInt()
        return floor.coerceIn(0,ceiling)..ceiling
    }
    val issue:String? get()=when {
        costs.keys.any { value(it) !in 0..cap(it) } -> "Неверный ранг способности роли."
        spent>budget -> "Превышен бюджет роли."
        type=="medtech" && recipes.size>value("pharmaceuticals") -> "Сначала уберите лишние рецепты."
        type=="medtech" && recipes.distinct().size!=recipes.size -> "Рецепты не должны повторяться."
        else -> null
    }
    fun change(key:String,points:Int):JsonObject {
        require(key in costs && points in 0..cap(key))
        val fields=choices.toMutableMap()
        fields[key]=JsonPrimitive(points)
        if (creating && key=="pharmaceuticals") fields["knownRecipes"]=JsonArray(recipes.take(points))
        val next=JsonObject(fields)
        val error=RedAllocation(type,rank,next,creating).issue
        require(error==null) { error.orEmpty() }
        return next
    }

    companion object {
        fun draft(type:String,choices:JsonObject)=RedAllocation(type,4,choices,true)
        fun sheet(role:JsonObject)=RedAllocation(role.text("key"),role["rank"].number().coerceIn(0,10),
            role["choices"].objectValue(),false)
    }
}
