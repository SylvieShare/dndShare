package ru.dndshare.client.session

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class EncounterRoll(val actor: ChallengeActor, val result: SheetRollResult, val request: SheetRollRequest, val red: Boolean = false) {
    fun event(id: String = Uuid.random().toString()): JsonObject {
        val data = JsonObject(diceEventData(request, result) + actor.eventData() + buildJsonObject {
            if (red) put("system","cyberpunk-red")
        })
        return buildJsonObject {
            put("type","dice_roll")
            put("action",result.title)
            put("actorName", actor.name.take(160).dropLastWhile { it.isHighSurrogate() })
            put("visibility","public")
            put("clientActionId",id)
            if (actor.charUuid != null) put("actorCharUuid",actor.charUuid)
            else actor.itemId?.let { put("actorItemId",it) }
            put("data", data)
        }
    }
}

/** Persist both possible outcomes before asking the session for a natural d20. */
@Serializable
data class NpcEffectSave(
    val actor: ChallengeActor, val row: JsonObject, val plan: PreparedD20Roll, val outcomes: StatusSaveOutcomes,
) {
    init {
        require(actor.charUuid == null && actor.uid == row.text("uid") && row.text("type") == "npc")
        require(plan.request.kind == "saving_throw" && outcomes.before == row["effectInstances"])
    }

    fun apply(board: EncounterBoard, total: Int) = board.change(actor.uid) {
        require(it == row)
        JsonObject(it + ("effectInstances" to outcomes.resolve(total)))
    }
}
