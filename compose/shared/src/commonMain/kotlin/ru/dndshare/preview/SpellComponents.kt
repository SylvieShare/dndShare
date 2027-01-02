package ru.dndshare.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.SpellComponent
import ru.dndshare.client.character.SpellMaterialRequirement
import ru.dndshare.client.character.SpellPresentation
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private val SpellComponent.icon get() = when (this) {
    SpellComponent.Verbal -> Res.drawable.lucide_audio_lines
    SpellComponent.Somatic -> Res.drawable.lucide_hand
    SpellComponent.Material -> Res.drawable.lucide_gem
}

@Composable
internal fun SpellComponentsBadge(info: SpellPresentation) {
    if (info.componentKinds.isEmpty()) return
    var open by remember(info) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val shape = MaterialTheme.shapes.small
    Box {
        Row(
            Modifier.clip(shape).focusRequester(focus).clickable(role = Role.Button) { open = !open }
                .heightIn(min = Share.sizes.touch).widthIn(min = Share.sizes.touch)
                .semantics { contentDescription = "Компоненты заклинания: " + info.components },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Row(
                Modifier.background(Share.colors.background.copy(alpha = .8f), shape)
                    .padding(horizontal = 8.dp, vertical = 5.dp).clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (part in info.componentKinds) Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(part.icon), null, Modifier.size(14.dp), tint = Share.colors.secondary)
                    Text(part.letter, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (open) ShareActionMenu({ open = false }, anchor = ShareMenuAnchor.End, width = 310.dp, restoreFocus = focus,
            header = { ShareMenuLabel("Компоненты заклинания") }) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                for (part in info.componentKinds) if (part != SpellComponent.Material) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(part.icon), null, Modifier.size(16.dp), tint = Share.colors.highlight)
                        Text(part.label)
                    }
                }
                info.materialRequirement?.let { SpellMaterialLine(it) }
            }
        }
    }
}

@Composable
internal fun SpellMaterialLine(requirement: SpellMaterialRequirement) {
    val priced = requirement.priceLabel.isNotEmpty()
    val tint = if (priced) Share.colors.warning else Share.colors.highlight
    Row(
        Modifier.fillMaxWidth()
            .background(if (priced) tint.copy(alpha = .08f) else Share.colors.background, MaterialTheme.shapes.small)
            .semantics {
                if (requirement.description.isNotBlank()) contentDescription =
                    SpellComponent.Material.label + ": " + requirement.description
            }
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(SpellComponent.Material.icon), null, Modifier.size(16.dp), tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            ShareHint(SpellComponent.Material.label)
            if (requirement.description.isNotBlank()) RichDescription(requirement.name)
            if (priced) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(Res.drawable.lucide_coins), null, Modifier.size(15.dp), tint = tint)
                Text(requirement.priceLabel, color = tint, fontWeight = FontWeight.Bold)
            }
        }
    }
}
