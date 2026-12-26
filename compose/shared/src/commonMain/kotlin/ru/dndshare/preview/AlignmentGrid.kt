package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.dndAlignments
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun AlignmentGrid(current: String, select: (String) -> Unit) {
    val icons = listOf(
        Res.drawable.lucide_shield_check, Res.drawable.lucide_hand_heart, Res.drawable.lucide_bird,
        Res.drawable.lucide_scale, Res.drawable.lucide_circle_dot, Res.drawable.lucide_wind,
        Res.drawable.lucide_crown, Res.drawable.lucide_skull, Res.drawable.lucide_flame,
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for ((index, line) in dndAlignments.chunked(3).withIndex()) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for ((col, name) in line.withIndex()) {
                    val active = current == name
                    ShareTile(Modifier.weight(1f).fillMaxHeight(), selected = active, onClick = { select(name) },
                        padding = PaddingValues(horizontal = 2.dp, vertical = 10.dp),
                        color = if (active) Share.colors.selection else Share.colors.raised) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(painterResource(icons[index * 3 + col]), null, Modifier.size(23.dp),
                                tint = if (active) Share.colors.highlight else Share.colors.secondary)
                            Text(name.replace("-", "-\n"), fontSize = 12.sp, lineHeight = 15.sp,
                                textAlign = TextAlign.Center, letterSpacing = 0.sp)
                        }
                    }
                }
            }
        }
    }
}
