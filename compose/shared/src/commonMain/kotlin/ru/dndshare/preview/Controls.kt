package ru.dndshare.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.rollDice
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun Counter(label: String, value: Int, limits: IntRange, update: (Int) -> Unit) =
    ShareCounter(label, value, limits, onChange = update)

@Composable
internal fun ChooseRow(label: String, rows: List<Pair<String, String>>, selected: List<String>, choose: (String) -> Unit) =
    SharePicker(label, rows, { it.second }, { it.first in selected }, "Выбрать", "Выбрано",
        "Нет доступных вариантов", "Закрыть", "Поиск") { choose(it.first) }

@Composable
internal fun ScrollTabs(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    ShareTabs(tabs, selected, onSelect = onSelect)

@Composable
internal fun SearchField(value: String, hint: String = "Поиск", change: (String) -> Unit) {
    ShareField(value, change, Modifier.fillMaxWidth(), singleLine = true,
        placeholder = { Text(hint) }, leadingIcon = { Icon(painterResource(Res.drawable.lucide_search), null) },
        trailingIcon = if (value.isBlank()) null else {
            { ShareIconButton({ change("") }) { Icon(painterResource(Res.drawable.lucide_x), "Очистить") } }
        })
}

@Composable
internal fun SectionHeading(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text(count.toString(), Modifier.background(Share.colors.raised, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 7.dp, vertical = 3.dp), color = Share.colors.secondary, fontSize = 11.sp, lineHeight = 16.sp)
        HorizontalDivider(Modifier.weight(1f), color = Share.colors.border)
    }
}

internal fun plain(raw: String): String = raw
    .replace(Regex("(?i)<(?:br\\s*/?|/p|/li|/h[1-6]|/tr)>"), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
    .replace(Regex("\n{3,}"), "\n\n").trim()

@Composable
internal fun Dice() {
    var expression by remember { mutableStateOf("1d20") }
    var result by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareField(expression, { expression = it.take(80) }, Modifier.weight(1f), singleLine = true,
            label = { Text("Формула") })
        ShareButton({
            result = runCatching {
                val roll = rollDice(expression.replace("к", "d"))
                roll.dice.joinToString(" + ") + "   →   " + roll.total
            }.getOrElse { "Проверьте формулу броска" }
        }) { Text("Бросить") }
    }
    if (result.isNotEmpty()) ShareHeading(result)
}
