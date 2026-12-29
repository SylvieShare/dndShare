package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.model.WireJson

@Serializable
data class Response(val status: Int, val body: String = "")

fun interface Transport {
    suspend fun exchange(path: String, method: String, body: String?): Response
}

/** Read a private value and the profile authorizing it in a single storage round trip. */
data class ProfileRead(val value:String?,val profile:String?)

interface ProfileReader {
    suspend fun readWithProfile(key:String):ProfileRead
}

data class LocalChange(val key: String, val expected: String?, val value: String?)

/** Atomic writes. Null means missing. A failed comparison must not alter any row. */
interface LocalStore {
    val draftVault: DraftVault? get() = null
    suspend fun read(key: String): String?
    suspend fun replace(key: String, expected: String?, value: String?): Boolean
    /** Compare both changes and all read-only preconditions before writing either. Ordered stores commit first before second for crash safety. */
    suspend fun replacePair(first: LocalChange, second: LocalChange, checks: Map<String,String?> = emptyMap()): Boolean
    suspend fun clear(prefix: String, retention: DraftRetention? = null)
}

open class Problem(val status: Int, message: String) : Exception(message)

fun Throwable.explanation() = when (this) {
    is Problem, is ru.dndshare.client.character.SheetCalculationFailure -> message.orEmpty()
    is CancellationException -> throw this
    else -> "Не удалось получить данные. Проверьте соединение и повторите попытку."
}

internal fun segment(value: String): String {
    require(value.matches(Regex("[a-zA-Z0-9_-]{1,128}")))
    return value
}

internal fun encode(s: String) = encodeQueryValue(s)

fun encodeQueryValue(s: String) = buildString {
    val digits = "0123456789ABCDEF"
    for (byte in s.encodeToByteArray()) {
        val n = byte.toInt() and 255
        val c = n.toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c)
        else append('%').append(digits[n / 16]).append(digits[n % 16])
    }
}

internal suspend fun Transport.call(
    path: String, method: String = "GET", payload: JsonElement? = null,
    classify: ((Response) -> Problem?)? = null,
): String {
    require(path.startsWith("/") && !path.contains("..") && !path.contains('\\'))
    val result = try {
        exchange("/api$path", method, payload?.toString())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Response(0)
    }
    if (result.status in 200..299) return result.body
    classify?.invoke(result)?.let { throw it }
    throw Problem(result.status, when (result.status) {
        0 -> "Нет связи с сервером."
        400, 422 -> "Проверьте значения полей."
        401 -> "Требуется вход в аккаунт."
        403 -> "У вас нет доступа к этому разделу."
        404 -> "Запись не найдена или больше недоступна."
        409 -> "Данные изменились на другом устройстве."
        413 -> "Слишком много данных для одной отправки. Уменьшите объём изменений."
        429 -> "Слишком много попыток. Попробуйте позже."
        else -> "Сервер временно недоступен. Повторите попытку."
    })
}

internal suspend inline fun <reified T> Transport.get(path: String): T =
    WireJson.decodeFromString(call(path))

internal suspend fun Transport.json(path: String, method: String = "GET", body: JsonElement? = null): JsonObject =
    WireJson.parseToJsonElement(call(path, method, body)).jsonObject

internal suspend inline fun <reified T> LocalStore.record(key: String): T? =
    read(key)?.let { WireJson.decodeFromString<T>(it) }

internal suspend fun LocalStore.commit(key: String, before: String?, after: String?) {
    if (!replace(key, before, after)) throw Problem(409, "Данные изменились в другом окне. Обновите страницу.")
}

/** Read-only API responses may be published by multiple tabs. A lost comparison
 * succeeds only if a fresh, owner-checked read confirms the identical payload.
 * User edits, outboxes and profile changes retain strict commit semantics. */
internal suspend inline fun <reified T> LocalStore.cacheResponse(key:String,value:T) {
    val encoded=WireJson.encodeToString(value)
    val before=read(key)
    if (before!=encoded && !replace(key,before,encoded) && read(key)!=encoded)
        throw Problem(409,"Данные изменились в другом окне. Обновите страницу.")
}

internal suspend inline fun <reified T> LocalStore.cache(key: String, value: T) {
    commit(key, read(key), WireJson.encodeToString(value))
}
