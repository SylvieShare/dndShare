package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

private fun JsonObject.protection():Pair<String,String> {
    if (on("shield")) return signed(this["shield_bonus"].number(2)) to "к КД"
    if (!on("use_dex")) return text("ac") to "Без модификатора ЛОВ"
    val limit=text("dex_cap")
    return text("ac") to if (limit.isBlank()) "+ ЛОВ" else "+ ЛОВ, до +$limit"
}

internal fun CardData.equipmentSummary():CardSummary {
    val money=price()
    val weight=data.text("weight")
    val quantity=data["purchase_quantity"].number(1)
    val weightUnit=if (quantity>1) "фн. за $quantity шт." else "фн."
    val armor=data["armor"].objectValue()
    val gear=kind==2L || kind==14L || kind==10L
    val left=mutableFacts {
        when(kind) {
            1L->{
                val main = weaponDamage().firstOrNull()
                fact("Урон", main?.formula ?: "Особое", Mark.Action, main?.type.orEmpty(), strong = true)
                weaponDamage("universe_attacks").firstOrNull()?.let {
                    fact("Двумя руками", it.formula, Mark.Power, it.type.takeUnless { type -> type == main?.type }.orEmpty(), strong = true)
                }
                fact("Категория",if (data.on("is_military")) "Воинское" else "Простое",Mark.Range,
                    if (data.on("is_long_range")) "Дальнобойное" else "Ближний бой")
                val range=listOf(data.text("range_min"),data.text("range_max")).filter(String::isNotEmpty)
                fact("Дистанция",range.joinToString(" / ").unit("фт."),Mark.Range)
            }
            12L->{
                val (score,rule)=armor.protection()
                fact("Класс доспеха",score,Mark.Armor,rule,true)
                fact("Категория",option("category").removeSuffix(" доспех"),Mark.Info)
            }
            13L->{
                fact("Категория",option("category"),Mark.Move)
                val move=data["movement"].objectValue()
                val unit=when(move.text("unit")) { "feet"->"фт."; "mph","miles_per_hour"->"миль/ч";else->move.text("unit") }
                fact("Скорость",move.text("value").unit(unit),Mark.Move)
            }
            19L->fact("Вид предмета",option("type").replaceFirstChar { it.uppercase() },Mark.Magic)
            14L->fact("Категория",option("category"),Mark.Info)
            10L->fact("Лечение",data["usable"].objectValue().text("healing").replace('d','к'),Mark.Health)
        }
        val rarity=data["rarity"].number(-1)
        if(rarity>=0) fact("Редкость",word(23,rarity.toLong()).ifBlank {
            listOf("Обычный","Необычный","Редкий","Очень редкий","Легендарный","Артефакт").getOrNull(rarity).orEmpty()
        },Mark.Star)
    }
    val right=mutableFacts {
        fact("Стоимость",money,Mark.Cost)
        fact("Вес",weight,Mark.Weight,weightUnit,true)
    }
    val bottom=mutableFacts {
        when(kind) {
            1L -> {
                val proficiency = weaponLabels("required_weapon_proficiencies", 4)
                fact("Подходящее владение · любое", proficiency.joinToString(" или ").ifBlank { "Владеют все" }, Mark.Star)
                fact("Свойства", weaponLabels("tags", 14).joinToString(" · ").ifBlank { "Нет особых свойств" }, Mark.Info)
            }
            12L->{
                fact("Владение",names("required_armor_proficiency",3),Mark.Star)
                fact("Сила",data.text("strength_required").takeUnless { it.isBlank() || it=="0" } ?: "Без требования",Mark.Power)
                fact("Скрытность",if (data.on("stealth_disadvantage")) "Помеха" else "Без помехи",Mark.Vision)
            }
            13L->{
                val cap=data["capacity"].objectValue()
                fact("Грузоподъёмность",cap.text("carrying_lb").unit("фн."),Mark.Weight)
                fact("Пассажиры",cap.text("passengers"),Mark.Info)
            }
            19L->{
                fact("Настройка",when(data.text("attunement")) {
                    "none"->"Без настройки"
                    "required"->"Требуется"
                    else->option("attunement")
                },Mark.Link)
                fact("Свойства действуют",when(data.text("activation")){
                    "equipped"->"При экипировке"
                    "carried"->"В инвентаре"
                    else->option("activation")
                },Mark.Effect)
            }
            14L->fact("Владение",names("required_tool_proficiencies",5),Mark.Star)
        }
    }
    val skip=buildSet {
        addAll(setOf("cost","weight","rarity"))
        if (kind==1L) addAll(setOf("is_military","is_long_range","range_min","range_max",
            "attacks","universe_attacks","tags","required_weapon_proficiencies"))
        if (kind in setOf(12L,13L,14L)) add("category")
        if (kind==12L) addAll(setOf("strength_required","stealth_disadvantage"))
        if (kind==19L) addAll(setOf("type","activation","attunement"))
    }
    return CardSummary(left,if(gear) emptyList() else right,if(gear) right+bottom else bottom,covered=skip)
}

private val redLabels=mapOf(
    "standard" to "Обычное","poor" to "Низкое","excellent" to "Высокое","head" to "Голова","body" to "Тело",
    "mall" to "Торговый центр","clinic" to "Клиника","hospital" to "Госпиталь","notApplicable" to "Не требуется",
    "fashionware" to "Стилевые","cyberwareInternal" to "Внутренние","cyberwareExternal" to "Внешние",
    "neuralWare" to "Нейроимпланты","cyberEye" to "Кибероптика","cyberAudioSuite" to "Кибераудио",
    "cyberArm" to "Киберрука","cyberLeg" to "Кибернога","borgware" to "Боргирование",
    "booster" to "Усиление","defender" to "Защита","attacker" to "Атака",
)
internal fun redDisplay(value:String)=redLabels[value] ?: value

internal fun CardData.redSummary():CardSummary {
    val facts=data["facts"].objectValue()
    val kind=data.text("red_kind")
    val bottom=mutableFacts {
        if (kind !in setOf("role","criticalInjury")) {
            val n=facts["quantity"].number(1)
            fact("Стоимость",facts.text("price").unit("€$"),Mark.Cost,if(n>1) "за $n шт." else "")
        }
        fact("Аренда",facts.text("rent").unit("€$"),Mark.Cost)
        fact("В месяц",facts.text("monthlyCost").unit("€$"),Mark.Cost)
        fact("Ранг",facts.text("startingRank"),Mark.Level)
        fact("Установка",redDisplay(facts.text("surgery")),Mark.Effect)
        fact("Защита тела",facts.text("bodySP"),Mark.Armor)
        fact("Время",facts.text("hours").unit("ч."),Mark.Time)
        fact("Скорость",facts.text("move"),Mark.Move)
    }
    return CardSummary(bottom=bottom,compact=bottom.isEmpty(),covered=setOf("red_key","red_kind","red_revision"))
}
