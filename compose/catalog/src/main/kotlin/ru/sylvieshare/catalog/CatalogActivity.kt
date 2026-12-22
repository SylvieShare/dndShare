package ru.sylvieshare.catalog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.DiceResult
import ru.dndshare.client.character.FormulaSource
import ru.dndshare.client.character.rollDice
import ru.dndshare.preview.*
import ru.dndshare.preview.characters.WeaponFormula
import ru.sylvieshare.ui.*
import ru.sylvieshare.ui.catalog.ShareCatalog

class CatalogActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            ShareTheme(DndColors, DndSizes) {
                DiceSurface { show ->
                    ShareCatalog("Кости", DndColors, DndSizes) { DiceGallery(show) }
                }
            }
        }
    }
}

@Composable
private fun DiceGallery(show: (String, DiceResult) -> Unit) {
    var size by remember { mutableIntStateOf(42) }
    var sides by remember { mutableIntStateOf(20) }
    var face by remember { mutableIntStateOf(20) }
    var mode by remember { mutableStateOf("Обычный") }
    var formula by remember { mutableStateOf("2d6 + 3") }
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading("Кости")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (value in listOf(24, 37, 42, 56))
                ShareChip(size == value, { size = value }) { Text("$value") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (value in listOf(4, 6, 8, 10, 12, 20, 100)) {
                ShareTile(onClick = { sides = value; face = value }, selected = value == sides,
                    color = Share.colors.raised, padding = PaddingValues(6.dp)) {
                    Box(Modifier.size(size.coerceAtLeast(36).dp), contentAlignment = Alignment.Center) {
                        SystemDie(value, size.dp)
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ShareButton({
                val result = rollDice("1d$sides")
                face = result.total
                show("d$sides", result)
            }) { Text("Бросить d$sides") }
            SystemDie(sides, 56.dp, face)
        }
    }
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading("Режим броска")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label, code) in listOf("Обычный" to null, "Преимущество" to "advantage", "Помеха" to "disadvantage")) {
                ShareChip(mode == label, { mode = label }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val tint = when (code) {
                            "advantage" -> Share.colors.success
                            "disadvantage" -> Share.colors.danger
                            else -> Share.colors.highlight
                        }
                        SystemDie(20, 26.dp, tint = tint, mode = code)
                        Text(label)
                    }
                }
            }
        }
        WeaponFormula(listOf(FormulaSource(mode, if (mode == "Обычный") "1d20" else "2d20"),
            FormulaSource("Магия оружия", "3"), FormulaSource("Владение", "2")), Share.colors.highlight)
    }
    ShareTile(Modifier.fillMaxWidth()) {
        ShareHeading("Формула урона")
        ShareField(formula, { formula = it }, Modifier.fillMaxWidth(), singleLine = true)
        val valid = remember(formula) { runCatching { rollDice(formula) { 1 } }.isSuccess }
        if (valid) WeaponFormula(listOf(FormulaSource("Оружие", formula)), Share.colors.warning, "Рубящий")
        else ShareHint("Пример формулы · 2d6 + 3")
        ShareButton({ show(formula, rollDice(formula)) }, enabled = valid) { Text("Бросить") }
    }
}
