package ru.dndshare.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class HomeLayout(val width: Float) {
    val stackedActions = width <= 420f
    val compact = width <= 700f
    val stacked = width <= 900f
    val wideCards = width > 1100f
    val guideHeight = when {
        compact -> 235
        stacked -> 250
        else -> 330
    }
    val headline = if (compact) (width * .13f).coerceIn(42f, 62f) else (width * .06f).coerceIn(44f, 76f)
}

@Composable
internal fun Hero(width: Float, open: (String) -> Unit) {
    val layout = HomeLayout(width)
    if (layout.stacked) {
        Intro(layout, open)
        Guide(layout, Modifier.fillMaxWidth())
    } else {
        Row(
            horizontalArrangement = Arrangement.spacedBy((width * .05f).coerceIn(28f, 72f).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) { Intro(layout, open) }
            Guide(layout, Modifier.width((width * .29f).coerceIn(280f, 390f).dp).align(Alignment.Bottom))
        }
    }
}

@Composable
private fun Intro(layout: HomeLayout, open: (String) -> Unit) {
    Column(
        Modifier.widthIn(max = 760.dp).padding(
            top = if (layout.compact) 16.dp else 28.dp, bottom = if (layout.compact) 10.dp else if (layout.stacked) 38.dp else 30.dp,
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Image(painterResource(Res.drawable.brand_mark), null, Modifier.size(26.dp))
            Kicker("DnD Share · мастерская для партии", 10)
        }
        Spacer(Modifier.height(if (layout.compact) 8.dp else if (layout.stacked) 16.dp else 5.dp))
        Display("От первого героя\nдо финальной сцены.", layout.headline, .95f)
        Spacer(Modifier.height(if (layout.compact) 14.dp else if (layout.stacked) 24.dp else 13.dp))
        val lead = (layout.width * .015f).coerceIn(15f, 18f)
        Text(
            "Соберите персонажа, ведите лист, находите нужное в справочнике и держите кампанию связной — без десятка вкладок и бумажек.",
            modifier = Modifier.widthIn(max = 670.dp), color = Share.colors.secondary,
            fontSize = lead.sp, lineHeight = (lead * 1.62f).sp,
        )
        Spacer(Modifier.height(27.dp))
        val button = if (layout.stackedActions) Modifier.fillMaxWidth() else Modifier
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ShareButton({ open("/chars/new") }, button) {
                Text("Создать персонажа")
                Spacer(Modifier.width(9.dp))
                Icon(painterResource(Res.drawable.lucide_arrow_left), null, Modifier.size(17.dp).rotate(180f))
            }
            ShareSecondaryButton({ open("/handbook") }, button) { Text("Открыть справочник") }
        }
    }
}

@Composable
private fun Guide(layout: HomeLayout, modifier: Modifier) {
    Box(modifier.heightIn(min = layout.guideHeight.dp)) {
        Box(
            Modifier.align(Alignment.BottomEnd).size(250.dp.coerceAtMost(layout.guideHeight.dp)).background(
                Brush.radialGradient(listOf(Share.colors.accent.copy(alpha = .24f), Color.Transparent)),
            ),
        )
        Image(
            painterResource(Res.drawable.lissara), "Лиссара держит монету",
            Modifier.align(Alignment.BottomEnd).padding(end = 7.dp).height(layout.guideHeight.dp),
            contentScale = ContentScale.Fit, alignment = Alignment.BottomEnd,
        )
        Column(
            Modifier.align(Alignment.BottomStart).offset(x = if (layout.stacked) 0.dp else (-16).dp)
                .padding(bottom = if (layout.stacked) 22.dp else 30.dp)
                .width(if (layout.stackedActions) 172.dp else 188.dp)
                .background(Share.colors.popup.copy(alpha = .92f), MaterialTheme.shapes.medium)
                .border(1.dp, Share.colors.accent.copy(alpha = .32f), MaterialTheme.shapes.medium)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Kicker("Лиссара рекомендует", 8)
            Text("Новый герой? Визард проведёт по шагам.", fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
}
