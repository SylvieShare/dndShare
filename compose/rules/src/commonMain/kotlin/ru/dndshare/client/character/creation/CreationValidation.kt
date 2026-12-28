package ru.dndshare.client.character.creation

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

fun creationErrors(context: CreationContext, step: Int): List<String> = buildList {
    val draft = context.draft
    if (step == 0 && draft.editionId <= 0) add("Выберите редакцию правил.")
    if (draft.template == "VTM20") {
        if (draft.name.isBlank()) add("Введите имя персонажа.")
        return@buildList
    }
    if (step == 1 && context.item("race") == null) add("Выберите происхождение.")
    if (step == 1 && context.children("subrace").isNotEmpty() && context.item("subrace") == null)
        add("Выберите разновидность происхождения.")
    if (
        step == 1 &&
            context.raceData.any { it["variants"].arrayValue().isNotEmpty() } &&
            draft.raceVariant.isBlank()
    )
        add("Выберите вариант происхождения.")
    if (step == 2 && context.item("charClass") == null) add("Выберите класс.")
    if (
        step == 2 &&
            context.item("charClass")?.data?.get("subclass_level").number(3) == 1 &&
            context.children("subclass").isNotEmpty() &&
            context.item("subclass") == null
    )
        add("Выберите подкласс.")
    if (step == 3 && context.item("background") == null) add("Выберите предысторию.")
    if (step == 3 && context.fixedOriginId != null && context.originFeat == null)
        add("Черта предыстории недоступна. Проверьте выбранные книги или измените предысторию.")
    if (step == 3 && context.backgroundGrants.missingEquipment)
        add("Часть снаряжения предыстории недоступна. Проверьте выбранные книги или возьмите золото.")
    if (step == 4) {
        if (draft.method != "point" && draft.assignments.values.distinct().size != draft.assignments.size)
            add("Одно значение нельзя назначить дважды.")
        if (draft.version == "2024") {
            val allowed = context.backgroundAbilityOptions()
            if (draft.backgroundAsi.any { (key, bonus) -> bonus !in 0..2 || (bonus > 0 && key !in allowed) })
                add("Бонус можно назначить только характеристикам предыстории.")
        }
        if (creationScores(draft).size != 6) add("Распределите все шесть характеристик.")
        if (draft.method == "point" && pointBuyRemaining(draft) < 0)
            add("Превышен бюджет 27 очков.")
        if (
            draft.version == "2024" &&
                draft.backgroundAsi.values.filter { it > 0 }.sorted() !in
                    listOf(listOf(1, 2), listOf(1, 1, 1))
        )
            add("Распределите прибавки предыстории: +2/+1 или +1/+1/+1.")
    }
    if (step == 5 && draft.name.isBlank()) add("Введите имя персонажа.")
    if (step == 4) {
        if (context.draft.version == "2024") {
            val origin = context.originFeat?.id
            if (
                origin != null &&
                    context.picked("feats").any { it.toLongOrNull() == origin } &&
                    context.items[origin]?.data?.get("repeatable") != JsonPrimitive(true)
            )
                add("Черта предыстории уже выбрана от происхождения. Выберите другую черту.")
        }
        val requirements = CreationFeatRequirements(context, creationEvaluation(context))
        for (feat in creationFeats(context)) requirements.check(feat).forEach { add(feat.name + ": " + it) }
    }
    creationChoices(context, step).mapNotNullTo(this) { it.issue(context) }
}

fun CreationChoice.issue(context: CreationContext): String? {
    if (waitingForChoice) return "$title · Сначала сделайте предыдущий выбор."
    val picked = context.picked(key)
    val invalid = picked.firstNotNullOfOrNull { invalidOptions[it] }
    if (invalid != null) return "$title · $invalid"
    if (picked.size != count || picked.distinct().size != count ||
        picked.any { value -> options.none { it.first == value } }) return "$title · Выберите $count."
    return null
}

fun CreationContext.backgroundAbilityOptions(): Set<String> {
    val allowed = item("background")?.data?.get("ability_options").arrayValue()
    return if (allowed.isEmpty()) creationStats.toSet()
        else allowed.mapNotNull { creationStats.getOrNull(it.number() - 1) }.toSet()
}
