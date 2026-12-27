package ru.dndshare.preview.sessions

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun ChallengeSetup(desk: EncounterSession, ids: Set<String>) {
    val red = desk.view.session.systemName == "Cyberpunk"
    val abilities = rememberRequest(red) {
        if (red) redCore().stats.map { it.text("key") to it.text("name") }
        else creationStats.zip(statTitles)
    }
    val rows = desk.board?.rows.orEmpty().filter { it.text("uid") in ids && it.text("position") != "dead" }
    val close = { desk.state.challengeSetup = null }
    var selected by remember(red) { mutableStateOf(if (red) "REF" else "DEX") }
    var save by remember { mutableStateOf(false) }
    val title = abilities.value?.firstOrNull { it.first == selected }?.second
    FormDialog(onDismissRequest = close, scrollable = true, title = { ShareHeading("Испытание · " + ids.size) },
        confirmButton = {
            ShareButton({
                desk.challenge(ids, selected, requireNotNull(title), save)
                close()
            }, enabled = desk.ready && title != null && rows.size == ids.size) {
                Icon(painterResource(Res.drawable.lucide_dices), null, Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
                Text("Бросить выбранным")
            }
        },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } },
        text = {
            Loaded(abilities) { fields ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (rows.size != ids.size) ShareHint("Состав изменился. Выберите участников заново.")
                    ChooseRow("Характеристика", fields, listOf(selected)) { selected = it }
                    if (!red) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Спасбросок", Modifier.weight(1f))
                        ShareSwitch(save, { save = it })
                    }
                }
            }
        })
}

@Composable
internal fun RowScope.ChallengeRow(desk: EncounterSession, row: JsonObject, name: String, content: @Composable ColumnScope.() -> Unit) {
    val uid = row.text("uid")
    val challenge = desk.visibleChallenge
    val result = challenge?.get("results").objectValue()[uid] as? JsonObject
    val pending = uid in desk.state.rolling
    Box(Modifier.weight(1f).heightIn(min = 60.dp)) {
        Column(Modifier.fillMaxWidth(), content = content)
        if ((pending || result != null) && row.text("position") != "dead") {
            var show by remember(result, pending) { mutableStateOf(true) }
            val key = challenge?.text("ability").orEmpty()
            val index = creationStats.indexOf(key)
            val title = if (pending) desk.state.rollingTitle else statTitles.getOrNull(index) ?: key
            val save = if (pending) desk.state.rollingSave else challenge?.get("savingThrow") == JsonPrimitive(true)
            val label = when {
                desk.view.session.systemName == "Cyberpunk" -> title
                save -> "Спасбросок · $title"
                else -> "Проверка · $title"
            }
            BoxWithConstraints(Modifier.matchParentSize().clipToBounds(), contentAlignment = Alignment.CenterEnd) {
                val resultWidth = if (maxWidth < 430.dp) maxWidth else 248.dp
                androidx.compose.animation.AnimatedVisibility(show,
                    enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut()) {
                    Row(Modifier.width(resultWidth).fillMaxHeight().background(Share.colors.header, MaterialTheme.shapes.small)
                        .clickable(onClickLabel = "Скрыть испытание") { show = false }.padding(start = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("$name · $label", fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, color = Share.colors.secondary)
                            key(result, pending) { ChallengeDice(result, pending, desk.state.rollingAgain, desk.view.session.systemName == "Cyberpunk") }
                        }
                        if (index >= 0 && result != null) Column {
                            for ((mode, icon) in listOf("advantage" to Res.drawable.lucide_arrow_up, "disadvantage" to Res.drawable.lucide_arrow_down)) {
                                val action = if (mode == "advantage") "Преимущество" else "Помеха"
                                ShareIconButton({ desk.challenge(setOf(uid), key, title, save, mode) },
                                    Modifier.size(30.dp), enabled = !pending && desk.ready) {
                                    Icon(painterResource(icon), action, Modifier.size(18.dp),
                                        tint = if (mode == "advantage") Share.colors.success else Share.colors.danger)
                                }
                            }
                        }
                        ShareIconButton({ show = false }, Modifier.size(26.dp)) {
                            Icon(painterResource(Res.drawable.lucide_x), "Скрыть", Modifier.size(14.dp))
                        }
                    }
                }
                if (!show) ShareIconButton({ show = true }, Modifier.align(Alignment.TopEnd).size(28.dp).background(Share.colors.header)) {
                    Icon(painterResource(Res.drawable.lucide_dices), "Показать испытание", Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ChallengeDice(result: JsonObject?, pending: Boolean, again: Boolean, red: Boolean) {
    val row = result.orEmpty()
    val sides = if (red) 10 else 20
    val old = row["roll"].number(1)
    val faces = when {
        pending && again -> listOf(old, 1)
        pending -> listOf(1)
        else -> row["rolls"].arrayValue().map { it.number() }.ifEmpty { listOf(old) }.take(2)
    }
    val keep = faces.size == 2 && (if (pending) again else row["revision"].number() > 0)
    val motion = rememberRollMotion(pending)
    val parts = remember(faces, sides) { listOf(buildJsonObject {
        put("kind", "dice"); put("sides", sides); put("rolls", JsonArray(faces.map(::JsonPrimitive)))
    }) }
    val frame = rollFrame(parts, "", motion.tick, pending)
    val shown = frame.parts.first()["rolls"].arrayValue()
    val dropped = row["dropped"].arrayValue().map { it.number() }
    val stroke = Share.colors.secondary
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (i in faces.indices) {
            val fixed = keep && i == 0
            val discard = frame.settled && i in dropped
            SystemDie(sides, 30.dp, if (fixed) faces[i] else shown[i].number(),
                modifier = Modifier.rollTumble(if (fixed) null else motion).alpha(if (discard) .42f else 1f)
                    .drawWithContent {
                        drawContent()
                        if (discard) drawLine(stroke, Offset(0f, size.height), Offset(size.width, 0f), 1.5.dp.toPx())
                    })
        }
        if (!pending) {
            Text(signed(row["bonus"].number() + row["extraTotal"].number()), fontSize = 13.sp, color = Share.colors.secondary)
            Text(if (frame.settled) "= " + row["total"].number() else "…", fontWeight = FontWeight.Bold,
                color = Share.colors.highlight, fontSize = 16.sp)
        }
    }
}
