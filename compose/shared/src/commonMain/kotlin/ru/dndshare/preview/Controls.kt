package ru.dndshare.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.rollDice
import ru.dndshare.client.character.randomDndName
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun Counter(label: String, value: Int, limits: IntRange, update: (Int) -> Unit) =
    ShareCounter(label, value, limits, onChange = update)

@Composable
internal fun ChooseRow(label: String, rows: List<Pair<String, String>>, selected: List<String>, choose: (String) -> Unit) =
    ChooseRow(label,rows,selected,emptyMap(),choose)

@Composable
internal fun ChooseRow(label:String,rows:List<Pair<String,String>>,selected:List<String>,
    unavailable:Map<String,String>,choose:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        val chosen = rows.filter { it.first in selected }
        val value = when (chosen.size) {
            0 -> "Выбрать"
            1 -> chosen.first().second
            else -> "Выбрано · " + chosen.size
        }
        ShareValueRow(label, value, filled=true, onClick={ open=true })
        if (open) ActionMenu({ open=false }, anchored=true, title={ ShareHeading(label) }) {
            var query by remember { mutableStateOf("") }
            val filtered = rows.filter { it.second.contains(query.trim(),ignoreCase=true) }
            Column {
                if (rows.size>7) SearchField(query) { query=it }
                if (filtered.isEmpty()) ShareHint(if (rows.isEmpty()) "Нет доступных вариантов" else "Ничего не найдено")
                LazyColumn {
                    items(filtered) { (key,title) ->
                        val reason=unavailable[key]
                        if (reason!=null) Column(Modifier.fillMaxWidth().padding(10.dp)) {
                            Text(title,color=Share.colors.muted)
                            ShareHint(reason)
                        } else ShareValueRow(title,"",filled=key in selected,onClick={ open=false; choose(key) }) {
                            if (key in selected) Icon(painterResource(Res.drawable.lucide_circle_check),
                                "Выбрано",Modifier.size(18.dp),tint=Share.colors.highlight)
                        }
                    }
                }
            }
        }
    }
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
internal fun SectionHeading(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ShareTitle(title, style = MaterialTheme.typography.labelLarge)
        Text(count.toString(), Modifier.background(Share.colors.raised, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 7.dp, vertical = 3.dp), color = Share.colors.secondary, fontSize = 11.sp, lineHeight = 16.sp)
        HorizontalDivider(Modifier.weight(1f), color = Share.colors.border)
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
