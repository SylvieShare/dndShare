package ru.dndshare.preview.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun participantHealthAddress(view: SessionView, player: JsonObject): String? {
    if (!view.master || player["canOpenSheet"] != JsonPrimitive(true) || player.text("charUuid").isBlank()) return null
    val data = player["data"].objectValue()
    val values = data["values"].objectValue()
    val red = view.session.systemName == "Cyberpunk" || data.text("system") == "cyberpunk-red"
    val pool = values[if (red) "health" else "hp"] as? JsonObject ?: return null
    if ((pool["current"] as? JsonPrimitive)?.intOrNull == null) return null
    if (red && values["stats"] !is JsonObject) return null
    return participantSheetAddress(view,player) + "&tab=health"
}

@Composable
internal fun ParticipantActions(
    view: SessionView, player: JsonObject, commands: RosterActions, close: () -> Unit,
    order: @Composable () -> Unit = {},
) {
    val nav = LocalNav.current
    val repo = LocalSpace.current.sessions
    val action = commands.action
    if (player["canOpenSheet"] == JsonPrimitive(true) && player.text("charUuid").isNotBlank()) {
        ShareActionItem("Открыть лист",icon={ Icon(painterResource(Res.drawable.lucide_book_open),null) }) {
            close()
            nav.go(participantSheetAddress(view,player))
        }
        participantHealthAddress(view,player)?.let { path ->
            ShareActionItem("Калькулятор ХП",icon={ Icon(painterResource(Res.drawable.lucide_heart),null) }) {
                close()
                nav.go(path)
            }
        }
    }
    if (!view.master) return
    val id = player["charId"].referenceId() ?: return
    val color = player.text("color")
    ShareSubmenu("Назначить цвет", close, icon = {
        val tint = colorFromHex(color,Share.colors.secondary)
        Icon(painterResource(Res.drawable.lucide_palette),null,tint=tint)
    }) { done ->
        ParticipantColors(color,!action.busy) { next ->
            done()
            if (!action.busy && !color.equals(next.orEmpty(),ignoreCase=true)) {
                action.run { repo.participantColor(view,id,next); commands.refresh() }
            }
        }
    }
    order()
    ShareMenuDivider()
    ShareActionItem("Исключить",danger=true,enabled=!action.busy,icon={
        Icon(painterResource(Res.drawable.lucide_door_open),null)
    }) { close(); commands.remove(player) }
}

// Same order as the session picker in share-ui. Save a literal colour so a
// participant keeps the same mark when the viewer changes the theme.
internal val participantColors = listOf(
    "#ef4444", "#f97316", "#f59e0b", "#eab308", "#84cc16", "#22c55e",
    "#10b981", "#14b8a6", "#06b6d4", "#0ea5e9", "#3b82f6", "#6366f1",
    "#8b5cf6", "#7c5cff", "#a855f7", "#d946ef", "#ec4899", "#f43f5e",
    "#f87171", "#fbbf24", "#4ade80", "#38bdf8", "#c084fc", "#94a3b8",
)

@Composable
private fun ParticipantColors(selected: String, enabled: Boolean, change: (String?) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        for (row in participantColors.chunked(6)) Row(Modifier.fillMaxWidth()) {
            for (hex in row) {
                val active = selected.equals(hex,ignoreCase=true)
                val color = colorFromHex(hex,Share.colors.secondary)
                Box(Modifier.weight(1f).height(44.dp).clip(CircleShape)
                    .selectable(active,enabled,Role.RadioButton) { change(hex) }
                    .semantics { contentDescription = "Цвет $hex" }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(32.dp).background(color,CircleShape),contentAlignment=Alignment.Center) {
                        if (active) Icon(painterResource(Res.drawable.lucide_circle_check),null,Modifier.size(20.dp),
                            tint=if (color.luminance() > .18f) Color.Black else Color.White)
                    }
                }
            }
        }
    }
    ShareActionItem("Без метки",selected=selected.isBlank(),enabled=enabled,icon={
        Icon(painterResource(Res.drawable.lucide_x), null)
    }) { change(null) }
}
