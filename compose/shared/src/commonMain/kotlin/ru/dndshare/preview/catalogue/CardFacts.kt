package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal enum class Mark { Info,Health,Armor,Move,Level,Magic,Time,Range,Cost,Weight,Book,Choice,Link,Power,Effect,Star,Vision,Action }

internal data class Fact(val label:String,val value:String,val mark:Mark,val note:String="",val strong:Boolean=false)
internal data class CardSummary(
    val left:List<Fact> = emptyList(),val right:List<Fact> = emptyList(),val bottom:List<Fact> = emptyList(),
    val tags:List<String> = emptyList(),val attributes:List<Pair<String,Int>> = emptyList(),
    val covered:Set<String> = emptySet(),val compact:Boolean=false,
)

internal val abilityKeys=listOf("str","dex","con","int","wis","cha")
internal val abilityNames=listOf("СИЛ","ЛОВ","ТЕЛ","ИНТ","МДР","ХАР")
internal val ancestryTypes=setOf(8L,9L,16L,17L)
internal val talentTypes=setOf(3L,4L,7L,18L)
internal val equipmentTypes=setOf(1L,2L,10L,12L,13L,14L,19L)

internal class CardData(val item:CatalogueItem,val type:ItemType,val words:Map<String,List<Suggest>> = emptyMap()) {
    val data=item.data
    val kind=item.typeId
    val red=data.text("red_kind").isNotBlank() || kind in 20L..37L && data["facts"] is JsonObject
    val fields=type.fields.arrayValue().filterIsInstance<JsonObject>().associateBy { it.text("key") }
    val spell=if (kind==5L) spellPresentation(data) else null
    fun word(dictionary:Long,id:Long?):String=words[dictionary.toString()]?.find { it.id==id }?.value.orEmpty()
    fun names(key:String,dict:Long,source:JsonObject=data)=source[key].parts().mapNotNull { raw->
        word(dict,raw.referenceId()).ifBlank { raw.objectValue().label() }.takeIf(String::isNotBlank)
    }.distinct().joinToString(", ")
    fun option(key:String,source:JsonObject=data)=fields[key].objectValue().option(source.text(key))
    fun price():String {
        val cost=data["cost"].objectValue()
        val currency=cost["suggest_id"].referenceId()
        val coin=when(currency) {
            1L->"мм"; 2L->"см"; 3L->"зм"; 4L->"эм"; 5L->"пм"
            else->word(17,currency)
        }
        val value=cost["value"].scalar()
        val min=cost["min"].scalar()
        val max=cost["max"].scalar()
        val range=if (min.isNotEmpty() && max.isNotEmpty()) if(min==max) min else "$min–$max" else ""
        val amount=listOf(value,range).filter(String::isNotBlank).distinct().joinToString(" / ")
        return if (amount.isBlank()) data["cost"].scalar().ifBlank { data.text("price") } else "$amount $coin".trim()
    }
    fun summary():CardSummary=when {
        red->redSummary()
        kind==6L->creatureSummary()
        kind in ancestryTypes || kind==11L->originSummary()
        kind in equipmentTypes->equipmentSummary()
        kind==15L->effectSummary()
        else -> CardSummary(compact=true)
    }
}

internal fun mutableFacts(block:MutableList<Fact>.()->Unit)=buildList(block).filter { it.value.isNotBlank() }
internal fun MutableList<Fact>.fact(label:String,value:String,mark:Mark,note:String="",strong:Boolean=false) {
    if (value.isNotBlank()) add(Fact(label,value,mark,note,strong))
}
internal fun choiceCaption(value:JsonElement):String {
    val option=value.objectValue()
    return option.text("label").ifBlank { option.text("title") }.ifBlank {
        option.text("name")
    }.ifBlank { option.label() }.ifBlank { value.scalar() }
}

internal fun String.unit(suffix:String)=if(isBlank()) "" else "$this $suffix"
internal fun JsonObject.on(key:String)=this[key]==JsonPrimitive(true) || this[key]==JsonPrimitive(1)
internal fun shortAbilities(value:JsonElement?)=value.parts().mapNotNull {
    abilityNames.getOrNull(it.number()-1)
}.distinct().joinToString(", ")

private fun CardData.creatureSummary():CardSummary {
    val stat=data["stats"].objectValue()
    val identity=data["identity"].objectValue()
    val combat=data["combat"].objectValue()
    val left=mutableFacts {
        fact("Уровень опасности",combat.text("cr"),Mark.Level,combat.text("xp").unit("опыта"),true)
        fact("Класс доспеха",combat.text("ac"),Mark.Armor,combat.text("ac_note"),true)
    }
    val right=mutableFacts {
        fact("Хиты",combat.text("hp"),Mark.Health,combat.text("hp_formula").replace('d','к'),true)
        combat["proficiencyBonus"].scalar().toIntOrNull()?.let { fact("Бонус мастерства",signed(it),Mark.Star) }
        val speeds=combat["speed_opt"].arrayValue().filterIsInstance<JsonObject>()
        if (speeds.isEmpty()) fact("Скорость",combat.text("speed"),Mark.Move)
        else for(speed in speeds) {
            val name=when(val movement=speed.text("name").lowercase()) {
                "" -> "Пешком"
                "летая" -> "Полёт"
                "плавая" -> "Плавание"
                "лазая" -> "Лазание"
                "копая" -> "Копание"
                else -> movement
            }
            fact(name,speed.text("value"),Mark.Move,"фт.",true)
        }
    }
    val tags=listOfNotNull("Легендарный".takeIf { identity.on("is_legendary") },"Именной".takeIf { identity.on("named_npc") },
        names("creature_type",19,identity),names("size",18,identity),identity.text("alignment")).filter(String::isNotBlank)
    return CardSummary(left,right,tags=tags,attributes=abilityKeys.mapIndexedNotNull { i,k->
        stat[k].scalar().toIntOrNull()?.let { abilityNames[i] to it }
    },covered=setOf("stats","combat","identity"))
}

private fun CardData.originSummary():CardSummary {
    val job=kind==9L || kind==17L
    val left=mutableFacts {
        if (job) {
            fact("Кость хитов",data.text("hit_die").replace('d','к'),Mark.Health,"на каждом уровне",true)
            fact("Ключевые характеристики",shortAbilities(data["primary_abilities"]),Mark.Star)
        } else {
            val bonuses=data["asi"].arrayValue().mapNotNull {
                val line=it.objectValue()
                val code=abilityNames.getOrNull(line["ability"].number()-1) ?: return@mapNotNull null
                "$code "+signed(line["bonus"].number())
            }
            fact("Бонусы характеристик",bonuses.joinToString(", "),Mark.Star,strong=true)
            fact("Размер",data.text("size"),Mark.Info)
            fact("Навыки",names("skills",15),Mark.Star)
        }
    }
    val right=mutableFacts {
        fact("Спасброски",shortAbilities(data["saves"]),Mark.Armor)
        fact("Заклинательство",option("caster_progression"),Mark.Magic)
        fact("Скорость",data.text("speed").unit("фт."),Mark.Move)
        fact("Языки",names("languages",6),Mark.Book)
        fact("Характеристики",shortAbilities(data["ability_options"]),Mark.Star)
    }
    val extra=mutableFacts {
        for ((key,name) in listOf("subclasses" to "Подклассы","subraces" to "Подрасы")) {
            val n=data[key].arrayValue().size
            if (n>0) fact(name,n.toString(),Mark.Link)
        }
        data["subclass_level"].scalar().toIntOrNull()?.let { fact("Архетип","Выбор на $it ур.",Mark.Star) }
        fact("Особенность",data.text("feature"),Mark.Star)
    }
    return CardSummary(left,right,extra,covered=setOf("hit_die","primary_abilities","saves","size","speed","subclass_level","ability_options","caster_progression","feature"))
}

private fun CardData.effectSummary():CardSummary {
    val left=mutableFacts {
        fact("Эффект",option("polarity"),Mark.Effect)
        fact("Уровень",data.text("level"),Mark.Level)
    }
    val right=mutableFacts {
        if (data["duration"] is JsonObject) fact("Длительность",statusDurationLabel(data["duration"]),Mark.Time)
        fact("Наложение",option("stacking"),Mark.Link)
    }
    return CardSummary(left,right,tags=listOfNotNull("Концентрация".takeIf { data.on("concentration") }),
        covered=setOf("polarity","level","stacking","duration","concentration"))
}
