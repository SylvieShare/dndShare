package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Only this endpoint accepts a prepared image. The authentication token stays in the platform transport. */
fun interface PhotoUpload {
    suspend fun post(png: ByteArray, icon: Boolean): Response
}

private val pngHeader = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

fun checkPortrait(bytes: ByteArray, icon: Boolean) =
    checkPng(bytes, if (icon) 5 else 8, if (icon) 256 else 1600, icon)

private fun checkPng(bytes: ByteArray, limit: Int, max: Int, square: Boolean) {
    if (bytes.size !in 24..limit * 1024 * 1024 || !bytes.copyOfRange(0, 8).contentEquals(pngHeader)) {
        throw Problem(400, "Выберите изображение PNG до $limit МБ.")
    }
    fun int(at: Int) = (0..3).fold(0) { n, i -> n * 256 + (bytes[at + i].toInt() and 255) }
    val width = int(16)
    val height = int(20)
    if (width !in 1..max || height !in 1..max || square && width != height) {
        throw Problem(400, "Недопустимый размер изображения.")
    }
}

class Photos internal constructor(private val sender: PhotoUpload?) {
    suspend fun upload(bytes: ByteArray, icon: Boolean): JsonObject {
        checkPortrait(bytes, icon)
        return send(bytes, icon)
    }

    suspend fun map(bytes: ByteArray): Long {
        checkPng(bytes, 8, 2048, false)
        return send(bytes, false).text("upload_id").toLong()
    }

    private suspend fun send(bytes: ByteArray, icon: Boolean): JsonObject {
        val api = sender ?: throw Problem(401, "Войдите, чтобы загрузить изображение.")
        val response = api.post(bytes, icon)
        if (response.status !in 200..299) throw Problem(response.status, when (response.status) {
            401 -> "Войдите в аккаунт ещё раз."
            413 -> "Слишком большой файл."
            400 -> "Сервер отклонил изображение. Проверьте формат и размер."
            else -> "Не удалось загрузить изображение. Попробуйте ещё раз."
        })
        val result = WireJson.parseToJsonElement(response.body).jsonObject
        val id = result.text("upload_id").toLongOrNull()?.takeIf { it > 0 }
        val url = result.text("url")
        if (id == null || !url.startsWith("https://") && !url.startsWith("/api/")) {
            throw Problem(502, "Не удалось получить ссылку на изображение.")
        }
        return buildJsonObject { put("url", url); put("upload_id", id) }
    }
}
