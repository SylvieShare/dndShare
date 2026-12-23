package ru.dndshare.preview.catalogue

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun RuleExample(section: JsonObject) {
    val type = section.text("visual")
    if (type.isEmpty()) return
    val entries = section["samples"].arrayValue().filterIsInstance<JsonObject>()
    key(type) {
        if (type == "game-loop") GameLoop(entries) else ShareTile(Modifier.fillMaxWidth(), gap = 12.dp) {
            when (type) {
                "character-sheet" -> SheetExample(entries)
                "d20-check" -> CheckExample()
                "combat-turn" -> TurnExample()
                "combat-actions" -> ActionExamples(section["samples"].objectValue())
                "attack-flow" -> AttackExample()
                "health-flow" -> HealthExample(entries)
                "spellcasting" -> SpellExample(entries)
                "conditions" -> Conditions(entries)
            }
        }
    }
}

@Composable
private fun GameLoop(rows: List<JsonObject>) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val images = listOf(Res.drawable.game_loop_1_situation, Res.drawable.game_loop_2_action,
        Res.drawable.game_loop_3_resolution, Res.drawable.game_loop_4_consequences)
    val row = rows.getOrNull(page) ?: return
    val picture = images.getOrNull(page) ?: return
    val icons = listOf(Res.drawable.lucide_scroll_text, Res.drawable.lucide_gauge,
        Res.drawable.lucide_dices, Res.drawable.lucide_sparkles)
    val colors = listOf(Share.colors.info, Share.colors.highlight, Share.colors.warning, Share.colors.success)
    val phone = LocalWindow.current == ShareWindow.Phone
    val card: @Composable (Int, Modifier) -> Unit = { index, modifier ->
        val tint = colors[index]
        ShareTile(modifier, onClick = { page = index }, color = lerp(Share.colors.surface, tint, .08f), gap = 7.dp) {
            Icon(painterResource(icons[index]), null, Modifier.size(34.dp)
                .background(tint.copy(alpha = .14f), MaterialTheme.shapes.small).padding(9.dp), tint = tint)
            Spacer(Modifier.height(3.dp))
            Kicker("0" + (index + 1))
            Display(rows[index].text("title"), 18f)
            ShareHint(rows[index].text("summary"))
        }
    }
    if (phone) rows.indices.forEach { card(it, Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.indices.forEach { index ->
            if (index > 0) ReadingArrow()
            card(index, Modifier.weight(1f).fillMaxHeight())
        }
    }
    Kicker("Пример за столом")
    Display("Лиссара у разрушенного моста", 23f)
    val illustration: @Composable (Modifier) -> Unit = { modifier ->
        Image(painterResource(picture), row.text("imageAlt"), modifier.aspectRatio(1.7f), contentScale = ContentScale.Crop)
    }
    val lines: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Kicker("Шаг " + (page + 1) + " из " + rows.size)
            Display(row.text("title"), 23f)
            for (line in row["dialogue"].arrayValue().filterIsInstance<JsonObject>()) {
                Kicker(line.text("role"))
                Text(line.text("text"))
            }
        }
    }
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        if (phone) {
            illustration(Modifier.fillMaxWidth())
            lines(Modifier.fillMaxWidth())
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            illustration(Modifier.weight(1.4f))
            lines(Modifier.weight(1f))
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        ShareTextButton({ page-- }, enabled = page > 0) { Text("Назад") }
        Text("${page + 1} / ${rows.size}")
        ShareButton({ page++ }, enabled = page < rows.lastIndex) { Text("Далее") }
    }
}

@Composable
private fun SheetExample(rows: List<JsonObject>) {
    var selected by rememberSaveable { mutableStateOf("stealth") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            ShareTile(onClick = { selected = row.text("key") }, selected = selected == row.text("key"),
                color = Share.colors.raised, padding = PaddingValues(10.dp)) {
                ShareHint(row.text("label"))
                Display(row.text("value"), 23f)
                row.text("detail").takeIf(String::isNotBlank)?.let { ShareHint(it) }
            }
        }
    }
    rows.find { it.text("key") == selected }?.let {
        ShareHeading(it.text("title"))
        Text(it.text("text"))
        Text(it.text("formula"), color = Share.colors.highlight)
    }
}

@Composable
private fun CheckExample() {
    var mode by rememberSaveable { mutableIntStateOf(1) }
    var first by rememberSaveable { mutableIntStateOf(12) }
    var other by rememberSaveable { mutableIntStateOf(17) }
    ScrollTabs(listOf("Помеха", "Обычно", "Преимущество"), mode) {
        mode = it
        first = 12
        other = if (mode == 0) 7 else 17
    }
    val kept = when (mode) {
        0 -> minOf(first, other)
        2 -> maxOf(first, other)
        else -> first
    }
    Kicker("Скрытность · Ловкость")
    if (mode != 1) ShareHint("Два d20 · $first и $other · выбираем " + if (mode == 0) "меньший" else "больший")
    Display("$kept + 3 + 2 = " + (kept + 5), 30f)
    ShareHint("Ловкость 16 даёт +3, владение навыком добавляет +2.")
    ShareButton({
        first = rollDice("1d20").total
        if (mode != 1) other = rollDice("1d20").total
    }) { Text("Бросить " + if (mode == 1) "d20" else "два d20") }
}

@Composable
private fun TurnExample() {
    ShareValueRow("Перемещение", "10 фт. · подойти")
    ShareValueRow("Действие", "Атака", filled = true)
    ShareValueRow("Перемещение", "20 фт. · отойти")
    Text("Можно достать предмет и коротко заговорить. Бонусное действие доступно, когда его даёт правило.")
    ShareHeading("Реакция")
    ShareHint("Один ответ на подходящее событие. Восстанавливается в начале следующего хода.")
}

@Composable
private fun ActionExamples(data: JsonObject) {
    val type = data.text("type").toLongOrNull() ?: return
    val codes = data["codes"].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    val repo = LocalSpace.current.catalogue
    val nav = LocalNav.current
    val source = LocalEdition.current?.sourceId ?: return
    val updated by repo.revision.collectAsState()
    val request = rememberRequest(repo, source, type, updated, cache = { repo.cachedDictionary(source, type) }) {
        repo.handbookDictionary(source, type)
    }
    Loaded(request) { rows ->
        val actions = codes.mapNotNull { code -> rows.firstOrNull { it.code == code && it.userId == null } }
        if (actions.isEmpty()) ShareHint("Список стандартных действий пока пуст.")
        actions.forEach {
            Text(it.value, fontWeight = FontWeight.Bold)
            if (!it.desc.isNullOrBlank()) RichDescription(it.desc.orEmpty())
        }
    }
    ShareTextButton({ nav.go("/handbook/dictionary/$type") }) { Text("Открыть словарь действий") }
}

@Composable
private fun AttackExample() {
    var natural by rememberSaveable { mutableIntStateOf(10) }
    var damage by rememberSaveable { mutableStateOf<Int?>(null) }
    val critical = natural == 20
    val hit = natural != 1 && natural + 5 >= 14
    Kicker("Учебный бросок · КД 14")
    Display("$natural + 5 = " + (natural + 5), 30f)
    Text(when {
        critical -> "Критическое попадание"
        hit -> "Попадание"
        else -> "Промах"
    }, color = if (hit) Share.colors.success else Share.colors.warning)
    val formula = if (critical) "2d6+3" else "1d6+3"
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareButton({ natural = rollDice("1d20").total; damage = null }) { Text("Бросить d20") }
        ShareSecondaryButton({ damage = rollDice(formula).total }, enabled = hit) { Text("Урон · $formula") }
    }
    damage?.let { ShareHeading("Урон · $it") }
}

@Composable
private fun HealthExample(rows: List<JsonObject>) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    ScrollTabs(rows.map { it.text("label") }, selected) { selected = it }
    val hp = if (selected == 0) 18 else 0
    ShareValueRow("Хиты Лиры", "$hp / 24")
    LinearProgressIndicator(progress = { hp / 24f }, modifier = Modifier.fillMaxWidth())
    when (selected) {
        0 -> ShareHint("3 временных хита расходуются первыми.")
        1 -> ShareHint("Спасброски от смерти · 1 успех и 1 провал. Следующий бросок в начале хода.")
        else -> ShareHint("Три успеха. Лира без сознания, но больше не делает спасброски от смерти.")
    }
}

@Composable
private fun SpellExample(checks: List<JsonObject>) {
    Kicker("1 уровень · воплощение")
    ShareHeading("Лечащее слово")
    ShareValueRow("Время", "Бонусное действие")
    ShareValueRow("Дистанция", "60 футов")
    ShareValueRow("Компоненты", "В")
    ShareValueRow("Длительность", "Мгновенно")
    Text("Выбранное существо восстанавливает хиты без броска атаки или спасброска.")
    checks.forEachIndexed { index, row ->
        Text("${index + 1}. " + row.text("title"), fontWeight = FontWeight.SemiBold)
        ShareHint(row.text("text"))
    }
}

@Composable
private fun Conditions(rows: List<JsonObject>) {
    var selected by rememberSaveable { mutableStateOf("prone") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in rows) {
            val code = row.text("code")
            ShareChip(selected == code, { selected = code }) { Text(row.text("name")) }
        }
    }
    val entry = rows.find { it.text("code") == selected } ?: return
    ShareHeading(entry.text("name"))
    entry["effects"].arrayValue().forEach { Text("•  " + it.jsonPrimitive.content) }
}

// A bundled vector stays available before any fallback font is downloaded.
@Composable
internal fun ReadingArrow(back:Boolean=false) {
    Icon(painterResource(Res.drawable.lucide_arrow_left),null,Modifier.size(16.dp).rotate(if(back)0f else 180f),
        tint=Share.colors.muted)
}
