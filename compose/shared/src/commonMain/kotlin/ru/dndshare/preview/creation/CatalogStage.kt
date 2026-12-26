package ru.dndshare.preview.creation

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class WizardCard(
    val key: String, val title: String, val cover: String?, val summary: String,
    val facts: List<String> = emptyList(), val icon: String? = null,
    val benefits: CreationSummary? = null,
    val background: Boolean = false,
)

private fun CreationContext.card(item: CatalogueItem, selected: Boolean = false): WizardCard {
    val info = summaryFor(item, selected)
    val description = item.data.text("short_description").ifBlank { item.data.text("description") }
    return WizardCard(item.id.toString(), item.name, item.coverImageUrl, plain(description),
        info.badges, item.iconImageUrl, info, background = item.typeId == 11L)
}

@Composable
private fun CardBenefits(info: CreationSummary, compact: Boolean) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var inspected by remember { mutableStateOf<CatalogueItem?>(null) }
    val lines = if (compact && !expanded) info.facts.take(2) else info.facts
    for ((title, value) in lines) {
        Column {
            Text(title, fontSize = 11.sp, lineHeight = 15.sp, color = Share.colors.muted, fontWeight = FontWeight.SemiBold)
            Text(value, fontSize = 13.sp, lineHeight = 17.sp, color = Share.colors.text,
                maxLines = if (compact && info.facts.size > 2 && !expanded) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        }
    }
    if (compact && info.abilities.isNotEmpty()) {
        Text("Способности первого уровня", fontSize = 11.sp, color = Share.colors.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (ability in info.abilities) ShareChip(false, { inspected = ability }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ability.iconImageUrl != null) Artwork(ability.iconImageUrl, ability.name, Modifier.size(19.dp),
                        handbook = true, fit = true)
                    Text(ability.name, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
    }
    if (compact && info.choices.isNotEmpty())
        Text("На выбор · " + info.choices.joinToString(", "), color = Share.colors.highlight,
            fontSize = 12.sp, lineHeight = 17.sp)
    if (compact && info.facts.size > 2) ShareTextButton({ expanded = !expanded }) {
        Text(if (expanded) "Свернуть" else "Все преимущества")
    }
    inspected?.let { ability ->
        val close = { inspected = null }
        FormDialog(close, title = { ShareHeading(ability.name) }, scrollable = true,
            confirmButton = { ShareTextButton(close) { Text("Закрыть") } },
            text = { RichDescription(ability.data.text("desc").ifBlank { ability.data.text("description") }
                .ifBlank { "Описание пока не добавлено." }) })
    }
}

@Composable
internal fun WizardGallery(
    cards: List<WizardCard>, selected: String?, panoramic: Boolean = false, choose: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth.value / if (panoramic) 340 else 276).toInt().coerceIn(1, if (panoramic) 3 else 4)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (line in cards.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (card in line) key(card.key) {
                        WizardCover(card, selected == card.key, Modifier.weight(1f),
                            if (panoramic) 2.45f else 1.85f) { choose(card.key) }
                    }
                    repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun WizardCover(card: WizardCard, selected: Boolean, modifier: Modifier, ratio: Float, open: (() -> Unit)? = null) {
    ShareTile(modifier, selected = selected, onClick = open, padding = PaddingValues(0.dp), gap = 0.dp) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (card.background) 1.5f else ratio).background(Brush.linearGradient(
            listOf(Share.colors.highlight.copy(alpha = .19f), Share.colors.raised))), contentAlignment = Alignment.Center) {
            when {
                !card.cover.isNullOrBlank() -> Artwork(card.cover, card.title, Modifier.matchParentSize(), handbook = true,
                    alignment = BiasAlignment(0f, if (card.background) -.44f else -.52f))
                !card.icon.isNullOrBlank() -> Artwork(card.icon, card.title, Modifier.size(82.dp), handbook = true, fit = true)
                else -> Display(card.title.take(1), 54f)
            }
            if (selected) Icon(painterResource(Res.drawable.lucide_circle_check), "Выбрано",
                Modifier.align(Alignment.TopEnd).padding(10.dp).background(Share.colors.surface,
                    MaterialTheme.shapes.large).padding(3.dp).size(20.dp), Share.colors.highlight)
        }
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Display(card.title, 23f)
            if (card.facts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (fact in card.facts) Text(fact, Modifier.background(Share.colors.selection, MaterialTheme.shapes.small)
                    .padding(horizontal = 7.dp, vertical = 3.dp), color = Share.colors.highlight, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold)
            }
            if (card.summary.isNotBlank() && open != null)
                Text(card.summary, fontSize = 13.sp, lineHeight = 18.sp, color = Share.colors.secondary,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            card.benefits?.let { CardBenefits(it, open != null) }
        }
    }
}

@Composable
internal fun WizardPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    ShareTile(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        val accent = Share.colors.highlight
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(accent, size = Size(3.dp.toPx(), size.height)) }
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            ShareHeading(title)
            content()
        }
    }
}

@Composable
internal fun IllustratedStage(
    ctx: CreationContext, field: String, type: Long, title: String, about: String,
    change: (CreationDraft) -> Unit, details: @Composable () -> Unit,
) {
    val selected = ctx.item(field)
    val cards = remember(ctx.allItems, ctx.draft.contentSources, ctx.metadata, type) {
        ctx.catalogue.filter { it.typeId == type }.map { ctx.card(it) }
    }
    var browsing by rememberSaveable(field) { mutableStateOf(selected == null) }
    var offset by rememberSaveable(field) { mutableIntStateOf(0) }
    val scroll = LocalWizardScroll.current
    val list = browsing || selected == null
    val fade = remember(list) { Animatable(0f) }
    LaunchedEffect(list) {
        scroll.scrollTo(if (list) offset else 0)
        fade.animateTo(1f, tween(180))
    }
    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = fade.value }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (list) {
            Display(title, 28f)
            if (cards.isEmpty()) ShareHint("Нет доступных вариантов. Проверьте источники на шаге «Версия».")
            WizardGallery(cards, selected?.id?.toString(), field == "background") {
                offset = scroll.value
                change(chooseCreationItem(ctx, field, it.toLong()))
                browsing = false
            }
        } else {
            ShareTextButton({ browsing = true }) { Text("‹  " + when (field) {
                "race" -> if (ctx.draft.version == "2024") "К выбору вида" else "К выбору расы"
                "charClass" -> "К выбору класса"
                else -> "К выбору предыстории"
            }) }
            val selectedCard = remember(ctx, selected) { ctx.card(selected, selected = true) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 720.dp
                val info: @Composable () -> Unit = {
                    val description = selected.data.text("description").ifBlank { selected.data.text("desc") }
                    if (description.isNotBlank()) WizardPanel(about) { RichDescription(description) }
                }
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    WizardCover(selectedCard, true, Modifier.weight(.42f), 1.6f)
                    Box(Modifier.weight(.58f)) { info() }
                } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WizardCover(selectedCard, true, Modifier.fillMaxWidth(), 2.1f)
                    info()
                }
            }
            details()
        }
    }
}

@Composable
internal fun FamilyBranch(ctx: CreationContext, key: String, title: String, change: (CreationDraft) -> Unit) {
    val items = ctx.children(key)
    if (items.isEmpty()) return
    WizardPanel(title) {
        WizardGallery(remember(ctx, items) { items.map { ctx.card(it) } }, ctx.item(key)?.id?.toString()) {
            change(chooseCreationItem(ctx, key, it.toLong()))
        }
        ctx.item(key)?.let { item ->
            val text = item.data.text("description").ifBlank { item.data.text("desc") }
            if (text.isNotBlank()) RichDescription(text)
        }
    }
}

@Composable
internal fun FeatureSummary(items: List<CatalogueItem>, title: String = "Способности") {
    if (items.isEmpty()) return
    WizardPanel(title) {
        for (item in items) key(item.id) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            val description = item.data.text("desc").ifBlank { item.data.text("description") }
            ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised, padding = PaddingValues(9.dp),
                onClick = if (description.isBlank()) null else ({ expanded = !expanded })) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (!item.iconImageUrl.isNullOrBlank()) Artwork(item.iconImageUrl, item.name, Modifier.size(32.dp), handbook = true, fit = true)
                    Text(item.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    if (description.isNotBlank()) Text(if (expanded) "−" else "+", color = Share.colors.highlight)
                }
                if (expanded) RichDescription(description)
            }
        }
    }
}
