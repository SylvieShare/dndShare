package ru.dndshare.preview.sessions

import kotlinx.serialization.json.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.data.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

internal suspend fun NpcEffectTarget.prepareEffectSave(
    binding: StatusRollBinding, repo: Catalogue, engine: SheetEngine,
): NpcEffectSave {
    val actor = combatActors(listOf(row),emptyMap(),items).getValue(uid)
    val metadata = HandbookMetadata(suggests = repo.suggestions(setOf(3L,4L,5L,6L,10L,12L,15L,16L)))
    val derived = DndDerivedValues(sheet,items,metadata).evaluate(engine)
    val effect = mechanic.effect
    val outcomes = statusSaveOutcomes(sheet,items,binding)
    val request = run {
        val index = if (binding.action == "repeat") mechanic.repeat?.get("ability").number()
            else mechanic.ongoing?.get("save_ability").number()
        val code = creationStats[index-1]
        val save = derived.checks(code).save
        val dc = outcomes.dc
        save.copy(title = effect.name + " · " + statTitles[index-1] + " · Сл " + dc,
            bonus = save.bonus + profile(code).adjustment, ability = index.toLong())
    }.copy(sourceItemId = effect.id,sourceName = effect.name,targetUid = binding.uid)
    return NpcEffectSave(actor,row,prepareD20Roll(request,derived),outcomes)
}

internal fun NpcEffectTarget.damageRoll(): EncounterRoll {
    val actor = combatActors(listOf(row),emptyMap(),items).getValue(uid)
    val effect = mechanic.effect
    val formula = mechanic.count.toString() + requireNotNull(mechanic.ongoing).text("dice")
    val request = SheetRollRequest(effect.name,"dice",formula = formula,sourceItemId = effect.id,
        sourceName = effect.name,targetUid = mechanic.uid)
    val dice = rollDice(formula)
    val result = SheetRollResult(effect.name,"normal",dice.dice,null,0,total=dice.total,parts=dice.parts,expression=formula)
    return EncounterRoll(actor,result,request)
}
