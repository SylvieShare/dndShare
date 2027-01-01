package ru.dndshare.preview.sessions

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.redCore

internal class RedEncounterRules(private val core: RedCore, private val items: Map<String,CatalogueItem>) {
    suspend fun modifiers(values: JsonObject, engine: SheetEngine) = RedPlay(values, core, items).modifiers(engine)

    suspend fun health(values:JsonObject,engine:SheetEngine):RedHealth {
        val actor=RedPlay(values,core,items)
        return RedHealth(actor,actor.modifiers(engine))
    }
}

internal suspend fun Catalogue.redEncounterRules() =
    RedEncounterRules(redCore(), (cachedRed() ?: red()).associateBy { it.redKey })

/** Resolve only the actors for which this command actually needs dice. */
internal suspend fun prepareInitiatives(
    view: SessionView, participants: List<JsonObject>, rows: List<JsonObject>, repo: Catalogue, engine: SheetEngine,
): Map<String,EncounterRoll> {
    val roster = participants.associateBy { it["charId"].referenceId() }
    val models = repo.sheetItems(rows.mapNotNull { it["itemId"].referenceId() }.toSet())
    val actors = combatActors(rows, roster, models)
    if (view.session.systemName == "Cyberpunk") {
        val rules = if (rows.any { it.text("type") == "player" }) repo.redEncounterRules() else null
        return rows.associate { row ->
            val actor = actors.getValue(row.text("uid"))
            val bonus = if (actor.charUuid == null) row["override"].objectValue()["redStats"].objectValue()["REF"].number()
            else {
                val data = roster.getValue(row["charId"].referenceId())["data"].objectValue()
                requireNotNull(rules).modifiers(data["values"].objectValue(), engine).initiative
            }
            actor.uid to EncounterRoll(actor, redStatRoll("Инициатива RED", bonus), SheetRollRequest("Инициатива RED","initiative"), true)
        }
    }
    val profiles = rows.map { row ->
        val actor = actors.getValue(row.text("uid"))
        if (actor.charUuid != null)
            return@map participantTargetSheet(actor.uid,roster.getValue(row["charId"].referenceId()),"DEX")
        val snapshot = buildJsonObject {
            put("combatant", row)
            actor.itemId?.let { id ->
                put("item", models[id]?.data ?: throw Problem(409,"Обновите бестиарий перед броском инициативы."))
            }
        }
        targetSheet(actor.uid, snapshot, false, "DEX")
    }
    val ids = profiles.flatMap { repo.referenceIds(it.sheet.data) }.toSet()
    val items = repo.sheetItems(ids)
    val metadata = HandbookMetadata(suggests = repo.suggestions(setOf(3L,4L,5L,6L,10L,12L,15L,16L)))
    return profiles.associate { profile ->
        val actor = actors.getValue(profile.key)
        val derived = DndDerivedValues(profile.sheet,items,metadata).evaluate(engine)
        val bonus = if (actor.charUuid != null) derived.initiativeScore() else derived.checks("DEX").ability.bonus
        val request = SheetRollRequest("Инициатива", "initiative", ability = 2L, bonus = bonus)
        val result = rollSheet(request, derived)
        actor.uid to EncounterRoll(actor, result, request)
    }
}
