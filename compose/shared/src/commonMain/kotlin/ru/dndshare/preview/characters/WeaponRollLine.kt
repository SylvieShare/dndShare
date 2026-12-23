package ru.dndshare.preview.characters

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.ui.graphics.lerp
import ru.sylvieshare.ui.GameIcon
import ru.sylvieshare.ui.GameIconMode
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.preview.LocalRollPress
import ru.dndshare.preview.LocalWindow
import ru.dndshare.preview.WorkspaceDivider
import ru.dndshare.resources.*
import ru.sylvieshare.ui.Share
import ru.sylvieshare.ui.ShareTitle
import ru.sylvieshare.ui.ShareWindow

// Taper both ends of the roster texture. Keep the bristles fixed throughout the press.
private fun Modifier.brushEdges() = drawWithCache {
    val bristles = floatArrayOf(.02f, .07f, .035f, .12f, .04f, .08f, .03f, .06f, .01f)
    val mask = Path().apply {
        moveTo(0f, size.height * .24f)
        for (i in 0..36) {
            val x = i / 36f
            val y = .11f - .09f * x + bristles[i % bristles.size] * .6f
            lineTo(x * size.width, y * size.height)
        }
        for (i in 0..16) {
            val inset = bristles[i % bristles.size] * .7f + .06f * i / 16f
            lineTo((1f - inset) * size.width, (.1f + .72f * i / 16f) * size.height)
        }
        for (i in 36 downTo 0) {
            val x = i / 36f
            val y = .98f - .1f * x - bristles[(i + 2) % bristles.size] * .7f
            lineTo(x * size.width, y * size.height)
        }
        for (i in 16 downTo 0) {
            val inset = bristles[(i + 3) % bristles.size] * .65f
            lineTo(inset * size.width, (.22f + .68f * i / 16f) * size.height)
        }
        close()
    }
    onDrawWithContent { clipPath(mask) { this@onDrawWithContent.drawContent() } }
}

@Composable
internal fun RollArt(icon: DrawableResource, tint: Color, modifier: Modifier) {
    // Lift dark damage colours enough for the fine ink details to remain visible.
    GameIcon(painterResource(icon), null, modifier, mode = GameIconMode.Tinted,
        tint = lerp(tint, Color.White, .28f))
}

@Composable
internal fun WeaponRollLine(
    modifier: Modifier, label: String, icon: DrawableResource, tint: Color,
    enabled: Boolean, onClick: () -> Unit, multilineLabel: Boolean = false,
    formula: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 95 else 180))
    val desktop = LocalWindow.current == ShareWindow.Desktop
    val rollSurface = if (desktop) Modifier.clip(MaterialTheme.shapes.small).background(Share.colors.surface)
        else Modifier
    Box(modifier.then(rollSurface).clickable(interactionSource = interaction, indication = null,
        enabled = enabled, role = Role.Button, onClickLabel = "Бросить", onClick = onClick),
        contentAlignment = Alignment.CenterStart) {
        Image(painterResource(Res.drawable.roster_selection), null,
            Modifier.matchParentSize().graphicsLayer { alpha = .44f * press.value }.brushEdges(),
            contentScale = ContentScale.FillBounds, colorFilter = ColorFilter.tint(tint))
        Row(Modifier.fillMaxWidth().heightIn(min = if (desktop) 64.dp else 68.dp)
            .padding(horizontal = if (desktop) 8.dp else 4.dp, vertical = if (desktop) 3.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                RollArt(icon, tint, Modifier.size(33.dp).graphicsLayer {
                    scaleX = 1f + .08f * press.value
                    scaleY = scaleX
                })
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val style = LocalTextStyle.current.copy(color = Share.colors.secondary, textAlign = TextAlign.Center)
                    if (multilineLabel) Text(label, fontSize = 11.sp, lineHeight = 14.sp, style = style)
                    else ShareTitle(label, style = style, fontSize = 11.sp, lineHeight = 14.sp)
                    if (enabled) Icon(painterResource(Res.drawable.lucide_chevron_right), null,
                        Modifier.align(Alignment.CenterEnd).offset(x = 10.dp).size(10.dp), tint = tint)
                }
            }
            WorkspaceDivider(Modifier.height(50.dp), vertical = true,
                ink = Share.colors.secondary.copy(alpha = .62f), thickness = 5.dp)
            CompositionLocalProvider(LocalRollPress provides press) {
                Column(Modifier.weight(1f), content = formula)
            }
        }
    }
}
