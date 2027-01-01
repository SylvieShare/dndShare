package ru.dndshare.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

internal class PublicScreenHost(val origin: String, val open: (String) -> Unit)
internal val LocalPublicScreenHost = staticCompositionLocalOf<PublicScreenHost?> { null }

internal class PublicScreenLink(val url: String, val open: () -> Unit)

@Composable
internal fun publicScreenLink(code: String, map: Boolean = false): PublicScreenLink {
    val route = if (map) "/map-screen/" else "/screen/"
    val path = route + code
    val host = LocalPublicScreenHost.current
    val nav = LocalNav.current
    val url = (host?.origin ?: "https://dndshare.ru") + path
    return PublicScreenLink(url) {
        if (host == null) nav.go(path) else host.open(url)
    }
}
