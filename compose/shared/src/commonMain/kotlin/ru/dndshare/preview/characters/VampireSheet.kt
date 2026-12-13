package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun VampireSheet(editor: SheetEditor) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    val sections = if (wide) listOf("База", "Личность", "Заметки")
        else listOf("База", "Характеристики", "Способности", "Преимущества", "Личность", "Заметки")
    var tab by rememberSaveable { mutableStateOf("База") }
    val current = tab.takeIf { it in sections } ?: "База"
    ScrollTabs(sections, sections.indexOf(current).coerceAtLeast(0)) { tab = sections[it] }
    key(current) {
        Page {
            when {
                current == "База" && wide -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { VampireBase(editor) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { VampireGroups(editor, 0..2); Advantages(editor) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { VampireGroups(editor, 3..5) }
                }
                current == "База" -> VampireBase(editor)
                current == "Характеристики" -> VampireGroups(editor, 0..2)
                current == "Способности" -> VampireGroups(editor, 3..5)
                current == "Преимущества" -> Advantages(editor)
                current == "Личность" -> EditableText(editor, "Слабость клана", listOf("clan_weakness"), true)
                current == "Заметки" -> EditableText(editor, "Заметки", listOf("notes"), true)
            }
        }
    }
}

@Composable
private fun VampireBase(editor: SheetEditor) {
    val values = editor.sheet.values
    ShareTile(Modifier.fillMaxWidth()) {
        EditableText(editor, "Имя персонажа", listOf("char_name"))
        if (editor.owner) PortraitField(values["ava"] as? JsonObject, false, editor.enabled) { image ->
            editor.set(listOf("ava"), image ?: JsonNull)
        } else Artwork(editor.sheet.portrait, editor.sheet.name, Modifier.fillMaxWidth().height(226.dp))
        for ((key, label) in listOf("clan" to "Клан", "nature" to "Натура", "mask" to "Маска",
            "persona" to "Амплуа", "sire" to "Сир")) EditableText(editor, label, listOf(key))
    }
    ShareTile(Modifier.fillMaxWidth(), gap = 4.dp) {
        ShareHeading("Здоровье")
        val health = values["health"].arrayValue()
        woundLevels.forEachIndexed { index, (name, penalty) ->
            val severity = when ((health.getOrNull(index) as? JsonPrimitive)?.contentOrNull) {
                "bashing" -> "/"
                "lethal" -> "Х"
                "aggravated" -> "✳"
                else -> "□"
            }
            ShareValueRow(listOf(name, penalty).filter(String::isNotBlank).joinToString("  "), severity,
                filled = severity != "□", onClick = if (!editor.enabled) null else ({
                    editor.set(listOf("health"), nextWound(values, index))
                }))
        }
        ShareHeading("Запас крови")
        val pool = values["blood_pool"].objectValue()
        val maximum = pool["max"].number(20).coerceAtLeast(1)
        val current = pool["current"].number().coerceIn(0, maximum)
        if (editor.enabled) {
            Counter("Максимум", maximum, 1..Int.MAX_VALUE) { editor.set(listOf("blood_pool"), changeBlood(pool, it, current)) }
            Counter("Осталось", current, 0..maximum) { editor.set(listOf("blood_pool"), changeBlood(pool, maximum, it)) }
        } else ShareValueRow("Осталось", "$current / $maximum")
        if (maximum <= 100) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (i in 1..maximum) {
                    Box(Modifier.size(25.dp).clickable(enabled = editor.enabled, role = Role.Button) {
                        editor.set(listOf("blood_pool"), changeBlood(pool, maximum, if (current == i) i-1 else i))
                    }.semantics { contentDescription = "Запас крови · $i" }.padding(4.dp)
                        .background(if (i <= current) Share.colors.danger else Share.colors.raised, MaterialTheme.shapes.small))
                }
            }
        }
    }
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading("Опыт")
        for ((key,label) in listOf("xp_total" to "Всего", "xp_spent" to "Потрачено")) {
            val amount = values[key].number().coerceAtLeast(0)
            if (editor.enabled) Counter(label, amount, 0..Int.MAX_VALUE) { editor.set(listOf(key), JsonPrimitive(it)) }
            else ShareValueRow(label, amount.toString())
        }
        val money = values["money"].objectValue()
        val amounts = money["amounts"].objectValue()
        val dollars = amounts["1"].number()
        if (editor.enabled) Counter("Доллары", dollars, 0..Int.MAX_VALUE) { amount ->
            editor.set(listOf("money"), JsonObject(money + ("amounts" to JsonObject(amounts + ("1" to JsonPrimitive(amount))))))
        } else ShareValueRow("Доллары", dollars.toString())
    }
}

@Composable
private fun ScoreLine(label: String, score: Int, limit: Int, enabled: Boolean, change: (Int) -> Unit) {
    val buttons: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            for (i in 1..limit) {
                Box(Modifier.size(if (limit == 5) 30.dp else 25.dp)
                    .clickable(enabled = enabled, role = Role.Button) { change(if (i == score) score - 1 else i) }
                    .semantics { contentDescription = "$label · $i из $limit"; selected = i <= score }
                    .padding(5.dp).border(1.dp, Share.colors.muted, CircleShape)
                    .background(if (i <= score) Share.colors.text else Share.colors.raised, CircleShape))
            }
        }
    }
    if (limit > 5) {
        Text(label, fontSize = 14.sp)
        buttons()
    } else Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        buttons()
    }
}

@Composable
private fun VampireGroups(editor: SheetEditor, range: IntRange) {
    val values = editor.sheet.values
    for (index in range) {
        val (group, fields) = vtmPointGroups[index]
        ShareTile(Modifier.fillMaxWidth(), gap = 4.dp) {
            ShareHeading(group)
            for ((key, label) in fields) {
                ScoreLine(label, values[key].number(), if (index == 7) 10 else 5, editor.enabled) {
                    editor.set(listOf(key), JsonPrimitive(it))
                }
            }
        }
    }
}

@Composable
private fun Advantages(editor: SheetEditor) {
    val values = editor.sheet.values
    for ((key,label) in listOf("disciplines" to "Дисциплины", "backgrounds" to "Дополнения")) {
        ShareTile(Modifier.fillMaxWidth()) {
            ShareHeading(label)
            val rows = values[key].arrayValue()
            repeat(5) { index ->
                val row = rows.getOrNull(index).objectValue()
                val original = row.text("name")
                var name by remember(original) { mutableStateOf(original) }
                if (editor.owner) {
                    ShareField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("Название") })
                    if (name != original) ShareTextButton({
                        editor.set(listOf(key), editVampireRow(values, key, index, name = name))
                    }, enabled = editor.enabled) { Text("Сохранить") }
                }
                ScoreLine(if (editor.owner) "Ранг" else original.ifBlank { "—" },
                    row["value"].number(), 5, editor.enabled) {
                    editor.set(listOf(key), editVampireRow(values, key, index, name = name, points = it))
                }
            }
        }
    }
    VampireGroups(editor, 6..7)
}
