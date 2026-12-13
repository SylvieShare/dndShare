package ru.dndshare.preview

import androidx.compose.runtime.staticCompositionLocalOf
import ru.dndshare.data.AudioPlayer

interface Media : AudioPlayer {
    suspend fun image(address: String): ByteArray
}

internal val LocalMedia = staticCompositionLocalOf<Media> { error("Отсутствует поставщик медиа") }
