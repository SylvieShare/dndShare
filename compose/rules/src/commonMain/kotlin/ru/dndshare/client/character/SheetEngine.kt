package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.WireJson

fun interface SheetEngine {
    suspend fun calculate(input:String):String
}

internal const val SheetProtocol = 1

class SheetCalculationFailure internal constructor(message:String) : IllegalStateException(message)

/** Only local explanations cross the UI boundary. A failed envelope never becomes a zero-valued sheet. */
internal suspend fun SheetEngine.result(input:JsonObject, section:String):JsonObject {
    val output = calculate(input.toString())
    val response = try {
        WireJson.parseToJsonElement(output) as? JsonObject
    } catch (_:IllegalArgumentException) { null }
    val invalid = "Не удалось прочитать результат расчёта. Повторите попытку."
    if (response == null) throw SheetCalculationFailure(invalid)
    val reason = when ((response["error"] as? JsonPrimitive)?.content) {
        "unavailable" -> "Модуль расчётов недоступен. Проверьте соединение и повторите попытку."
        "missing_effect" -> "Не загружены данные активного состояния. Обновите справочник и откройте лист снова."
        "invalid_stats" -> "Проверьте значения характеристик персонажа RED."
        "invalid_input" -> "Модуль расчётов не принял данные листа. Проверьте версию приложения."
        null -> when {
            "error" in response -> invalid
            response["version"] != JsonPrimitive(SheetProtocol) -> "Версии листа и модуля расчётов несовместимы. Обновите приложение."
            response[section] !is JsonObject -> invalid
            else -> null
        }
        else -> invalid
    }
    if (reason != null) throw SheetCalculationFailure(reason)
    return response
}
