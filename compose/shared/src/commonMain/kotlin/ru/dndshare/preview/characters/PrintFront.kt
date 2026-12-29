package ru.dndshare.preview.characters

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*

internal data class PrintModel(
    val name:String,val sections:List<PrintSection>,val front:DndFront?=null,
    val portraitUrl:String?=null,val portraitLayout:PortraitLayout=PortraitLayout.Fantasy,
    val sharedVersion:Long?=null,
)
internal data class PrintedStat(val title:String,val score:Int,val modifier:String,val save:String,val trained:Boolean)
internal data class PrintedSkill(val name:String,val bonus:String,val rank:Int)
internal data class DndFront(
    val identity:List<Pair<String,String>>, val stats:List<PrintedStat>, val metrics:List<Pair<String,String>>,
    val hp:Int,val maximum:Int,val temp:Int,val dice:String,val successes:Int,val failures:Int,
    val passive:Int,val skills:List<PrintedSkill>,val attacks:List<Pair<String,String>>,
)

internal fun dndFront(derived: DndDerivedValues): DndFront {
    val sheet=derived.sheet
    val values=sheet.values
    val level=values["lvl"].objectValue()["level"].number(1)
    val classes=values["classes"].arrayValue().filterIsInstance<JsonObject>()
    fun name(value: JsonElement?) = derived.items[value.referenceId()]?.name ?: value.objectValue().label()
    val identity=listOf(
        "Класс и уровень" to classes.joinToString(" / ") {
            val current=if (classes.size==1) level else it["level"].number(1)
            "${name(it)}, $current ур."
        }.ifBlank { "$level ур." },
        "Раса" to name(values["race"]),
        "Предыстория" to name(values["background"]).ifBlank { values.text("person_origin") },
        "Мировоззрение" to values.text("person_alignment"),
    )
    val checks=creationStats.associateWith { derived.checks(it) }
    val stats=creationStats.mapIndexed { i,stat ->
        val score=derived.score(stat)
        val save=checks.getValue(stat).save
        PrintedStat(statTitles[i],score,signed(derived.metrics.stats.getValue(stat).modifier),signed(save.bonus),save.proficiencyRank>0)
    }
    val rows=checks.values.flatMap { it.skills }
    val passive=derived.metrics.stats.getValue("WIS").skills.getValue("10").passive
    val skills=rows.map { PrintedSkill(it.title,signed(it.bonus),it.proficiencyRank) }
    val hp=values["hp"].objectValue()
    val dice=hp["hitDice"].arrayValue().filterIsInstance<JsonObject>().joinToString(" · ") {
        val total=it["total"].number()
        val left=(total-it["used"].number()).coerceAtLeast(0)
        "$left / $total " + it.text("die")
    }
    val attacks=values["weapon"].arrayValue().filterIsInstance<JsonObject>().map { entry ->
        val view=weaponReadout(sheet,entry,derived.items,derived.metadata)
        if (view==null) entry.label().ifBlank { "Атака" } to "Нет данных справочника"
        else {
            val types=(view.parts+view.twoHanded).map { it.type }.filter(String::isNotBlank).distinct()
            val damage=if(view.twoHanded.isEmpty())view.expression()
                else view.expression()+" / "+view.expression(versatile=true)+" (двумя руками)"
            val range=view.range.takeIf { it.isNotBlank() }?.let { "$it фт." }.orEmpty()
            val details=listOf(signed(view.attack),damage,types.joinToString(", "),range,view.properties.joinToString(", "))
            view.item.name to details.filter(String::isNotBlank).joinToString(" · ")
        }
    }
    val metrics=listOf("Класс доспеха" to derived.armor.total.toString(),"Инициатива" to signed(derived.initiativeScore()),
        "Скорость" to (derived.speed().toString()+" фт."),"Бонус мастерства" to signed(derived.proficiency))
    return DndFront(identity,stats,metrics,hp["current"].number(),derived.hpMaximum(),hp["temp"].number(),dice,
        hp["ds_success"].number(),hp["ds_failure"].number(),passive,skills,attacks)
}

internal fun proficiencyMark(rank:Int) = when {
    rank>=2 -> "◉"
    rank>0 -> "●"
    else -> "○"
}

internal fun saveMarks(amount:Int) = (1..3).joinToString(" ") { if (it<=amount) "●" else "○" }
