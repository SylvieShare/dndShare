package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.FeatureAction
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** Shortcuts use exactly the same labelled nodes and delivery as inline taps. */
@Composable
internal fun ActionRollMenu(action:FeatureAction,withLabel:Boolean=false) {
    val entries=remember(action.description) { descriptionRolls(action.description) }
    if (entries.isEmpty()) return
    val origin=remember(action) { RichRollOrigin(action.feature?.item,action.title) }
    CompositionLocalProvider(LocalRichRollOrigin provides origin) {
        val roll=rememberDescriptionRoll()
        var open by remember(action) { mutableStateOf(false) }
        Box {
            if (withLabel) ShareTextButton({ open=true }) {
                Icon(painterResource(Res.drawable.lucide_dices),null,Modifier.size(17.dp))
                Text("Броски · "+entries.size)
            } else ShareIconButton({ open=true },Modifier.size(34.dp)) {
                Icon(painterResource(Res.drawable.lucide_dices),"Броски · "+action.title,
                    Modifier.size(19.dp),tint=Share.colors.highlight)
            }
            if (open) ShareActionMenu({open=false},anchor=ShareMenuAnchor.End,width=294.dp,
                header={ ShareMenuLabel(action.title) }) {
                for (entry in entries) {
                    val compact=entry.width<=148
                    val label=when {
                        compact && entry.label==entry.formula -> "Бросок"
                        compact || entry.label==entry.formula -> entry.label
                        else -> entry.label+" · "+entry.formula
                    }
                    ShareActionItem(label,icon={ Icon(painterResource(Res.drawable.lucide_dices),null) },
                        trailing=if (compact) ({ DiceExpression(entry.expression,dieTint=origin.dieTint(entry),compact=true) }) else null,
                        onClick=shareMenuExitAction { open=false;roll(entry) })
                }
            }
        }
    }
}
