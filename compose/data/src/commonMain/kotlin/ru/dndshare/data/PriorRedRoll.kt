package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import ru.dndshare.client.character.objectValue
import kotlin.uuid.Uuid
import ru.dndshare.client.model.WireJson
import ru.dndshare.client.model.text

// Called only after the history endpoint confirmed write access. Do not retain
// another player's sheet (a GM may be recovering a command on their behalf).
internal suspend fun Transport.redRollActor(target: PriorTarget): String? {
    require(target.type == PriorType.RedRoll)
    return try {
        val document = json("/char/" + target.id)
        val data = document["data"].objectValue()
        if (data.text("system") != "cyberpunk-red" && document.text("templateName") != "CYBERPUNK_RED") null
        else data["values"].objectValue()["identity"].objectValue().text("handle").trim().take(80).ifBlank { "Без имени" }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }
}

internal fun canonicalRedId(raw: String): Boolean =
    raw.length == 36 && runCatching { Uuid.parse(raw).toString() == raw }.getOrDefault(false)

/** The Vue editor saved one command before sending it. Never fabricate a new
 * action ID, change the revision, or redirect the command to another session. */
internal class PriorRedRoll(raw: String) {
    init { require(raw.length in 2..64 * 1024) }
    val packet = WireJson.parseToJsonElement(raw).jsonObject
    val version = packet.getValue("version").jsonPrimitive.long
    private val session = packet.text("sessionUuid")
    init {
        require(version in 0 until Long.MAX_VALUE)
        require(canonicalRedId(packet.text("actionId")))
        require(session.isEmpty() || canonicalRedId(session))
        require(packet.text("kind") in setOf("check","initiative","attack","damage","death","injury",
            "role","interface","medicine","manufacture-medicine","net-threat"))
    }
    val description = listOfNotNull(
        packet.text("title").trim().take(140).ifBlank { "Бросок RED" },
        session.takeIf { it.isNotEmpty() }?.let { "Сессия · …" + it.takeLast(8) },
        packet["luck"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }?.let { "Удача · $it" },
    )

    suspend fun confirm(http: Transport, target: PriorTarget): JsonObject {
        require(target.type == PriorType.RedRoll)
        val reply = http.json(target.endpoint,"POST",packet)
        val roll = reply["roll"] as? JsonObject
        if ((reply["version"] as? JsonPrimitive)?.longOrNull != version + 1 ||
            roll == null || (roll["total"] as? JsonPrimitive)?.intOrNull == null)
            throw Problem(502,"Не удалось подтвердить результат броска. Исходная запись сохранена.")
        return roll
    }
}
