package ru.dndshare.preview.characters

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.preview.Artwork
import ru.sylvieshare.ui.Share

@Composable
internal fun RollOptionRow(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
internal fun RollOption(
    label: String, selected: Boolean, symbol: DrawableResource, enabled: Boolean = true,
    image: String? = null, change: () -> Unit,
) {
    RollOption(label, selected, enabled, icon = {
        if (image.isNullOrBlank()) {
            Icon(painterResource(symbol), null, Modifier.size(21.dp),
                tint = if (selected) Share.colors.highlight else Share.colors.muted)
        } else Artwork(image, "", Modifier.size(23.dp), handbook = true, fit = true)
    }, change = change)
}

@Composable
internal fun RollOption(
    label: String, selected: Boolean, enabled: Boolean = true,
    icon: @Composable () -> Unit, change: () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Column(Modifier.widthIn(min = 96.dp, max = 116.dp).heightIn(min = 68.dp).clip(shape)
        .background(if (selected) Share.colors.selection else Share.colors.raised)
        .border(1.dp, if (selected) Share.colors.highlight else Share.colors.border, shape)
        .selectable(selected, enabled = enabled, role = Role.Checkbox, onClick = change)
        .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
        icon()
        Text(label, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center,
            color = if (enabled) Share.colors.text else Share.colors.muted)
    }
}
