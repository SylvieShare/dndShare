package ru.dndshare.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
fun DndApp(updates: (@Composable () -> Unit)? = null) {
    val display = FontFamily(Font(Res.font.cormorant_garamond, weight = FontWeight.SemiBold))
    val typography = ShareTypography.copy(
        displayLarge = ShareTypography.displayLarge.copy(fontFamily = display, fontWeight = FontWeight.SemiBold),
    )
    ShareTheme(DndColors, DndSizes, typography) {
        ShareCanvas {
            val browser = LocalUriHandler.current
            var settings by rememberSaveable { mutableStateOf(false) }
            var linkError by remember { mutableStateOf(false) }
            fun open(path: String) {
                try {
                    browser.openUri("https://dndshare.ru$path")
                } catch (_: Exception) {
                    linkError = true
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val width = maxWidth.value
                ShareWorkspace(
                    sidebar = { expanded, overlay, toggle -> Sidebar(expanded, overlay, toggle, ::open) },
                    header = { openMenu -> Header(openMenu) { settings = true } },
                ) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            Modifier.widthIn(max = 1320.dp).fillMaxWidth()
                                .padding(horizontal = (width * .04f).coerceIn(18f, 52f).dp)
                                .padding(top = if (width <= 700) 20.dp else (width * .04f).coerceIn(24f, 54f).dp, bottom = 56.dp),
                        ) {
                            Hero(width, ::open)
                            HorizontalDivider(color = Share.colors.border)
                            Tools(width, ::open)
                        }
                    }
                }
            }
            if (settings) ShareDialog(
                onDismissRequest = { settings = false },
                title = { ShareHeading("DnD Share · Preview") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("В этой сборке главная страница работает на Compose. Игровые разделы открываются на сайте dndshare.ru в браузере.")
                        updates?.invoke()
                    }
                },
                confirmButton = { ShareTextButton({ settings = false }) { Text("Закрыть") } },
            )
            if (linkError) ShareDialog(
                onDismissRequest = { linkError = false },
                text = { Text("Не удалось открыть dndshare.ru. Проверьте, установлен ли браузер.") },
                confirmButton = { ShareTextButton({ linkError = false }) { Text("Закрыть") } },
            )
        }
    }
}

@Composable
internal fun Kicker(text: String, size: Int = 9) {
    Text(
        text.uppercase(), color = Share.colors.highlight, fontWeight = FontWeight.ExtraBold,
        fontSize = size.sp, letterSpacing = (size * .12f).sp, lineHeight = (size * 1.4f).sp,
    )
}

@Composable
internal fun Display(text: String, size: Float, height: Float = 1.02f) {
    Text(
        text, style = MaterialTheme.typography.displayLarge, color = Share.colors.text,
        fontSize = size.sp, lineHeight = (size * height).sp, letterSpacing = (-.018f * size).sp,
    )
}

@Composable
private fun Header(openMenu: (() -> Unit)?, settings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Share.colors.header).heightIn(min = 64.dp)
            .padding(horizontal = if (openMenu == null) 20.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (openMenu != null) ShareIconButton(openMenu) {
            Icon(painterResource(Res.drawable.lucide_menu), "Открыть меню")
        }
        ShareHeading("DnD Share", Modifier.weight(1f))
        ShareIconButton(settings) {
            Icon(painterResource(Res.drawable.lucide_settings), "О приложении", tint = Share.colors.secondary)
        }
    }
}

@Composable
private fun Sidebar(expanded: Boolean, overlay: Boolean, toggle: () -> Unit, open: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (expanded) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(Res.drawable.brand_mark), null, Modifier.size(38.dp))
                Text("DnD Share", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                ShareIconButton(toggle) {
                    Icon(
                        painterResource(if (overlay) Res.drawable.lucide_x else Res.drawable.lucide_panel_left_close),
                        if (overlay) "Закрыть меню" else "Свернуть панель",
                    )
                }
            }
        } else {
            ShareIconButton(toggle) {
                Icon(painterResource(Res.drawable.lucide_panel_left_open), "Раскрыть панель")
            }
        }
        Spacer(Modifier.height(20.dp))
        features.forEach { item ->
            val navigate = {
                if (overlay) toggle()
                open(item.path)
            }
            if (expanded) {
                ShareMenuItem(
                    text = { Text(item.kind) },
                    leadingIcon = { Icon(painterResource(item.icon), null) },
                    onClick = navigate,
                )
            } else {
                ShareIconButton(navigate) {
                    Icon(painterResource(item.icon), item.kind, tint = Share.colors.secondary)
                }
            }
        }
    }
}
