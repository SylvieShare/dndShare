package ru.dndshare.preview

import androidx.compose.runtime.staticCompositionLocalOf
import ru.dndshare.data.AudioFactory

interface Media : AudioFactory {
    suspend fun image(address: String): ByteArray
    fun today(): String
}

internal val LocalMedia = staticCompositionLocalOf<Media> { error("Отсутствует поставщик медиа") }

fun interface TrackPicker {
    /** Select and upload one audio file using the platform's authenticated transport. */
    suspend fun upload(): Int
}

internal val LocalTracks = staticCompositionLocalOf<TrackPicker?> { null }
