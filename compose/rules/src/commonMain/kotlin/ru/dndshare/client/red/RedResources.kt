package ru.dndshare.client.red

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

/** Show old values faithfully even when changed equipment has lowered the
 * cap. Only an explicit edit may bring a stored resource back into range. */
data class RedResource(
    val key:String,val label:String,val current:Int,val range:IntRange,
    val detail:String="",val notice:String="",val limitKnown:Boolean=true,
) {
    fun edit(next:Int):SheetPatch {
        require(limitKnown) { "Обновите справочник имплантов." }
        require(next in range) { "Допустимый диапазон от "+range.first+" до "+range.last+"." }
        return SheetPatch(path=sheetPath("values",key,"current"),value=JsonPrimitive(next))
    }
}

fun RedHealth.resources():List<RedResource> {
    val values=actor.values
    val psyche=RedImplants(actor)
    val luck=values["luck"].objectValue()["current"].number()
    val maxLuck=values["stats"].objectValue()["LUCK"].number().coerceIn(0,100)
    return listOf(
        RedResource("health","Здоровье",current,0..stats.maximum,
            "из "+stats.maximum+" · "+stats.condition.lowercase(),when {
                dead -> "Персонаж погиб"
                current<=0 -> "−4 к действиям · проверка смерти"
                stats.penaltyForWounds==2 -> "−2 к действиям"
                else -> ""
            }),
        RedResource("humanity","Человечность",psyche.current,-1000..psyche.cap,
            "Максимум "+psyche.cap+" · EMP "+stats.score("EMP"),
            if (psyche.current<0) "Киберпсихоз · решение ведущего" else "",psyche.known),
        RedResource("luck","Удача",luck,0..maxLuck),
    )
}
