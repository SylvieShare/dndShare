package ru.dndshare.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal expect fun PlayerVideo(address: String,modifier: Modifier,failed: () -> Unit)

/** Material assets are stored as HTTPS object URLs. Never propagate cookies or arbitrary URIs. */
internal fun presentationAsset(address: String): String? {
    if (address.length !in 1..4096 || address.any { it.isWhitespace() || it.code<32 || it=='\\' } ||
        ".." in address || '#' in address) return null
    return address.takeIf {
        it.startsWith("https://storage.yandexcloud.net/dndshare/") ||
            it.startsWith("https://dndshare.ru/api/storage/images/") ||
            it.startsWith("https://dndshare.ru/api/storage/videos/")
    }
}
