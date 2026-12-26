package ru.dndshare.preview.creation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal val LocalWizardScroll = staticCompositionLocalOf<ScrollState> { error("WizardFrame") }

internal data class WizardStage(val id: Int, val title: String, val detail: String = "")

internal fun wizardStages(ctx: CreationContext) = buildList {
    val draft = ctx.draft
    if (draft.template == "DND5") {
        add(WizardStage(0, "Версия", "D&D 5e · " + draft.version))
        add(WizardStage(1, if (draft.version == "2024") "Вид" else "Раса", ctx.item("race")?.name.orEmpty()))
        add(WizardStage(2, "Класс", listOfNotNull(ctx.item("charClass")?.name,
            ctx.item("subclass")?.name).joinToString(" · ")))
        add(WizardStage(3, "Предыстория", ctx.item("background")?.name.orEmpty()))
        add(WizardStage(4, "Характеристики", when (draft.method) {
            "point" -> "Покупка за очки"
            "roll" -> "Броски кубиков"
            else -> "Стандартный набор"
        }))
        if (draft.buyEquipment) add(WizardStage(6, "Магазин", "Позиций · " + draft.cart.size))
    }
    add(WizardStage(5, "Личность", draft.name))
}

@Composable
internal fun CreationBar(
    busy: Boolean, partial: (() -> Unit)? = null, reset: (() -> Unit)? = null,
) {
    val nav = LocalNav.current
    Row(Modifier.fillMaxWidth().background(Share.colors.header).heightIn(min = 72.dp)
        .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ShareIconButton(nav::back, enabled = !busy) {
            Icon(painterResource(Res.drawable.lucide_x), "Закрыть")
        }
        if (LocalWindow.current == ShareWindow.Desktop) {
            Icon(painterResource(Res.drawable.lucide_wand_sparkles), null)
            Spacer(Modifier.width(10.dp))
        }
        Text("Создание персонажа", Modifier.weight(1f), fontWeight = FontWeight.Bold,
            fontSize = if (LocalWindow.current == ShareWindow.Phone) 14.sp else 19.sp, lineHeight = 19.sp)
        if (partial != null) WizardAction("Создать\nнеполноценного", Res.drawable.lucide_user_round, busy, partial)
        if (reset != null) WizardAction("Сбросить", Res.drawable.lucide_undo_2, busy, reset)
    }
    HorizontalDivider(color = Share.colors.border)
}

@Composable
private fun WizardAction(label: String, icon: DrawableResource, busy: Boolean, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 56.dp).heightIn(min = 52.dp)
        .clickable(!busy, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = Share.colors.secondary)
        Text(label, fontSize = 10.sp, lineHeight = 12.sp, color = Share.colors.secondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun Step(stage: WizardStage, number: Int, active: Boolean, enabled: Boolean, rail: Boolean, open: () -> Unit) {
    val color = when {
        active -> Share.colors.text
        enabled -> Share.colors.secondary
        else -> Share.colors.muted.copy(alpha = .65f)
    }
    Row((if (rail) Modifier.fillMaxWidth() else Modifier).heightIn(min = 46.dp)
        .background(if (active) Share.colors.selection else Color.Transparent, MaterialTheme.shapes.medium)
        .clickable(enabled && !active, role = Role.Tab, onClick = open)
        .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(24.dp).background(if (active) Share.colors.accent else Color.Transparent, CircleShape)
            .border(1.dp, if (enabled) Share.colors.accent else Share.colors.border, CircleShape),
            contentAlignment = Alignment.Center) {
            Text(number.toString(), fontWeight = FontWeight.Bold, color = color, fontSize = 12.sp)
        }
        Column {
            Text(stage.title, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (rail && stage.detail.isNotBlank()) Text(stage.detail, fontSize = 11.sp,
                color = Share.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ColumnScope.WizardFrame(
    stages: List<WizardStage>, position: Int, maxPosition: Int, busy: Boolean, open: (Int) -> Unit,
    footer: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
        val rail = maxWidth > 920.dp && stages.size > 1
        Row(Modifier.widthIn(max = 1410.dp).fillMaxSize().padding(horizontal = if (rail) 24.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (rail) ShareTile(Modifier.padding(top = 12.dp).width(220.dp).verticalScroll(rememberScrollState()),
                padding = PaddingValues(8.dp), gap = 2.dp) {
                stages.forEachIndexed { index, stage ->
                    Step(stage, index + 1, index == position, !busy && index <= maxPosition, true) { open(index) }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().imePadding()) {
                if (!rail && stages.size > 1) {
                    val state = rememberLazyListState()
                    LaunchedEffect(position) { state.animateScrollToItem(position.coerceAtLeast(0)) }
                    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                        items(stages.size) { i ->
                            Step(stages[i], i + 1, i == position, !busy && i <= maxPosition, false) { open(i) }
                        }
                    }
                }
                val motion = Modifier.sharePageTransition(stages[position].id, position)
                key(stages[position].id) {
                    val scroll = rememberScrollState()
                    CompositionLocalProvider(LocalWizardScroll provides scroll) {
                        Column(Modifier.fillMaxWidth().weight(1f).then(motion).verticalScroll(scroll)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
                    }
                }
                HorizontalDivider(color = Share.colors.border)
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically, content = footer)
            }
        }
    }
}
