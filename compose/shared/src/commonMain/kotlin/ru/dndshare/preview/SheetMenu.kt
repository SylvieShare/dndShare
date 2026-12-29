package ru.dndshare.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.graphics.lerp
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun SheetMenu(
    title: String, image: String?, fallback: DrawableResource, close: () -> Unit,
    subtitle: String? = null, openDescription: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ShareActionMenu(close, anchor = ShareMenuAnchor.Pointer, width = 320.dp, header = {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (image.isNullOrBlank()) {
                Box(Modifier.size(36.dp).background(Share.colors.selection, MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(fallback), null, Modifier.size(21.dp), tint = Share.colors.highlight)
                }
            } else Artwork(image, title, Modifier.size(36.dp), handbook = true, fit = true)
            Column(Modifier.weight(1f)) {
                ShareTitle(title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
                if (!subtitle.isNullOrBlank() && subtitle != title) Text(subtitle, fontSize = 12.sp,
                    lineHeight = 16.sp, color = Share.colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (openDescription != null) {
                VerticalDivider(Modifier.height(36.dp), color = Share.colors.outline)
                ShareIconButton(shareMenuExitAction(openDescription),
                    Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(Share.colors.raised)) {
                    Icon(painterResource(Res.drawable.lucide_book_open), "Описание", Modifier.size(21.dp),
                        tint = Share.colors.highlight)
                }
            }
        }
        ShareMenuDivider()
    }, content = content)
}

@Composable
internal fun SheetCommand(
    label: String, icon: DrawableResource, enabled: Boolean = true, danger: Boolean = false,
    value: String = "", dismiss: Boolean = true, rollTint: Color? = null, action: () -> Unit,
) {
    ShareActionItem(label, enabled = enabled, danger = danger, icon = {
        if (rollTint != null) RollArt(icon, if (enabled) rollTint else Share.colors.muted, Modifier.size(22.dp))
        else Icon(painterResource(icon), null, Modifier.size(18.dp),
            tint = if (!enabled || danger) LocalContentColor.current else Share.colors.highlight)
    }, trailing = if (value.isBlank()) null else ({
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Share.colors.secondary)
    }), onClick = if (dismiss) shareMenuExitAction(action) else action)
}

@Composable
internal fun SheetRemove(label: String, enabled: Boolean, action: () -> Unit) {
    ShareMenuDivider()
    SheetCommand(label, Res.drawable.lucide_trash, enabled, danger = true, action = action)
}

@Composable
internal fun SheetMenuHint(text: String) {
    if (text.isNotBlank()) ShareHint(text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
}

@Composable
internal fun SheetControl(icon: DrawableResource, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = Share.colors.highlight)
        content()
    }
}

@Composable
internal fun RollArt(icon: DrawableResource, tint: Color, modifier: Modifier) {
    // Lift dark damage colours enough for the fine ink details to remain visible.
    GameIcon(painterResource(icon), null, modifier, mode = GameIconMode.Tinted,
        tint = lerp(tint, Color.White, .28f))
}
