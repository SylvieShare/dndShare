package ru.dndshare.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class Feature(
    val path: String, val icon: DrawableResource, val kind: String, val title: String,
    val description: String, val action: String, val framed: Boolean,
)

internal val features = listOf(
    Feature("/chars", Res.drawable.lucide_users, "Лист персонажа", "Герой целиком — без перелистывания",
        "Характеристики, ресурсы, заклинания, инвентарь и заметки живут в одном листе и меняются прямо во время игры.",
        "Открыть персонажей", true),
    Feature("/chars/new", Res.drawable.lucide_wand_sparkles, "Визард создания", "Не заполняйте лист с нуля",
        "Раса, класс, предыстория, характеристики и снаряжение — шаг за шагом, с проверкой важных выборов.",
        "Собрать героя", false),
    Feature("/handbook", Res.drawable.lucide_book_open, "Справочник", "Найдите нужное до следующего хода",
        "Заклинания, способности, предметы и существа собраны по типам и доступны через быстрый поиск.",
        "Искать в справочнике", false),
    Feature("/sessions", Res.drawable.lucide_scroll_text, "Сессии", "Кампания не рассыпается по чатам",
        "Сцены, участники, заметки, музыка и ход приключения остаются связаны в одном рабочем пространстве мастера и игроков.",
        "Перейти к сессиям", true),
)

@Composable
internal fun Tools(width: Float, open: (String) -> Unit) {
    val layout = HomeLayout(width)
    Spacer(Modifier.height(if (layout.compact) 28.dp else 34.dp))
    FlowRow(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Kicker("Четыре пространства · один контекст")
            Display("Выберите, что нужно сейчас", (width * .035f).coerceIn(28f, 42f))
        }
        Text(
            "Начните с любого раздела: персонажи, материалы и история кампании останутся рядом по ходу игры.",
            modifier = Modifier.widthIn(max = 430.dp), color = Share.colors.muted, fontSize = 12.sp, lineHeight = 19.sp,
        )
    }
    Spacer(Modifier.height(18.dp))
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (layout.stacked) {
            features.forEach { FeatureTile(it, layout, Modifier.fillMaxWidth(), open) }
        } else {
            features.chunked(2).forEach { pair ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pair.forEach { item ->
                        val share = if (!layout.wideCards) 6f else if (item.framed) 7f else 5f
                        FeatureTile(item, layout, Modifier.weight(share).fillMaxHeight(), open)
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureTile(item: Feature, layout: HomeLayout, modifier: Modifier, open: (String) -> Unit) {
    val colors = Share.colors
    ShareTile(
        modifier = modifier.heightIn(min = when { layout.stackedActions -> 260.dp; layout.compact -> 238.dp; layout.stacked -> 230.dp; else -> 246.dp }),
        framed = item.framed, onClick = { open(item.path) },
        color = if (item.framed) colors.surface else lerp(colors.surface, colors.accent, .085f),
        padding = PaddingValues(if (layout.compact) 21.dp else 24.dp), gap = 0.dp,
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(if (layout.wideCards) .61f else 1f)) {
                Icon(
                    painterResource(item.icon), null,
                    Modifier.size(35.dp).background(lerp(colors.raised, colors.accent, .12f), MaterialTheme.shapes.medium).padding(8.dp),
                    tint = colors.highlight,
                )
                Spacer(Modifier.height(13.dp))
                Kicker(item.kind)
                Spacer(Modifier.height(5.dp))
                Display(item.title, (layout.width * .022f).coerceIn(22f, 29f))
                Text(
                    item.description, Modifier.padding(top = 11.dp, bottom = 18.dp),
                    color = colors.secondary, fontSize = 11.sp, lineHeight = 17.sp,
                )
            }
            if (layout.wideCards) {
                Miniature(item.path, Modifier.align(Alignment.CenterEnd).fillMaxWidth(.35f).rotate(-5f))
            }
        }
        Spacer(Modifier.weight(1f, fill = false))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.action, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Icon(painterResource(Res.drawable.lucide_arrow_left), null, Modifier.size(16.dp).rotate(135f), tint = colors.highlight)
        }
    }
}

@Composable
private fun Miniature(path: String, modifier: Modifier) {
    val colors = Share.colors
    Column(
        modifier.background(Share.colors.background, MaterialTheme.shapes.medium).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val lines = when (path) {
            "/chars" -> listOf("Лиссара · плут 5", "16     14     12", "ЛОВ  ИНТ  ХАР")
            "/chars/new" -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(2) { Icon(painterResource(Res.drawable.lucide_circle_check), null, Modifier.size(16.dp), colors.highlight) }
                    Text("3   4", color = colors.secondary, fontSize = 12.sp)
                }
                emptyList()
            }
            "/handbook" -> listOf("огненный шар", "Заклинания", "Предметы", "Существа")
            else -> listOf("Глава IV", "Тайна старой башни", "3 игрока · 8 сцен")
        }
        lines.forEachIndexed { index, text ->
            Text(text, color = if (index == 0) Share.colors.highlight else Share.colors.secondary,
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 14.sp)
        }
    }
}
