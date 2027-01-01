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
import ru.dndshare.data.Library
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class WizardCard(
    val key: String, val title: String, val cover: String?, val summary: String,
    val facts: List<String> = emptyList(), val icon: String? = null,
    val benefits: CreationSummary? = null,
    val background: Boolean = false,
    val showSummary: Boolean = false,
    val reserveCover: Boolean = false,
)

private fun CreationContext.card(item: CatalogueItem, selected: Boolean = false): WizardCard {
    val info = summaryFor(item, selected)
    val description = item.data.text("short_description").ifBlank { item.data.text("description") }
    return WizardCard(item.id.toString(), item.name, item.coverImageUrl, plain(description),
        info.badges, item.iconImageUrl, info, background = item.typeId == 11L,
        showSummary = selected && item.data.text("short_description").isNotBlank())
}

@Composable
private fun CardBenefits(info: CreationSummary, compact: Boolean, inspect: ((CatalogueItem) -> Unit)?) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val lines = if (compact && !expanded) info.facts.take(2) else info.facts
    if (lines.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 6.dp
        val pairShortFacts = !compact && maxWidth >= 286.dp
        fun short(line: Pair<String, String>) = line.first.length <= 24 && line.second.length <= 17
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            var offset = 0
            while (offset < lines.size) {
                val paired = pairShortFacts && short(lines[offset]) && lines.getOrNull(offset + 1)?.let(::short) == true
                val start = offset
                val end = start + if (paired) 2 else 1
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for ((title, value) in lines.subList(start, end)) {
                        Column(Modifier.weight(1f).fillMaxHeight().background(Share.colors.raised, MaterialTheme.shapes.small)
                            .padding(horizontal = 9.dp, vertical = 7.dp)) {
                            Text(title, fontSize = 11.sp, lineHeight = 15.sp, color = Share.colors.muted, fontWeight = FontWeight.SemiBold)
                            Text(value, fontSize = 13.sp, lineHeight = 17.sp, color = Share.colors.text,
                                maxLines = if (compact && info.facts.size > 2 && !expanded) 2 else Int.MAX_VALUE,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                offset = end
            }
        }
    }
    if (compact && info.abilities.isNotEmpty() && inspect != null) {
        Text("Способности первого уровня", fontSize = 11.sp, color = Share.colors.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (ability in info.abilities) ShareChip(false, { inspect(ability) }) {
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
}

@Composable
internal fun WizardGallery(
    cards: List<WizardCard>, selected: String?, panoramic: Boolean = false,
    context: CreationContext? = null, maxColumns: Int = if (panoramic) 3 else 4, choose: (String) -> Unit,
) {
    var inspected by rememberSaveable { mutableStateOf<Long?>(null) }
    val inspect: ((CatalogueItem) -> Unit)? = if (context == null) null else ({ inspected = it.id })
    if (context != null) context.items[inspected]?.let {
        InspectWizardItem(it, Library(context.metadata, context.items)) { inspected = null }
    }
    ShareAdaptiveGrid(cards,if (panoramic) 326.dp else 262.dp,maxColumns,
        { it.key },gap=14.dp) { card ->
        WizardCover(card,selected==card.key,Modifier.fillMaxWidth(),if (panoramic) 2.45f else 1.85f, inspect) {
            choose(card.key)
        }
    }
}

@Composable
internal fun WizardCover(card: WizardCard, selected: Boolean, modifier: Modifier, ratio: Float,
    inspect: ((CatalogueItem) -> Unit)? = null, open: (() -> Unit)? = null) {
    ShareTile(modifier, selected = selected, onClick = open, padding = PaddingValues(0.dp), gap = 0.dp) {
        val compact=!card.reserveCover && card.cover.isNullOrBlank() && card.icon.isNullOrBlank() && open!=null
        val art=if (compact) Modifier.height(72.dp) else Modifier.aspectRatio(if (card.background) 1.5f else ratio)
        Box(Modifier.fillMaxWidth().then(art).background(Brush.linearGradient(
            listOf(Share.colors.highlight.copy(alpha = .19f), Share.colors.raised))), contentAlignment = Alignment.Center) {
            when {
                !card.cover.isNullOrBlank() -> Artwork(card.cover, card.title, Modifier.matchParentSize(), handbook = true,
                    alignment = BiasAlignment(0f, if (card.background) -.44f else -.52f))
                !card.icon.isNullOrBlank() -> Artwork(card.icon, card.title, Modifier.size(82.dp), handbook = true, fit = true)
                else -> Display(card.title.take(1),if (compact) 34f else 54f)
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
            if (card.summary.isNotBlank() && (open != null || card.showSummary))
                Text(card.summary, fontSize = 13.sp, lineHeight = 18.sp, color = Share.colors.secondary,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            card.benefits?.let { CardBenefits(it, open != null, inspect) }
        }
    }
}

@Composable
internal fun IllustratedStage(
    ctx: CreationContext, field: String, type: Long, title: String, about: String,
    change: (CreationDraft) -> Unit, details: @Composable () -> Unit,
) {
    val selected = ctx.item(field)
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
            val cards = remember(ctx.allItems, ctx.draft.contentSources, ctx.draft.editionId, ctx.metadata, type) {
                ctx.catalogue.filter { it.typeId == type }.map { ctx.card(it) }
            }
            Display(title, 28f)
            if (cards.isEmpty()) ShareHint("Нет доступных вариантов. Проверьте источники на шаге «Версия».")
            WizardGallery(cards, selected?.id?.toString(), field == "background", ctx) {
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
                        .takeUnless { selectedCard.showSummary && plain(it) == selectedCard.summary }.orEmpty()
                    if (description.isNotBlank()) ShareSection(about) { RichDescription(description) }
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
    ShareSection(title) {
        WizardGallery(remember(ctx, items) { items.map { ctx.card(it) } }, ctx.item(key)?.id?.toString(), context = ctx) {
            change(chooseCreationItem(ctx, key, it.toLong()))
        }
        ctx.item(key)?.let { item ->
            val text = item.data.text("description").ifBlank { item.data.text("desc") }
            if (text.isNotBlank()) RichDescription(text)
        }
    }
}

@Composable
internal fun FeatureSummary(ctx: CreationContext, items: List<CatalogueItem>, title: String = "Способности") {
    if (items.isEmpty()) return
    var inspected by rememberSaveable { mutableStateOf<Long?>(null) }
    items.firstOrNull { it.id == inspected }?.let {
        InspectWizardItem(it, Library(ctx.metadata, ctx.items)) { inspected = null }
    }
    ShareSection(title) {
        for (item in items) key(item.id) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            val description = item.data.text("desc").ifBlank { item.data.text("description") }
            ShareTile(Modifier.fillMaxWidth(), color = Share.colors.raised, padding = PaddingValues(9.dp),
                onClick = { if (description.isBlank()) inspected = item.id else expanded = !expanded }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (!item.iconImageUrl.isNullOrBlank()) Artwork(item.iconImageUrl, item.name, Modifier.size(32.dp), handbook = true, fit = true)
                    Column(Modifier.weight(1f)) {
                        Text(item.name, fontWeight = FontWeight.SemiBold)
                        val level = item.data["level"].number(1)
                        if (level > 1) ShareHint("С $level-го уровня")
                    }
                    if (description.isNotBlank()) Text(if (expanded) "−" else "+", color = Share.colors.highlight)
                    ShareIconButton({ inspected = item.id }, Modifier.size(36.dp)) {
                        Icon(painterResource(Res.drawable.lucide_book_open), "Описание · " + item.name, Modifier.size(18.dp))
                    }
                }
                if (expanded) RichDescription(description)
            }
        }
    }
}
