package ru.dndshare.preview

import androidx.compose.runtime.staticCompositionLocalOf
import ru.dndshare.data.AudioFactory
import ru.dndshare.data.UploadPicker

interface Media : AudioFactory {
    suspend fun image(address: String): ByteArray
    suspend fun basis(bytes: ByteArray,level: Int,width: Int,height: Int): ByteArray?
    fun today(): String
    fun localTimestamp(seconds: Double): String = kotlin.time.Instant.fromEpochSeconds(seconds.toLong()).toString()
}

internal val LocalMedia = staticCompositionLocalOf<Media> { error("Отсутствует поставщик медиа") }

internal val LocalUploads = staticCompositionLocalOf<UploadPicker?> { null }
