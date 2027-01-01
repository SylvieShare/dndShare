package ru.dndshare.preview

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.rollDice
import ru.dndshare.client.character.randomDndName
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** A stepper for narrow cards where the visible label already sits above the value. */
@Composable
internal fun CompactCounter(label: String, value: Int, limits: IntRange, update: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        ShareIconButton({ update(value - 1) }, Modifier.size(44.dp), enabled = value > limits.first) {
            Icon(painterResource(Res.drawable.lucide_minus), "$label −1", Modifier.size(18.dp))
        }
        Text(value.toString(), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            fontWeight = FontWeight.Bold, color = Share.colors.highlight, fontSize = 21.sp)
        ShareIconButton({ update(value + 1) }, Modifier.size(44.dp), enabled = value < limits.last) {
            Icon(painterResource(Res.drawable.lucide_plus), "$label +1", Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun Counter(label: String, value: Int, limits: IntRange, update: (Int) -> Unit) =
    ShareCounter(label, value, limits, onChange = update)

@Composable
internal fun ChooseRow(label: String, rows: List<Pair<String, String>>, selected: List<String>, choose: (String) -> Unit) =
    ChooseRow(label,rows,selected,emptyMap(),choose)

@Composable
internal fun ChooseRow(label:String,rows:List<Pair<String,String>>,selected:List<String>,
    unavailable:Map<String,String>,choose:(String)->Unit) {
    ShareChoiceMenu(label,rows,{it.second},{it.first in selected},"Выбрать",{ "Выбрано · $it" },
        "Нет доступных вариантов","Ничего не найдено",
        search={ query,change -> SearchField(query,change=change) },
        unavailable={unavailable[it.first]},selectedIcon={
            Icon(painterResource(Res.drawable.lucide_circle_check),"Выбрано",
                Modifier.size(18.dp),tint=Share.colors.highlight)
        }) { choose(it.first) }
}

@Composable
internal fun ScrollTabs(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    ShareTabs(tabs, selected, onSelect = onSelect)

@Composable
internal fun SearchField(value: String, hint: String = "Поиск", change: (String) -> Unit) {
    ShareSearchField(value, change, hint, Modifier.fillMaxWidth(),
        leading = { Icon(painterResource(Res.drawable.lucide_search), null, tint = Share.colors.muted) },
        trailing = if (value.isBlank()) null else ({
            ShareIconButton({ change("") }, Modifier.size(36.dp)) {
                Icon(painterResource(Res.drawable.lucide_x), "Очистить", Modifier.size(16.dp))
            }
        }))
}

@Composable
internal fun SectionHeading(title:String, count:Int, expanded:Boolean=false, toggle:(()->Unit)?=null) {
    val label: @Composable () -> Unit = { ShareTitle(title, style = MaterialTheme.typography.labelLarge) }
    val badge: @Composable () -> Unit = {
        Text(count.toString(), Modifier.background(Share.colors.raised, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 7.dp, vertical = 3.dp), color = Share.colors.secondary, fontSize = 11.sp, lineHeight = 16.sp)
    }
    val spacing=Arrangement.spacedBy(10.dp)
    if (toggle==null) {
        Row(Modifier.fillMaxWidth().padding(top=12.dp),horizontalArrangement=spacing,verticalAlignment=Alignment.CenterVertically) {
            label()
            badge()
            HorizontalDivider(Modifier.weight(1f),color=Share.colors.border)
        }
    } else {
        val angle by animateFloatAsState(if (expanded) 90f else 0f,tween(if (LocalReducedMotion.current) 0 else 160))
        ShareTextButton(toggle,Modifier.fillMaxWidth().semantics {
            stateDescription=if (expanded) "Развёрнуто" else "Свёрнуто"
        }) {
            Icon(painterResource(Res.drawable.lucide_chevron_right),null,Modifier.size(18.dp).rotate(angle))
            Row(Modifier.weight(1f).padding(horizontal=10.dp),horizontalArrangement=spacing,
                verticalAlignment=Alignment.CenterVertically) {
                label()
                HorizontalDivider(Modifier.weight(1f),color=Share.colors.border)
            }
            badge()
        }
    }
}

internal fun plain(raw: String): String = raw
    .replace(Regex("(?i)<(?:br\\s*/?|/p|/li|/h[1-6]|/tr)>"), "\n")
    .replace(Regex("(?i)</t[dh]>\\s*<t[dh][^>]*>")," · ")
    .replace(Regex("<[^>]+>"), "")
    .let(::decodeEntities).replace('\u00a0',' ')
    .replace(Regex("\n{3,}"), "\n\n").trim()

@Composable
internal fun Dice() {
    var expression by remember { mutableStateOf("1d20") }
    val notices = LocalNotices.current
    var result by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareField(expression, { expression = it.take(80) }, Modifier.weight(1f), singleLine = true,
            label = { Text("Формула") })
        ShareButton({
            result = runCatching {
                val roll = rollDice(expression.replace("к", "d"))
                notices.roll(expression, roll)
                ""
            }.getOrElse { "Проверьте формулу броска" }
        }) { Text("Бросить") }
    }
    if (result.isNotEmpty()) ShareHeading(result)
}

@Composable
internal fun Tint(color: String, change: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (tint in listOf("#ffb05b", "#fff2cf", "#a38bfc", "#79bbff", "#49d89c", "#e47282")) {
            ShareChip(tint == color, { change(tint) }, Modifier.semantics { contentDescription = "Цвет $tint" }) {
                Box(Modifier.size(14.dp).background(Color(tint.drop(1).toInt(16) or 0xff000000.toInt()), CircleShape))
            }
        }
    }
}

@Composable
internal fun DndNameField(value:String,race:String,label:String,enabled:Boolean,onName:(String)->Unit) {
    ShareField(value,onName,Modifier.fillMaxWidth(),singleLine=true,enabled=enabled,label={ Text(label) },
        trailingIcon={
            ShareIconButton({ onName(randomDndName(race,value)) },enabled=enabled) {
                Icon(painterResource(Res.drawable.lucide_dices),"Случайное имя",Modifier.size(20.dp))
            }
        })
}
