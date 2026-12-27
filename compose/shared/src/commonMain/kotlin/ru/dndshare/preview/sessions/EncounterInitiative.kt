package ru.dndshare.preview.sessions

import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.redCore

internal data class MasterInitiative(val actor: ChallengeActor, val result: SheetRollResult, val red: Boolean) {
    fun event(): JsonObject {
        val request = SheetRollRequest(result.title, "initiative", ability = if (red) null else 2L)
        val data = JsonObject(diceEventData(request, result) + actor.eventData() + buildJsonObject {
            if (red) put("system","cyberpunk-red")
        })
        return buildJsonObject {
            put("type","dice_roll")
            put("action",result.title)
            put("actorName", actor.name.take(160).dropLastWhile { it.isHighSurrogate() })
            put("visibility","public")
            put("clientActionId",Uuid.random().toString())
            if (actor.charUuid != null) put("actorCharUuid",actor.charUuid)
            else actor.itemId?.let { put("actorItemId",it) }
            put("data", data)
        }
    }
}

/** Resolve only the actors for which this command actually needs dice. */
internal suspend fun prepareInitiatives(
    view: SessionView, participants: List<JsonObject>, rows: List<JsonObject>, repo: Catalogue, engine: SheetEngine,
): Map<String,MasterInitiative> {
    val roster = participants.associateBy { it["charId"].referenceId() }
    val models = repo.sheetItems(rows.mapNotNull { it["itemId"].referenceId() }.toSet())
    val actors = combatActors(rows, roster, models)
    if (view.session.systemName == "Cyberpunk") {
        val core = redCore()
        val items = if (rows.any { it.text("type") == "player" })
            (repo.cachedRed() ?: repo.red()).associateBy { it.redKey } else emptyMap()
        return rows.associate { row ->
            val actor = actors.getValue(row.text("uid"))
            val bonus = if (actor.charUuid == null) row["override"].objectValue()["redStats"].objectValue()["REF"].number()
            else {
                val data = roster.getValue(row["charId"].referenceId())["data"].objectValue()
                RedPlay(data["values"].objectValue(), core, items).modifiers(engine).initiative
            }
            actor.uid to MasterInitiative(actor, redStatRoll("Инициатива RED", bonus), true)
        }
    }
    val profiles = rows.map { row ->
        val actor = actors.getValue(row.text("uid"))
        val snapshot = if (actor.charUuid != null) roster.getValue(row["charId"].referenceId())["data"].objectValue()
        else buildJsonObject {
            put("combatant", row)
            actor.itemId?.let { id ->
                put("item", models[id]?.data ?: throw Problem(409,"Обновите бестиарий перед броском инициативы."))
            }
        }
        targetSheet(actor.uid, snapshot, actor.charUuid != null, "DEX")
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
        actor.uid to MasterInitiative(actor, result, false)
    }
}
