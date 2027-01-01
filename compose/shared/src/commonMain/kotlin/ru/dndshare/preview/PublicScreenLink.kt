package ru.dndshare.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal class PublicScreenHost(
    val origin: String, val open: (String) -> Unit, val copy: (String, (Boolean) -> Unit) -> Unit,
)
internal val LocalPublicScreenHost = staticCompositionLocalOf<PublicScreenHost?> { null }

internal class PublicScreenLink(
    val url: String, val open: () -> Unit, val copy: ((Boolean) -> Unit) -> Unit,
)

@Suppress("DEPRECATION")
@Composable
internal fun publicScreenLink(code: String, map: Boolean = false): PublicScreenLink {
    val route = if (map) "/map-screen/" else "/screen/"
    val path = route + code
    val host = LocalPublicScreenHost.current
    val clipboard = LocalClipboardManager.current
    val nav = LocalNav.current
    val url = (host?.origin ?: "https://dndshare.ru") + path
    return PublicScreenLink(
        url,
        open = { if (host == null) nav.go(path) else host.open(url) },
        copy = { result ->
            if (host != null) host.copy(url,result)
            else result(runCatching { clipboard.setText(AnnotatedString(url)) }.isSuccess)
        },
    )
}

@Composable
internal fun PublicScreenActions(link: PublicScreenLink, openLabel: String, copyLabel: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        ShareSecondaryButton(link.open) { Text(openLabel) }
        CopyPublicScreenLink(link, copyLabel, iconOnly = true)
    }
}

@Composable
internal fun CopyPublicScreenLink(link: PublicScreenLink, label: String, iconOnly: Boolean = false) {
    var copied by remember(link.url) { mutableIntStateOf(0) }
    var fallback by remember(link.url) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied > 0) {
            delay(1800L)
            copied = 0
        }
    }
    fun copy() {
        link.copy { success ->
            if (success) copied++ else fallback = true
        }
    }
    val title = if (copied > 0) "Ссылка скопирована" else label
    if (iconOnly) ShareIconButton(::copy) {
        Icon(
            painterResource(if (copied > 0) Res.drawable.lucide_circle_check else Res.drawable.lucide_copy),
            title, Modifier.size(18.dp), tint = if (copied > 0) Share.colors.success else Share.colors.highlight,
        )
    } else ShareTextButton(::copy) { Text(title) }

    if (fallback) ShareDialog(onDismissRequest = { fallback = false },
        title = { ShareHeading("Адрес для подключения") },
        text = { SelectionContainer { Text(link.url) } },
        confirmButton = { ShareTextButton({ fallback = false }) { Text("Закрыть") } })
}
