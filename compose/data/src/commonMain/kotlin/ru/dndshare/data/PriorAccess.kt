package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/** A successful read of a public character is insufficient. The history handler
 * uses the PATCH permission guard. Asking before the first id returns no edits.
 * Cache only within one list refresh, never across user confirmation or packets. */
internal class PriorAccess(private val http: Transport) {
    private val checked = mutableMapOf<String,Boolean>()

    suspend fun permits(target: PriorTarget): Boolean {
        if (target.personal) return true
        val campaign = target.session ?: target.id
        val path = if (target.type == PriorType.Command) "/char/${target.id}/history?before=1"
            else "/sessions/$campaign"
        return checked.getOrPut(path) {
            try {
                val response = http.json(path)
                if (target.type == PriorType.Command) response["changes"] is JsonArray
                else response["myRole"] == JsonPrimitive("gm") &&
                    (response["session"] as? JsonObject)?.get("uuid") == JsonPrimitive(campaign)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun verify(target: PriorTarget) {
        if (!permits(target)) throw Problem(403,priorAccessMessage)
    }
}

internal const val priorAccessMessage = "Не удалось подтвердить права на изменение. Проверьте подключение и доступ, затем обновите список."
internal const val sealedPriorAttempt = "sealed-prior:v1:"
